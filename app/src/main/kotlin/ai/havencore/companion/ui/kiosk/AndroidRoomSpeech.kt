package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.audio.TtsPlayer
import ai.havencore.companion.net.SpeakStreamRequest
import ai.havencore.companion.net.StudioApi
import ai.havencore.companion.pairing.httpsOrigin
import ai.havencore.companion.voice.avatar.*
import ai.havencore.companion.wakeword.SileroVad
import ai.havencore.companion.wakeword.WakeCaptureSession
import android.animation.ValueAnimator
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** Keep focus through capture, transcription and playback. No global volume changes or auto-resume. */
internal class AndroidRoomSpeech(
    private val context: Context,
    origin: String,
    private val avatar: Boolean,
) : RoomSpeech {
    private val api = StudioApi(client, requireNotNull(httpsOrigin(origin)))
    private val manager = context.getSystemService(AudioManager::class.java)
    private var focus: AudioFocusRequest? = null
    private var player: TtsPlayer? = null

    override fun takeFocus(interrupted: () -> Unit): Boolean {
        if (!context.hasMicAccess() || manager.mode != AudioManager.MODE_NORMAL) return false
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener({ change ->
                if (change < 0 && focus != null) interrupted()
            }, Handler(Looper.getMainLooper())).build()
        if (manager.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        focus = request
        return true
    }

    override suspend fun listen(followUp: Boolean, peak: (Int) -> Unit, processing: () -> Unit): String? {
        // Let a stopped clip, wake engine or previous turn release its audio path.
        delay(if (manager.isMusicActive) 450 else 75)
        check(!manager.isMusicActive && context.hasMicAccess())
        val dir = File(context.cacheDir, "room-voice")
        try {
            val capture = withContext(Dispatchers.IO) {
                clearRecordings(dir)
                SileroVad(context).use { vad ->
                    WakeCaptureSession(context, vad).capture(dir,
                        waitForSpeechMs = if (followUp) 5_000 else WakeCaptureSession.MAX_CAPTURE_MS,
                        onPeak = peak).getOrThrow()
                }
            }
            if (!capture.hadSpeech) return null
            processing()
            return api.transcribe(capture.file, "audio/wav", "en")
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { clearRecordings(dir) }
        }
    }

    private fun clearRecordings(dir: File) {
        dir.listFiles()?.filter { it.name.startsWith("wake-") && it.extension == "wav" }?.forEach { it.delete() }
    }

    override suspend fun speak(text: String, started: () -> Unit, mouth: (MouthShape) -> Unit) = coroutineScope {
        val output = player ?: TtsPlayer(context, manageFocus = false).also { player = it }
        val sync = if (avatar && ValueAnimator.areAnimatorsEnabled()) VisemeScheduler(output) else null
        val shapes = sync?.let { launch { it.currentShape.collect(mouth) } }
        try {
            output.startStream("room")
            sync?.setTimeline(VisemeTimeline())
            val watcher = launch {
                output.state.first { it == TtsPlayer.State.Playing || it is TtsPlayer.State.Error }
                check(output.state.value !is TtsPlayer.State.Error)
                started()
                output.state.first { it == TtsPlayer.State.Idle || it is TtsPlayer.State.Error }
                check(output.state.value == TtsPlayer.State.Idle)
            }
            api.speech(SpeakStreamRequest(text), syncMouth = sync != null).collect { chunk ->
                ensureActive()
                sync?.appendCues(chunk.cues, chunk.offsetMs)
                output.appendInMemory(chunk.bytes, chunk.offsetMs)
            }
            output.finishStream()
            watcher.join()
        } finally {
            shapes?.cancel()
            sync?.release()
            if (player === output) output.stop()
        }
    }

    override fun stop() {
        player?.stop()
        player?.release()
        player = null
        val request = focus
        focus = null
        if (request != null) manager.abandonAudioFocusRequest(request)
    }

    private companion object {
        val client = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).build()
    }
}
