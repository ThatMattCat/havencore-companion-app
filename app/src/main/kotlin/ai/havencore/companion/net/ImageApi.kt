package ai.havencore.companion.net

import ai.havencore.companion.pairing.httpsOrigin
import java.io.File
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
internal data class ImageSize(val ratio: String, val width: Int, val height: Int)

@Serializable
internal data class ImageRequest(
    val prompt: String,
    val seed: Long? = null,
    val steps: Int? = null,
    @SerialName("aspect_ratio") val aspectRatio: String = "1:1",
)

@Serializable
private data class Suggestion(val prompt: String)

@Serializable
private class Submission(val job_id: String, val status: String, val access_token: String)

@Serializable
internal data class ImageOutput(val url: String)

@Serializable
internal data class ImageStatus(
    @SerialName("job_id") val id: String,
    val status: String,
    @SerialName("elapsed_ms") val elapsed: Long = 0,
    val images: List<ImageOutput> = emptyList(),
)

@Serializable
internal data class ImageGrant(val id: String, val sealedToken: String) {
    fun output(index: Int) = "/api/comfy/jobs/$id/outputs/$index"
}

/** The job grant covers one job on one HTTPS origin. No legacy static output fallback. */
internal class ImageApi(shared: OkHttpClient, base: String, private val key: () -> SecretKey) {
    private val http = shared.newBuilder().apply {
        interceptors().clear()
        networkInterceptors().clear()
    }.followRedirects(false).retryOnConnectionFailure(false).build()
    private val origin = httpsOrigin(base)
    private val jobId = Regex("[a-zA-Z0-9_-]{1,128}")

    suspend fun enhance(prompt: String, ratio: String): String {
        require(origin != null && prompt.isNotBlank() && prompt.length <= 4000)
        val args = ImageRequest(prompt.trim(), aspectRatio = ratio)
        val body = HavenJson.encodeToString(ImageRequest.serializer(), args)
            .toRequestBody("application/json".toMediaType()).singleSubmission()
        val request = Request.Builder().url("$origin/api/comfy/enhance").post(body).build()
        return http.newBuilder().readTimeout(50, TimeUnit.SECONDS).build().studioRequest(request, 50) {
            HavenJson.decodeFromString<Suggestion>(it.limitedText()).prompt.trim().also { text ->
                require(text.isNotEmpty() && text.length <= 4000)
            }
        }
    }

    suspend fun submit(args: ImageRequest): ImageGrant {
        require(args.prompt.isNotBlank() && origin != null)
        val body = HavenJson.encodeToString(ImageRequest.serializer(), args)
            .toRequestBody("application/json".toMediaType()).singleSubmission()
        val request = Request.Builder().url("$origin/api/comfy/jobs").post(body).build()
        return http.studioRequest(request, 20) {
            val job = HavenJson.decodeFromString<Submission>(it.limitedText())
            require(job.status == "pending" && jobId.matches(job.job_id))
            require(job.access_token.matches(Regex("[A-Za-z0-9_-]{43}")))
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            check(cipher.iv.size == 12)
            cipher.updateAAD("$origin/${job.job_id}".encodeToByteArray())
            val bytes = cipher.iv + cipher.doFinal(job.access_token.encodeToByteArray())
            ImageGrant(job.job_id, Base64.getEncoder().encodeToString(bytes))
        }
    }

    private suspend fun authorized(grant: ImageGrant, path: String): Request = withContext(Dispatchers.IO) {
        require(origin != null && jobId.matches(grant.id))
        val bytes = Base64.getDecoder().decode(grant.sealedToken)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD("$origin/${grant.id}".encodeToByteArray())
        val token = cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
        Request.Builder().url("$origin$path").header("Authorization", "Bearer $token").build()
    }

    suspend fun status(grant: ImageGrant): ImageStatus {
        val request = authorized(grant, "/api/comfy/jobs/${grant.id}")
        return http.studioRequest(request, 15) {
            HavenJson.decodeFromString<ImageStatus>(it.limitedText()).also { job ->
                require(job.id == grant.id && job.elapsed >= 0)
            }
        }
    }

    suspend fun download(grant: ImageGrant, index: Int, target: File) {
        val request = authorized(grant, grant.output(index))
        http.studioRequest(request, 45) {
            require(it.contentType()?.let { type -> type.type == "image" && type.subtype == "png" } == true)
            it.byteStream().copyClip(target)
        }
    }
}
