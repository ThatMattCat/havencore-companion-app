package ai.havencore.companion.ui.studio

import ai.havencore.companion.R.string as S
import ai.havencore.companion.net.HavenJson
import ai.havencore.companion.net.StudioHttpError
import ai.havencore.companion.pairing.*
import androidx.compose.runtime.*
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import java.io.File
import java.util.UUID

internal fun audioError(e: Exception, fallback: Int) = when ((e as? StudioHttpError)?.code) {
    401 -> S.room_revoked
    403 -> S.audio_denied
    413, 415 -> S.speaker_format
    409 -> S.audio_changed
    else -> if (e is RoomError) S.room_revoked else fallback
}

/** Keep the exact selection for status and stop, never the clip or permission to resend. */
internal class AudioSender(
    private val scope: CoroutineScope,
    private val saved: SavedStateHandle,
    private val current: (File) -> Boolean,
    private val api: suspend (String) -> RoomAudioApi,
) {
    var route by mutableStateOf(saved.get<String>("receiverRoute")?.let {
        runCatching { HavenJson.decodeFromString<AudioRoute>(it) }.getOrNull()
    })
        private set
    var clip by mutableStateOf<OutputClip?>(null)
        private set
    var expanded by mutableStateOf(false)
    var tracks by mutableStateOf<List<AudioTrack>>(emptyList())
        private set
    var phase by mutableIntStateOf(S.speaker_unknown)
        private set
    private var monitor: Job? = null
    private var visible = false
    val busy get() = phase == S.speaker_sending || phase == S.speaker_stopping
    val done get() = phase in setOf(S.audio_finished, S.audio_interrupted, S.speaker_unsent, S.audio_changed,
        S.audio_denied, S.room_revoked, S.speaker_format)
    val uncertain get() = phase in setOf(S.speaker_unknown, S.speaker_stop_unknown)

    fun open(source: OutputClip) {
        if (route != null) return
        clip = source
        expanded = true
    }

    fun close() {
        clip = null
        expanded = false
    }

    fun clear() {
        monitor?.cancel()
        saved.remove<String>("receiverRoute")
        route = null
        tracks = emptyList()
        close()
    }

    fun visible(value: Boolean) {
        visible = value
        if (value) {
            if (!busy && !done) watch()
        } else {
            monitor?.cancel()
            if (!busy && !done) phase = S.speaker_unknown
        }
    }

    suspend fun list(id: String) = api(id).outputs()

    fun play(source: OutputClip, id: String, targets: List<AudioTarget>, level: Int) {
        if (route != null || source != clip || targets.isEmpty()) return
        val receipt = AudioRoute(id, UUID.randomUUID().toString(), targets, level)
        route = receipt
        saved["receiverRoute"] = HavenJson.encodeToString(receipt)
        phase = S.speaker_sending
        clip = null
        scope.launch {
            var submitted = false
            try {
                val available = list(id)
                val client = api(id)
                if (route != receipt) return@launch
                if (!visible || !current(source.file) || !available.containsAll(targets)) {
                    phase = S.audio_changed
                    return@launch
                }
                submitted = true
                val result = client.send(receipt, source.file, source.mime)
                if (route == receipt) {
                    update(result)
                    if (visible) watch()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (route == receipt) phase = audioError(e, if (submitted) S.speaker_unknown else S.speaker_unsent)
            }
        }
    }

    private fun update(report: AudioReport) {
        tracks = report.outputs
        val states = tracks.map { it.state }
        phase = when {
            states.all { it == "stopped" } -> S.audio_finished
            states.all { it in listOf("stopped", "lost", "failed") } -> S.audio_interrupted
            "stopping" in states -> S.audio_wait_stop
            "playing" in states -> S.speaker_playing
            states.any { it in listOf("queued", "loading", "starting") } -> S.speaker_queued
            else -> S.speaker_unknown
        }
    }

    fun watch(stop: Boolean = false) {
        val receipt = route ?: return
        if (busy || done) return
        monitor?.cancel()
        if (stop) phase = S.speaker_stopping
        monitor = scope.launch {
            var stopping = stop
            try {
                while (isActive) {
                    update(api(receipt.owner).status(receipt, stopping))
                    stopping = false
                    if (done || uncertain) break
                    delay(1_000)
                }
            } catch (e: CancellationException) {
                if (stopping) phase = S.speaker_stop_unknown
                throw e
            } catch (e: Exception) {
                phase = audioError(e, if (stopping) S.speaker_stop_unknown else S.speaker_unknown)
            }
        }
    }
}
