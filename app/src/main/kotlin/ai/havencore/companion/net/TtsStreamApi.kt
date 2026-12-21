package ai.havencore.companion.net

import ai.havencore.companion.voice.avatar.VisemeTimeline
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonClassDiscriminator
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

@Serializable
internal data class SpeakStreamRequest(
    val text: String,
    val voice: String? = null,
    val format: String? = null,
    val speed: Float? = null,
    @SerialName("force_voice") val forceVoice: Boolean? = null,
)

/**
 * One event in the NDJSON stream emitted by `POST /api/tts/speak/stream`.
 *
 * The agent proxies the upstream Chatterbox-Turbo stream as one JSON
 * object per line: a [Start] header, then alternating [Audio] + [Visemes]
 * events keyed by `seq`, then [Done] (or [Err] on terminal failure).
 *
 * Each [Audio] chunk's `data` field is a base64-encoded self-contained
 * WAV file. [Visemes] cues carry per-chunk Rhubarb mouth-cue arrays whose
 * `start`/`end` values are *chunk-local* — the consumer must shift them
 * by [Visemes.offsetMs] to align with the cumulative playback position.
 *
 * Schema is owned by `services/text-to-speech/app/streaming.py`.
 */
@OptIn(ExperimentalSerializationApi::class)
@JsonClassDiscriminator("type")
@Serializable
sealed interface TtsStreamEvent {

    @Serializable
    @SerialName("start")
    data class Start(
        @SerialName("stream_id") val streamId: String = "",
        @SerialName("sample_rate") val sampleRate: Int = 24_000,
        @SerialName("audio_format") val audioFormat: String = "wav",
        @SerialName("audio_mime") val audioMime: String = "audio/wav",
        @SerialName("total_sentences") val totalSentences: Int = 0,
        val voice: String? = null,
    ) : TtsStreamEvent

    @Serializable
    @SerialName("audio")
    data class Audio(
        val seq: Int,
        @SerialName("offset_ms") val offsetMs: Long,
        @SerialName("duration_ms") val durationMs: Long,
        val data: String,
    ) : TtsStreamEvent {
        // Lazy decode so the Flow consumer can decide whether to bear the
        // base64 cost on the IO thread (player path) or skip it entirely
        // (debug / logging path that only cares about seq + duration).
        fun decode(): ByteArray = Base64.decode(data, Base64.DEFAULT)
    }

    @Serializable
    @SerialName("visemes")
    data class Visemes(
        val seq: Int,
        @SerialName("offset_ms") val offsetMs: Long,
        @SerialName("duration_ms") val durationMs: Long,
        val cues: List<VisemeTimeline.Cue> = emptyList(),
    ) : TtsStreamEvent

    @Serializable
    @SerialName("done")
    data class Done(
        @SerialName("total_ms") val totalMs: Long = 0,
        val sentences: Int = 0,
    ) : TtsStreamEvent

    @Serializable
    @SerialName("error")
    data class Err(
        val seq: Int = 0,
        val detail: String = "",
    ) : TtsStreamEvent
}

/**
 * NDJSON streaming TTS client. Mirrors [TtsApi] on the request side (same
 * voice / force_voice resolution proxied through the agent) but returns
 * a `Flow<TtsStreamEvent>` that emits events as they arrive instead of
 * buffering the whole audio response.
 *
 * On a non-success HTTP response the flow rejects with
 * [IllegalStateException]; callers can fall back to [TtsApi.speak].
 */
class TtsStreamApi(sharedClient: OkHttpClient) {

    private val client: OkHttpClient = sharedClient.newBuilder()
        // No overall call timeout — a 30 s reply with 5 sentences naturally
        // takes 10+ s of wall clock. The per-read inactivity timeout below
        // catches a wedged upstream without bounding healthy streams.
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun speak(
        baseUrl: String,
        text: String,
        voice: String? = null,
        forceVoice: Boolean = false,
    ): Flow<TtsStreamEvent> = flow {
        require(baseUrl.isNotBlank()) { "Server URL is empty" }
        val trimmed = text.trim()
        require(trimmed.isNotEmpty()) { "text is empty" }

        val url = "${baseUrl.trimEnd('/')}/api/tts/speak/stream"
        val payload = HavenJson.encodeToString(
            SpeakStreamRequest.serializer(),
            SpeakStreamRequest(
                text = trimmed,
                voice = voice,
                forceVoice = if (forceVoice) true else null,
            ),
        )
        val req = Request.Builder()
            .url(url)
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                val detail = resp.body?.string()?.take(200).orEmpty()
                error("HTTP ${resp.code}${if (detail.isNotBlank()) ": $detail" else ""}")
            }
            val source = resp.body?.source() ?: error("empty TTS stream body")
            var count = 0
            while (true) {
                val line = source.readUtf8Line() ?: break
                if (line.isBlank()) continue
                val event = try {
                    HavenJson.decodeFromString(TtsStreamEvent.serializer(), line)
                } catch (t: Throwable) {
                    // Malformed line: log and continue. A single bad line
                    // shouldn't abort an otherwise healthy stream.
                    Log.w(TAG, "skipping bad line (${t.message}): ${line.take(120)}")
                    continue
                }
                count++
                emit(event)
            }
            Log.i(TAG, "stream ok: $count events")
        }
    }.flowOn(Dispatchers.IO)

    private companion object {
        const val TAG = "TtsStreamApi"
    }
}
