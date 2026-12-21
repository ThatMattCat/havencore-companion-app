package ai.havencore.companion.audio

import ai.havencore.companion.R.string as S
import ai.havencore.companion.net.StudioHttpError
import ai.havencore.companion.pairing.*
import android.content.Context
import android.media.*
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.time.LocalTime
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal interface ClipPlayer {
    suspend fun prepare(bytes: ByteArray, ended: (Boolean) -> Unit)
    fun start(level: Int)
    fun volume(level: Int)
    fun release()
}

/** No media URLs, external storage, system volume changes or resume after focus loss. */
internal class LocalClip(context: Context) : ClipPlayer {
    private val manager = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private var focus: AudioFocusRequest? = null
    private var player: MediaPlayer? = null

    override suspend fun prepare(bytes: ByteArray, ended: (Boolean) -> Unit) {
        val media = MediaPlayer()
        player = media
        media.setAudioAttributes(attributes)
        media.setDataSource(object : MediaDataSource() {
            override fun getSize() = bytes.size.toLong()
            override fun close() = Unit
            override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                if (position < 0 || position >= bytes.size) return -1
                val start = position.toInt()
                val count = minOf(size, bytes.size - start)
                bytes.copyInto(buffer, offset, start, start + count)
                return count
            }
        })
        val main = Handler(Looper.getMainLooper())
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes).setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener({ change ->
                if (change < 0 && media === player) ended(false)
            }, main).build()
        media.setOnCompletionListener { if (media === player) ended(true) }
        var route: Int? = null
        media.addOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener {
            val next = it.routedDevice?.id
            if (media === player && route != null && next != route) ended(false)
            route = next
        }, main)
        suspendCancellableCoroutine { result ->
            media.setOnErrorListener { _, _, _ ->
                if (result.isActive) result.resumeWithException(IllegalStateException("Cannot decode clip"))
                else if (media === player) ended(false)
                true
            }
            media.setOnPreparedListener { if (result.isActive) result.resume(Unit) }
            media.prepareAsync()
        }
    }

    override fun start(level: Int) {
        check(manager.mode == AudioManager.MODE_NORMAL && !manager.isMusicActive)
        check(manager.requestAudioFocus(checkNotNull(focus)) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        volume(level)
        checkNotNull(player).start()
    }

    override fun volume(level: Int) {
        player?.setVolume(level / 100f, level / 100f)
    }

    override fun release() {
        val media = player
        player = null
        media?.release()
        focus?.let { manager.abandonAudioFocusRequest(it) }
        focus = null
    }
}

/** A new foreground session can discover new work only. A fetch alone never starts sound. */
internal class RoomReceiver(
    private val player: ClipPlayer,
    private val hour: () -> Int = { LocalTime.now().hour },
) {
    var status by mutableIntStateOf(S.audio_connecting)
        private set
    var active by mutableStateOf(false)
        private set
    var volume by mutableIntStateOf(0)
        private set
    var maximum by mutableIntStateOf(1)
        private set
    private var id: String? = null
    private var state = "idle"

    fun setLevel(value: Int) {
        volume = value.coerceIn(0, maximum)
        player.volume(volume)
    }

    fun stop(success: Boolean = true) {
        active = false
        if (id != null) {
            state = if (success) "stopped" else "failed"
            status = if (success) S.speaker_stopped else S.audio_interrupted
        }
        player.release()
    }

    private fun reset() {
        active = false
        player.release()
        id = null
        state = "idle"
    }

    suspend fun run(transport: ReceiverTransport?, assignment: String?, options: ReceiverOptions) {
        if (transport == null || !options.enabled || options.limit !in 1..100) {
            status = S.audio_denied
            return
        }
        while (currentCoroutineContext().isActive) {
            try {
                val session = UUID.randomUUID().toString()
                status = S.audio_connecting
                coroutineScope {
                    // Enforce quiet hours even while a download or poll is in flight.
                    val timer = launch {
                        while (isActive) {
                            delay(250)
                            if (active && options.quiet(hour())) stop()
                        }
                    }
                    try {
                        while (isActive) {
                            step(transport, session, assignment, options)
                            delay(if (id == null) 2_000 else 750)
                        }
                    } finally {
                        timer.cancel()
                    }
                }
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                status = if ((e as? StudioHttpError)?.code in listOf(401, 403, 404)) S.audio_denied else S.audio_offline
            } finally {
                reset()
            }
            delay(if (status == S.audio_denied) 30_000 else 5_000)
        }
    }

    internal suspend fun step(api: ReceiverTransport, session: String, assignment: String?, options: ReceiverOptions) {
        val quiet = options.quiet(hour())
        if (active && quiet) stop()
        val beat = ReceiverBeat(session, assignment, options.limit, quiet, id, state, volume.takeIf { state == "playing" })
        val action = api.poll(beat)
        currentCoroutineContext().ensureActive()
        if (state != beat.state) return // Local stop or focus loss during the request.
        if (action.action == "idle") {
            if (active) {
                stop()
            } else {
                reset()
                status = if (quiet) S.audio_quiet else S.audio_ready
            }
            return
        }
        val play = requireNotNull(action.play_id)
        val level = requireNotNull(action.volume)
        check(UUID.fromString(play).toString() == play && level in 1..options.limit)
        if (quiet || options.quiet(hour())) {
            if (active) stop()
            return
        }
        when (action.action) {
            "fetch" -> {
                check(id == null)
                id = play
                status = S.audio_loading
                active = true
                maximum = level
                volume = level
                val data = api.fetch(play, session)
                if (!active) return
                try {
                    withTimeout(3_000) {
                        player.prepare(data) { success -> if (active && id == play) stop(success) }
                    }
                    if (active) state = "ready"
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    if (active) stop(false)
                }
            }
            "play" -> {
                check(play == id && active && level == maximum)
                if (state == "ready") {
                    try {
                        player.start(volume)
                        state = "playing"
                        status = S.speaker_playing
                    } catch (_: Exception) {
                        stop(false)
                    }
                } else check(state == "playing")
            }
            else -> error("Unknown receiver command")
        }
    }
}
