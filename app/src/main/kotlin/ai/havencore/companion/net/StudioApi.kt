package ai.havencore.companion.net

import ai.havencore.companion.voice.avatar.VisemeTimeline
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

@Serializable
internal data class StudioVoice(val id: String, val label: String, val kind: String? = null)

@Serializable
internal data class SpeechCapabilities(
    val provider: String? = null,
    val speed: Boolean = false,
    val streaming: Boolean = false,
    @kotlinx.serialization.SerialName("preview_formats") val previewFormats: List<String> = listOf("wav"),
)

@Serializable
internal data class VoiceList(
    val voices: List<StudioVoice>,
    val default: String,
    val formats: List<String>,
    val capabilities: SpeechCapabilities = SpeechCapabilities(),
    val fallback: Boolean = false,
) {
    val playable get() = capabilities.previewFormats.filter { it in formats && it in listOf("wav", "flac", "opus") }
}

@Serializable
internal data class ServiceStatus(
    val status: String,
    val job_grants: Boolean = false,
    val aspect_ratios: List<ImageSize> = emptyList(),
    val enhance: Boolean = false,
)

/** Explicit studio requests have their own cancellation and timeout policy. No redirects,
 * retries, chat credentials, original file names or server error bodies. */
internal class StudioApi(shared: OkHttpClient, url: String) {
    private val http = shared.newBuilder().followRedirects(false).retryOnConnectionFailure(false)
        .writeTimeout(60, TimeUnit.SECONDS).readTimeout(130, TimeUnit.SECONDS).build()
    private val base = url.trimEnd('/')

    private suspend inline fun <reified T> get(path: String): T =
        http.studioRequest(Request.Builder().url("$base/api/$path").build(), 10) {
            HavenJson.decodeFromString<T>(it.limitedText())
        }

    suspend fun capabilities(service: String): ServiceStatus? =
        get<ServiceStatus>("$service/health").takeIf {
            it.status in listOf("healthy", "ok") && (service != "comfy" || it.job_grants)
        }

    suspend fun healthy(service: String): Boolean = capabilities(service) != null

    suspend fun voices(): VoiceList = get<VoiceList>("tts/voices").also {
        require(!it.fallback && it.playable.isNotEmpty() && it.voices.any { v -> v.id == it.default })
    }

    suspend fun transcribe(file: File, mime: String, language: String): String =
        http.studioRequest(transcriptionRequest(base, file, language.ifBlank { "auto" }, mime)) {
            HavenJson.decodeFromString<TranscribeResponse>(it.limitedText()).text.trim()
        }

    private fun speechRequest(path: String, args: SpeakStreamRequest) =
        Request.Builder().url("$base/api/tts/$path")
            .post(HavenJson.encodeToString(SpeakStreamRequest.serializer(), args)
                .toRequestBody("application/json".toMediaType())).build()

    suspend fun generate(args: SpeakStreamRequest, dir: File): File =
        http.studioRequest(speechRequest("speak", args)) { body ->
            val type = requireNotNull(body.contentType())
            require(type.type == "audio")
            val extension = when (type.subtype) {
                "wav", "x-wav" -> "wav"
                "flac", "x-flac" -> "flac"
                "ogg" -> "ogg"
                "mpeg" -> "mp3"
                "aac" -> "aac"
                else -> throw IOException("Unsupported audio")
            }
            File.createTempFile("speech-", ".$extension", dir).also { file ->
                try {
                    body.byteStream().copyClip(file)
                } catch (e: Exception) {
                    file.delete()
                    throw e
                }
            }
        }

    data class SpeechChunk(val bytes: ByteArray, val offsetMs: Long,
        val cues: List<VisemeTimeline.Cue> = emptyList())

    /** A truncated or reordered stream must never become an exportable recording. */
    fun stream(args: SpeakStreamRequest): Flow<ByteArray> = speech(args, syncMouth = false).map { it.bytes }

    // The server emits chunk-local cues immediately after each WAV. Hold at most one
    // sentence for the avatar so even the first vowel is ready when playback starts.
    fun speech(args: SpeakStreamRequest, syncMouth: Boolean): Flow<SpeechChunk> = channelFlow {
        var pending: SpeechChunk? = null
        fun flush() {
            pending?.let { trySendBlocking(it).getOrThrow() }
            pending = null
        }
        http.studioRequest(speechRequest("speak/stream", args)) { body ->
            val source = body.source()
            var count = 0
            var started = false
            var bytes = 0L
            while (true) {
                val line = source.readUtf8LineStrict(MAX_CLIP_BYTES * 2)
                if (line.isBlank()) continue
                when (val event = HavenJson.decodeFromString<TtsStreamEvent>(line)) {
                    is TtsStreamEvent.Start -> {
                        require(!started && event.audioFormat == "wav")
                        started = true
                    }
                    is TtsStreamEvent.Audio -> {
                        require(started && event.seq == count)
                        val audio = event.decode()
                        bytes += audio.size
                        require(bytes <= MAX_CLIP_BYTES)
                        require(audio.isNotEmpty() && event.offsetMs >= 0)
                        flush()
                        pending = SpeechChunk(audio, event.offsetMs)
                        if (!syncMouth) flush()
                        count++
                    }
                    is TtsStreamEvent.Done -> {
                        require(count > 0 && event.sentences == count)
                        flush()
                        break
                    }
                    is TtsStreamEvent.Err -> throw IOException("Speech failed")
                    is TtsStreamEvent.Visemes -> if (syncMouth && event.seq == count - 1 &&
                        pending?.offsetMs == event.offsetMs) {
                        pending = pending?.copy(cues = event.cues)
                        flush()
                    }
                }
            }
        }
    }.buffer(1)
}

internal const val MAX_CLIP_BYTES = 24L * 1024 * 1024

internal fun java.io.InputStream.copyClip(file: File) {
    file.outputStream().use { output ->
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            total += read
            require(total <= MAX_CLIP_BYTES)
            output.write(buffer, 0, read)
        }
        require(total > 0)
    }
}

internal class StudioHttpError(val code: Int) : IOException("HTTP $code")

internal suspend fun <T> OkHttpClient.studioRequest(req: Request, timeout: Long = 0, read: (ResponseBody) -> T): T =
    suspendCancellableCoroutine { result ->
        val call = newCall(req)
        if (timeout > 0) call.timeout().timeout(timeout, TimeUnit.SECONDS)
        result.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = result.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) {
                result.resumeWith(runCatching {
                    response.use {
                        if (!it.isSuccessful) throw StudioHttpError(it.code)
                        read(requireNotNull(it.body))
                    }
                })
            }
        })
    }

internal fun ResponseBody.limitedText(): String {
    require(!source().request(1024L * 1024))
    return string()
}
