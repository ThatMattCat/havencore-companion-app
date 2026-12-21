package ai.havencore.companion.ui.studio

import ai.havencore.companion.AppContainer
import ai.havencore.companion.R.string as S
import ai.havencore.companion.net.HavenJson
import ai.havencore.companion.net.MAX_CLIP_BYTES
import ai.havencore.companion.net.StudioHttpError
import ai.havencore.companion.pairing.*
import androidx.compose.runtime.*
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.File
import java.util.UUID

internal data class OutputClip(val file: File, val mime: String)

internal class SpeakerController(
    private val app: AppContainer,
    url: String,
    private val scope: CoroutineScope,
    private val saved: SavedStateHandle,
    private val currentFile: (File) -> Boolean,
) {
    val origin = httpsOrigin(url)
    val pairing = app.pairing.state
    var clip by mutableStateOf<OutputClip?>(null)
        private set
    var expanded by mutableStateOf(false)
        private set
    // Only a receipt survives recreation. Restoration can check or stop, never send.
    var route by mutableStateOf(saved.get<String>("playback")?.let {
        runCatching { HavenJson.decodeFromString<SpeakerRoute>(it) }.getOrNull()
    })
        private set
    var phase by mutableIntStateOf(S.speaker_unknown)
        private set
    var checking by mutableStateOf(false)
        private set
    val busy get() = phase == S.speaker_sending || phase == S.speaker_stopping
    val terminal get() = phase in setOf(S.speaker_stopped, S.speaker_cancelled, S.speaker_changed, S.speaker_format,
        S.speaker_denied, S.speaker_unsent, S.room_revoked)
    private var monitor: Job? = null
    private var visible = false

    fun open(source: OutputClip) {
        if (route != null) return
        clip = source
        expanded = true
    }

    fun showControls() {
        expanded = true
    }

    fun minimize() {
        expanded = false
        clip = null
    }

    fun clear() {
        if (busy) return
        monitor?.cancel()
        saved.remove<String>("playback")
        route = null
        minimize()
    }

    val android = AudioSender(scope, saved, currentFile) { id ->
        withContext(Dispatchers.IO) {
            checkOrigin()
            app.pairing.roomAudio(checkNotNull(origin), id)
        }
    }

    private suspend fun checkOrigin() {
        if (origin == null || app.display.active.value || app.settings.wallDisplayEnabled() ||
            httpsOrigin(app.settings.configFlow.first().baseUrl) != origin) throw RoomError(401)
    }

    private suspend fun api(id: String) = withContext(Dispatchers.IO) {
        checkOrigin()
        app.pairing.speakers(checkNotNull(origin), id)
    }

    suspend fun list(id: String) = api(id).outputs()

    suspend fun wake(id: String, target: Speaker) = api(id).wake(target)

    fun play(source: OutputClip, id: String, target: Speaker, volume: Int) {
        if (route != null || clip != source || !target.available || volume !in 1..100) return
        val output = SpeakerRoute(id, target, volume, UUID.randomUUID().toString())
        route = output
        saved["playback"] = HavenJson.encodeToString(SpeakerRoute.serializer(), output)
        phase = S.speaker_sending
        clip = null
        scope.launch {
            var submitted = false
            phase = try {
                // Check again before sending even the first byte to the agent.
                val available = target in list(id)
                val client = api(id)
                if (!available || !currentFile(source.file) || source.file.length() !in 1..MAX_CLIP_BYTES) {
                    S.speaker_changed
                } else {
                    submitted = true
                    val response = client.play(output, source.file, source.mime)
                    if (response.state == "queued") S.speaker_queued else S.speaker_unknown
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                when ((e as? StudioHttpError)?.code) {
                    409 -> S.speaker_changed
                    413, 415 -> S.speaker_format
                    else -> speakerError(e, if (submitted) S.speaker_unknown else S.speaker_unsent)
                }
            }
            if (visible && phase == S.speaker_queued) checkStatus()
        }
    }

    fun resume() {
        visible = true
        if (!busy && !terminal) checkStatus()
    }

    fun pause() {
        visible = false
        monitor?.cancel()
        if (!busy && !terminal) phase = S.speaker_unknown
    }

    fun checkStatus() {
        val output = route ?: return
        if (busy || terminal) return
        monitor?.cancel()
        monitor = scope.launch {
            try {
                checking = true
                var attempts = 0
                while (isActive) {
                    val response = api(output.pairingId).status(output)
                    checking = false
                    phase = when (response.state) {
                        "stopped" -> S.speaker_stopped
                        "cancelled" -> S.speaker_cancelled
                        "playing" -> S.speaker_playing
                        "queued" -> if (++attempts < 15) S.speaker_queued else S.speaker_unknown
                        else -> S.speaker_unknown
                    }
                    if (phase != S.speaker_playing && phase != S.speaker_queued) break
                    delay(if (phase == S.speaker_queued) 1000 else 2400)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                phase = speakerError(e, S.speaker_unknown)
            } finally {
                checking = false
            }
        }
    }

    fun stop() {
        val output = route ?: return
        if (busy || terminal) return
        monitor?.cancel()
        phase = S.speaker_stopping
        scope.launch {
            phase = try {
                val result = api(output.pairingId).status(output, stop = true)
                when (result.state) {
                    "stopped" -> S.speaker_stopped
                    "cancelled" -> S.speaker_cancelled
                    else -> S.speaker_stop_unknown
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                speakerError(e, S.speaker_stop_unknown)
            }
        }
    }
}

internal fun speakerError(error: Exception, fallback: Int) = when ((error as? StudioHttpError)?.code) {
    401 -> S.room_revoked
    403 -> S.speaker_denied
    else -> if (error is RoomError) S.room_revoked else fallback
}
