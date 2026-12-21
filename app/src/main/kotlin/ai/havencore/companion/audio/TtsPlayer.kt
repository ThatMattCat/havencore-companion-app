package ai.havencore.companion.audio

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Plays a TTS audio blob through Media3 [ExoPlayer]. Uses USAGE_MEDIA +
 * CONTENT_TYPE_SPEECH because ExoPlayer's automatic audio focus handler
 * only accepts USAGE_MEDIA and USAGE_GAME — passing USAGE_ASSISTANT with
 * handleAudioFocus=true throws IllegalArgumentException at construction.
 * The semantic difference (vs USAGE_ASSISTANT) is mostly around car-mode
 * audio bus routing; for a phone companion app, USAGE_MEDIA matches the
 * media stream, which is the standard A2DP target.
 *
 * ExoPlayer is single-threaded — all method calls must come from the
 * Application thread (the looper the player was built on, which is the
 * main thread because [AppContainer] is constructed in
 * `HavenCoreApp.onCreate()`). This wrapper marshals every external entry
 * point onto the main looper.
 */
class TtsPlayer(private val ctx: Context, private val manageFocus: Boolean = true) {

    sealed interface State {
        data object Idle : State
        data object Loading : State
        data object Playing : State
        data class Error(val cause: Throwable) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    /**
     * Poll-driven playback position in milliseconds. Updated at ~50 Hz only
     * while [state] is [State.Playing] (no background ticking when idle, so
     * this is cheap to keep around). Consumed by the avatar overlay's
     * [VisemeScheduler] to align mouth shapes to audio time.
     */
    private val _currentPositionMs = MutableStateFlow(0L)
    val currentPositionMs: StateFlow<Long> = _currentPositionMs.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var positionPollJob: Job? = null

    // Streaming state. Set by startStream() / cleared by finishStream() or
    // stop(). While true:
    //   - STATE_ENDED transitions do NOT flip _state to Idle (the queue may
    //     still grow; we wait for finishStream() to authorize that).
    //   - appendChunk() may re-arm a player that hit STATE_ENDED because
    //     network was slower than playback (chunk-arrival underrun).
    //   - currentPositionMs reports CUMULATIVE position across the playlist
    //     using server-provided per-chunk offsets, so the viseme scheduler's
    //     cue lookups (which expect cumulative time) line up.
    private var streamActive: Boolean = false
    private var streamId: String = ""
    // Per-media-item cumulative-start offsets, indexed by media item index.
    // Filled as audio events arrive.
    private val chunkOffsetsMs = mutableListOf<Long>()

    private val player: ExoPlayer = ExoPlayer.Builder(ctx)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                .build(),
            /* handleAudioFocus = */ manageFocus,
        )
        .setHandleAudioBecomingNoisy(true)
        .build()
        .also { p ->
            p.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    when (playbackState) {
                        Player.STATE_READY -> {
                            if (p.playWhenReady) {
                                _state.value = State.Playing
                                startPositionPoll()
                            }
                        }
                        Player.STATE_ENDED -> {
                            // During a stream we may transiently hit ENDED
                            // while waiting for the next chunk to land.
                            // Stay in Playing so the avatar / UI don't
                            // glitch; finishStream() flips us to Idle once
                            // the server says no more chunks are coming.
                            if (!streamActive) {
                                _state.value = State.Idle
                                stopPositionPoll()
                            }
                        }
                        Player.STATE_BUFFERING, Player.STATE_IDLE -> {
                            // Loading/Idle are driven by play() / stop() entry points.
                        }
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    Log.w(TAG, "ExoPlayer error", error)
                    _state.value = State.Error(error)
                }
            })
        }

    fun play(audioBytes: ByteArray, contentType: String) {
        _state.value = State.Loading
        scope.launch {
            val file = try {
                withContext(Dispatchers.IO) {
                    pruneCacheDir()
                    val ext = extensionFor(contentType)
                    val outDir = File(ctx.cacheDir, "voice").apply { mkdirs() }
                    val out = File(outDir, "tts-${System.currentTimeMillis()}.$ext")
                    out.writeBytes(audioBytes)
                    out
                }
            } catch (t: Throwable) {
                Log.w(TAG, "tts cache write failed", t)
                _state.value = State.Error(t)
                return@launch
            }
            // Already on Main.immediate; safe to touch the player.
            player.stop()
            player.clearMediaItems()
            player.setMediaItem(MediaItem.fromUri(file.toUri()))
            player.prepare()
            player.playWhenReady = true
            Log.i(TAG, "play ${file.name} (${audioBytes.size} bytes / $contentType)")
        }
    }

    fun stop() {
        scope.launch {
            if (player.isPlaying || player.playbackState == Player.STATE_BUFFERING) {
                player.stop()
            }
            player.clearMediaItems()
            streamActive = false
            streamId = ""
            chunkOffsetsMs.clear()
            _state.value = State.Idle
            stopPositionPoll()
        }
    }

    /**
     * Begin a new streamed utterance. The caller (the NDJSON Flow consumer)
     * will follow up with one [appendChunk] per `audio` event and a
     * [finishStream] when `done` arrives (or [stop] on cancel / error).
     *
     * Resets the playlist and arms playback so the player auto-starts on
     * the first chunk. State transitions to Loading until that arrives.
     */
    suspend fun startStream(serverStreamId: String) {
        withContext(Dispatchers.Main.immediate) {
            // A new stream supersedes anything already playing — either a
            // prior single-shot or a stale stream that didn't get its done.
            if (player.isPlaying || player.playbackState == Player.STATE_BUFFERING) {
                player.stop()
            }
            player.clearMediaItems()
            chunkOffsetsMs.clear()
            streamActive = true
            streamId = serverStreamId.ifBlank { "stream-${System.currentTimeMillis()}" }
            _state.value = State.Loading
            startPositionPoll()
            Log.i(TAG, "startStream id=$streamId")
        }
    }

    /**
     * Enqueue one WAV chunk into the active stream. The chunk is written to
     * a numbered cache file and added as a [MediaItem]; ExoPlayer plays
     * playlist items gaplessly. If the player hit [Player.STATE_ENDED]
     * while waiting on this chunk (network underran playback), we re-arm
     * playback at the new tail.
     *
     * [seq] is the server-issued ordinal (used in the cache filename so
     * concurrent or retried streams don't collide). [offsetMs] is the
     * cumulative start of this chunk in stream time — stored so the
     * cumulative-position poll can translate per-item positions back into
     * the time base the viseme scheduler expects.
     */
    suspend fun appendChunk(bytes: ByteArray, seq: Int, offsetMs: Long) {
        // Suspend the stream collector while writing. Even when a complete
        // response fits in one network read, start, audio and done stay ordered.
        withContext(Dispatchers.Main.immediate) {
            if (!streamActive) return@withContext
            val activeId = streamId
            val file = try {
                withContext(Dispatchers.IO) {
                    pruneCacheDir()
                    val outDir = File(ctx.cacheDir, "voice").apply { mkdirs() }
                    File(outDir, "tts-$activeId-${"%04d".format(seq)}.wav").apply {
                        writeBytes(bytes)
                    }
                }
            } catch (e: java.io.IOException) {
                Log.w(TAG, "stream chunk write failed seq=$seq", e)
                _state.value = State.Error(e)
                return@withContext
            }
            if (streamId != activeId || !streamActive) {
                runCatching { file.delete() }
                return@withContext
            }
            enqueueChunk(offsetMs) { player.addMediaItem(MediaItem.fromUri(file.toUri())) }
            Log.i(TAG, "appendChunk seq=$seq offset=${offsetMs}ms bytes=${bytes.size} items=${player.mediaItemCount}")
        }
    }

    /** Short shared-display replies never land in the personal voice cache. */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    internal fun appendInMemory(bytes: ByteArray, offsetMs: Long) {
        check(streamActive && Looper.myLooper() == Looper.getMainLooper())
        val source = ProgressiveMediaSource.Factory { ByteArrayDataSource(bytes) }
            .createMediaSource(MediaItem.fromUri("memory:///reply.wav"))
        enqueueChunk(offsetMs) { player.addMediaSource(source) }
    }

    private fun enqueueChunk(offsetMs: Long, enqueue: () -> Unit) {
        val firstItem = player.mediaItemCount == 0
        chunkOffsetsMs.add(offsetMs)
        enqueue()
        if (firstItem) {
            player.prepare()
            player.playWhenReady = true
        } else if (player.playbackState == Player.STATE_ENDED) {
            // Underrun: playback drained the queue before the next
            // chunk landed. Seek to the freshly-added item and kick
            // playback back into READY.
            val tailIdx = player.mediaItemCount - 1
            player.seekTo(tailIdx, 0L)
            player.prepare()
            player.playWhenReady = true
        }
    }

    /**
     * Server told us the stream is complete (or terminally errored). After
     * this, the player drains whatever's queued and naturally hits
     * STATE_ENDED, which now flips state to Idle. No-op if no stream is
     * active.
     */
    suspend fun finishStream() {
        withContext(Dispatchers.Main.immediate) {
            if (!streamActive) return@withContext
            streamActive = false
            Log.i(TAG, "finishStream id=$streamId items=${player.mediaItemCount}")
            // If we're already past the last item, transition immediately —
            // STATE_ENDED was suppressed earlier and won't fire again.
            if (player.playbackState == Player.STATE_ENDED || player.mediaItemCount == 0) {
                _state.value = State.Idle
                stopPositionPoll()
            }
        }
    }

    private fun startPositionPoll() {
        if (positionPollJob?.isActive == true) return
        positionPollJob = scope.launch {
            while (isActive) {
                _currentPositionMs.value = cumulativePositionMs()
                delay(POSITION_POLL_INTERVAL_MS)
            }
        }
    }

    /**
     * Position across the whole playlist, in ms. For single-shot [play] the
     * playlist has one item and chunkOffsetsMs is empty, so this collapses
     * to [Player.getCurrentPosition]. For streaming we add the cumulative
     * offset of the current chunk (server-reported via the audio event's
     * `offset_ms`) so callers see one monotonic timeline — the viseme
     * scheduler's cue lookups expect cumulative time.
     */
    private fun cumulativePositionMs(): Long {
        val raw = player.currentPosition.coerceAtLeast(0)
        if (chunkOffsetsMs.isEmpty()) return raw
        val idx = player.currentMediaItemIndex.coerceIn(0, chunkOffsetsMs.size - 1)
        return chunkOffsetsMs[idx] + raw
    }

    private fun stopPositionPoll() {
        positionPollJob?.cancel()
        positionPollJob = null
        _currentPositionMs.value = 0L
    }

    fun release() {
        mainHandler.post {
            runCatching { player.release() }
            scope.cancel()
        }
    }

    private fun extensionFor(contentType: String): String {
        val ct = contentType.lowercase().substringBefore(';').trim()
        return when (ct) {
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/wav", "audio/x-wav", "audio/wave", "audio/l16" -> "wav"
            "audio/ogg", "audio/opus" -> "ogg"
            "audio/aac" -> "aac"
            "audio/flac" -> "flac"
            else -> "bin"
        }
    }

    private fun pruneCacheDir() {
        val dir = File(ctx.cacheDir, "voice")
        if (!dir.isDirectory) return
        val cutoff = System.currentTimeMillis() - ONE_HOUR_MS
        dir.listFiles()?.forEach { f ->
            // Don't prune .m4a (mic captures) here — MicRecorder owns those.
            if (f.name.startsWith("tts-") && f.lastModified() < cutoff) f.delete()
        }
    }

    private companion object {
        const val TAG = "TtsPlay"
        const val ONE_HOUR_MS = 60L * 60L * 1000L
        const val POSITION_POLL_INTERVAL_MS = 20L  // ~50 Hz
    }
}
