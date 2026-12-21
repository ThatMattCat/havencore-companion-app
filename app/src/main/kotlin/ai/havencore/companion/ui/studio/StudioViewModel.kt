package ai.havencore.companion.ui.studio

import ai.havencore.companion.AppContainer
import ai.havencore.companion.R.string as S
import ai.havencore.companion.audio.MicRecorder
import ai.havencore.companion.audio.SpeechWave
import ai.havencore.companion.audio.TtsPlayer
import ai.havencore.companion.net.*
import ai.havencore.companion.ui.today.HomeSource
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.core.content.FileProvider
import androidx.core.os.bundleOf
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID

@Serializable
internal data class AudioClip(val name: String, val mime: String)

@Serializable
internal data class Transcription(
    val clip: AudioClip? = null,
    val language: String = "",
    val text: String = "",
    val elapsed: Long? = null,
)

@Serializable
internal data class Script(
    val text: String = "",
    val voice: String? = null,
    val format: String = "wav",
    val speed: Float = 1f,
    val stream: Boolean = false,
)

@Serializable
internal data class StudioDraft(
    val imported: Boolean = false,
    val recording: Transcription = Transcription(),
    val picked: Transcription = Transcription(),
    val script: Script = Script(),
    val result: String? = null,
    val elapsed: Long = 0,
    val chunks: Int = 0,
) {
    val input get() = if (imported) picked else recording
}

internal enum class Work { Starting, Recording, Stopping, Importing, Transcribing, Generating, Streaming, Saving }

internal class StudioViewModel(
    private val app: AppContainer,
    private val url: String,
    saved: SavedStateHandle,
) : ViewModel() {
    private val context get() = app.appContext
    private val api = StudioApi(app.http, url)
    private val inputs = File(context.cacheDir, "studio-input")
    private val outputs = File(context.cacheDir, "studio-output")
    private val microphone = MicRecorder(context)
    private val live = lazy { TtsPlayer(context) }
    val speakers = SpeakerController(app, url, viewModelScope, saved) { file ->
        work == null && (file == inputFile() || file == resultFile())
    }
    val destination = url.toHttpUrlOrNull()?.host.orEmpty()
    val amplitude = microphone.currentAmplitude

    // Stored by the server-specific Home view model. Audio stays in private cache.
    var draft by mutableStateOf(saved.get<android.os.Bundle>("draft")?.getString("json")?.let {
        runCatching { HavenJson.decodeFromString<StudioDraft>(it) }.getOrNull()
    } ?: StudioDraft())
        private set
    var work by mutableStateOf<Work?>(null)
        private set
    var error by mutableStateOf<Int?>(null)
    fun clearFeedback() {
        error = null
        savedAudio = false
    }
    var savedAudio by mutableStateOf(false)
        private set
    var started by mutableLongStateOf(0)
        private set
    var received by mutableIntStateOf(0)
        private set
    private var task: Job? = null

    val speech = HomeSource(viewModelScope) {
        checkService { if (api.healthy("tts")) api.voices() else null }
    }
    val recognition = HomeSource(viewModelScope) {
        checkService { api.healthy("stt").takeIf { it } }
    }

    private suspend fun <T> checkService(load: suspend () -> T): T? = try {
        load()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    init {
        saved.setSavedStateProvider("draft") {
            bundleOf("json" to HavenJson.encodeToString(StudioDraft.serializer(), draft))
        }
        viewModelScope.launch(Dispatchers.IO) {
            val cutoff = System.currentTimeMillis() - 24 * MicRecorder.ONE_HOUR_MS
            for (dir in listOf(inputs, outputs)) {
                dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
            }
        }
    }

    fun inputFile() = draft.input.clip?.let { File(inputs, it.name) }
    fun resultFile() = draft.result?.let { File(outputs, it) }

    fun chooseInput(imported: Boolean) {
        if (work != null) return
        error = null
        draft = draft.copy(imported = imported)
    }

    fun edit(input: Transcription) {
        draft = if (draft.imported) draft.copy(picked = input) else draft.copy(recording = input)
    }

    fun edit(script: Script) {
        if (work != null || script == draft.script) return
        clearFeedback()
        draft = draft.copy(script = script, result = null)
    }

    fun discardInput() {
        inputFile()?.delete()
        edit(Transcription(language = draft.input.language))
        error = null
    }

    private fun run(kind: Work, failure: Int, action: suspend () -> Unit) {
        if (work != null) return
        work = kind
        clearFeedback()
        started = SystemClock.elapsedRealtime()
        task = viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = failure
            } finally {
                work = null
            }
        }
    }

    fun cancel() {
        task?.cancel()
    }

    fun leave() {
        when (work) {
            Work.Starting, Work.Recording -> stopMic()
            Work.Streaming, Work.Generating, Work.Transcribing -> cancel()
            else -> Unit
        }
    }

    // Pair every successful start with a stop or cancel, even if Android pauses
    // during MediaRecorder.prepare(). Never resume a recording on recreation.
    private var finishCapture: CompletableDeferred<Unit>? = null

    fun record() {
        if (work != null || draft.imported) return
        val finish = CompletableDeferred<Unit>()
        finishCapture = finish
        run(Work.Starting, S.studio_mic_error) {
            try {
                withContext(NonCancellable) { microphone.start().getOrThrow() }
                work = Work.Recording
                started = SystemClock.elapsedRealtime()
                withTimeoutOrNull(600_000) { finish.await() }
                work = Work.Stopping
                val file = withContext(NonCancellable) { microphone.stop().getOrThrow() }
                if (!currentCoroutineContext().isActive) {
                    file.delete()
                    return@run
                }
                val state = microphone.state.value as? MicRecorder.State.Stopped
                if (state?.hasSpeech() != true) {
                    file.delete()
                    error = S.studio_silent
                } else {
                    inputs.mkdirs()
                    val dest = File(inputs, "${UUID.randomUUID()}.m4a")
                    check(file.renameTo(dest))
                    replaceClip(AudioClip(dest.name, "audio/mp4"))
                }
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { microphone.cancel() }
                finishCapture = null
            }
        }
    }

    fun stopMic() {
        finishCapture?.complete(Unit)
    }

    private fun replaceClip(clip: AudioClip) {
        inputFile()?.delete()
        edit(Transcription(clip, language = draft.input.language))
    }

    fun importClip(uri: Uri) {
        if (!draft.imported) return
        run(Work.Importing, S.studio_import_error) {
            val clip = withContext(Dispatchers.IO) {
                require(uri.scheme == "content" && uri.authority != "${context.packageName}.fileprovider")
                val resolver = context.contentResolver
                val mime = requireNotNull(resolver.getType(uri)).substringBefore(';').lowercase()
                require(mime.startsWith("audio/"))
                val ext = when (mime) {
                    "audio/wav", "audio/x-wav", "audio/wave" -> "wav"
                    "audio/mp4", "audio/x-m4a" -> "m4a"
                    else -> android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "audio"
                }
                inputs.mkdirs()
                val file = File.createTempFile("import-", ".$ext", inputs)
                try {
                    requireNotNull(resolver.openInputStream(uri)).use { it.copyClip(file) }
                    AudioClip(file.name, mime)
                } catch (e: Exception) {
                    file.delete()
                    throw e
                }
            }
            replaceClip(clip)
        }
    }

    private suspend fun verifyDestination() {
        check(app.settings.configFlow.first().baseUrl == url && !app.settings.wallDisplayEnabled())
    }

    fun transcribe() {
        val source = draft.input
        val clip = source.clip ?: return
        if (recognition.failed || recognition.refreshing || recognition.value != true) return
        run(Work.Transcribing, S.studio_transcribe_error) {
            verifyDestination()
            val file = File(inputs, clip.name)
            require(file.length() in 1..MAX_CLIP_BYTES)
            val text = api.transcribe(file, clip.mime, source.language)
            if (text.isBlank()) error = S.studio_silent
            else {
                require(text.length <= MAX_TRANSCRIPT)
                edit(source.copy(text = text, elapsed = SystemClock.elapsedRealtime() - started))
            }
        }
    }

    fun generate() {
        val script = draft.script
        val list = speech.value ?: return
        if (speech.failed || speech.refreshing || script.text.isBlank() || work != null) return
        val voice = script.voice ?: list.default
        if (list.voices.none { it.id == voice }) return
        val streaming = script.stream && list.capabilities.streaming
        val args = SpeakStreamRequest(
            text = script.text.trim(), voice = voice, forceVoice = true,
            format = if (streaming) null else script.format.takeIf { it in list.playable } ?: list.playable.first(),
            speed = script.speed.takeIf { !streaming && list.capabilities.speed },
        )
        run(if (streaming) Work.Streaming else Work.Generating, S.studio_generate_error) {
            verifyDestination()
            received = 0
            outputs.mkdirs()
            if (streaming) stream(args)
            else {
                val file = api.generate(args, outputs)
                if (file.extension == "wav") withContext(Dispatchers.IO) { SpeechWave(file.readBytes()) }
                // Keep the actual voice with the result if the household default changes later.
                draft = draft.copy(script = script.copy(voice = voice), result = file.name,
                    elapsed = SystemClock.elapsedRealtime() - started, chunks = 0)
            }
        }
    }

    private suspend fun stream(args: SpeakStreamRequest) {
        val file = File.createTempFile("speech-", ".wav", outputs)
        val player = live.value
        var complete = false
        try {
            player.startStream(UUID.randomUUID().toString())
            var latency = 0L
            var offset = 0L
            RandomAccessFile(file, "rw").use { out ->
                var first: SpeechWave? = null
                api.stream(args).collect { bytes ->
                    if (received == 0) latency = SystemClock.elapsedRealtime() - started
                    val wave = withContext(Dispatchers.IO) {
                        SpeechWave(bytes).also {
                            require(first == null || first?.rate == it.rate)
                            it.appendTo(out)
                        }
                    }
                    if (first == null) first = wave
                    player.appendChunk(bytes, received++, offset)
                    offset += wave.size * 500L / wave.rate
                }
                requireNotNull(first).finish(out)
            }
            player.finishStream()
            complete = true
            draft = draft.copy(script = draft.script.copy(voice = args.voice), result = file.name,
                elapsed = latency, chunks = received)
            if (player.state.first { it is TtsPlayer.State.Idle || it is TtsPlayer.State.Error }
                is TtsPlayer.State.Error) error = S.studio_play_error
        } finally {
            player.stop()
            if (!complete) file.delete()
        }
    }

    fun share(file: File): Intent {
        require(file == resultFile() && file.isFile)
        return shareMedia(context, file, file.audioMime())
    }

    fun save(uri: Uri) = run(Work.Saving, S.studio_save_error) {
        val file = requireNotNull(resultFile())
        saveMedia(context, file, uri)
        savedAudio = true
    }

    override fun onCleared() {
        if (live.isInitialized()) live.value.release()
    }

    companion object {
        const val MAX_TRANSCRIPT = 24_000
        const val MAX_SCRIPT = 4_000
    }
}

internal fun File.audioMime() = when (extension) {
    "mp3" -> "audio/mpeg"
    "wav", "flac", "ogg", "aac" -> "audio/$extension"
    else -> error("Unknown output format")
}

internal fun shareMedia(context: android.content.Context, file: File, mime: String): Intent {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    return Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri(null, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

internal suspend fun saveMedia(context: android.content.Context, file: File, uri: Uri) =
    withContext(Dispatchers.IO) {
        require(uri.scheme == "content" && uri.authority?.substringAfterLast('@') != "${context.packageName}.fileprovider")
        file.inputStream().use { input ->
            requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { input.copyTo(it) }
        }
    }
