package ai.havencore.companion.net

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.io.File
import java.util.concurrent.TimeUnit

@Serializable
internal data class VisionUsage(
    @SerialName("prompt_tokens") val input: Int? = null,
    @SerialName("completion_tokens") val output: Int? = null,
    @SerialName("total_tokens") val total: Int? = null,
)

@Serializable
internal data class VisionResponse(
    val response: String,
    val model: String? = null,
    @SerialName("latency_ms") val latency: Long? = null,
    val usage: VisionUsage? = null,
)

/** Even a 503 with Retry-After: 0 must not replay a submission. */
internal fun RequestBody.singleSubmission() = object : RequestBody() {
    override fun isOneShot() = true
    override fun contentType() = this@singleSubmission.contentType()
    override fun contentLength() = this@singleSubmission.contentLength()
    override fun writeTo(sink: BufferedSink) = this@singleSubmission.writeTo(sink)
}

/** Standalone, user-initiated vision query. No chat turn or device tool call. */
class VisionApi(client: OkHttpClient) {
    private val http = client.newBuilder()
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(190, TimeUnit.SECONDS)
        .callTimeout(260, TimeUnit.SECONDS)
        .followRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    suspend fun ask(baseUrl: String, jpeg: ByteArray, question: String): String {
        require(jpeg.isNotEmpty())
        return submit(baseUrl, jpeg.toRequestBody("image/jpeg".toMediaType()), "photo.jpg", question).response
    }

    internal suspend fun analyze(baseUrl: String, file: File, question: String): VisionResponse {
        require(file.length() in 1..MAX_CLIP_BYTES)
        val mime = when (file.extension) {
            "jpg" -> "image/jpeg"
            "mp4", "webm" -> "video/${file.extension}"
            else -> error("Unsupported media")
        }
        return submit(baseUrl, file.asRequestBody(mime.toMediaType()), "media.${file.extension}", question)
    }

    private suspend fun submit(baseUrl: String, media: RequestBody, name: String, question: String): VisionResponse {
        require(question.isNotBlank())
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("prompt", question.trim())
            .addFormDataPart("file", name, media)
            .build()
        val request = Request.Builder().url("${baseUrl.trimEnd('/')}/api/vision/ask").post(body.singleSubmission()).build()
        return http.studioRequest(request) {
            val answer = HavenJson.decodeFromString<VisionResponse>(it.limitedText())
            require(answer.response.isNotBlank())
            answer.copy(response = answer.response.trim())
        }
    }
}
