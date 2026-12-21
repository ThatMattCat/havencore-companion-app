package ai.havencore.companion.pairing

import ai.havencore.companion.net.HavenJson
import ai.havencore.companion.net.MAX_CLIP_BYTES
import ai.havencore.companion.net.limitedText
import ai.havencore.companion.net.studioRequest
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.io.File
import java.util.UUID

@Serializable
internal data class Speaker(
    val entity_id: String, val name: String, val volume: Int?, val revision: String?,
    val wake_revision: String? = null,
) {
    val available get() = revision != null && volume != null
    val standby get() = wake_revision != null && revision == null

    fun validate() {
        require(entity_id.matches(Regex("media_player\\.[a-z0-9_]+")) && name.isNotBlank())
        require(volume == null || volume in 0..100)
        require(revision == null || volume != null && wake_revision == null)
        (revision ?: wake_revision)?.let { require(UUID.fromString(it).toString() == it) }
    }
}

@Serializable
internal data class SpeakerRoute(val pairingId: String, val speaker: Speaker, val level: Int, val playId: String)

@Serializable
internal data class Playback(val entity_id: String, val play_id: String, val state: String, val volume: Int?)

// Use the pairing client's TLS policy and never replay a command after a lost response.
internal class SpeakerApi(private val http: OkHttpClient, private val saved: Pairing) {
    private val base = "${saved.origin}/api/companion/pairing/speakers"
    private fun request(path: String): Request.Builder {
        require(httpsOrigin(saved.origin) == saved.origin)
        return Request.Builder().url(base + path).header("Authorization", "Bearer ${saved.credential}")
    }

    suspend fun outputs(): List<Speaker> = http.studioRequest(request("").build()) { body ->
        val speakers = HavenJson.decodeFromString<List<Speaker>>(body.limitedText())
        require(speakers.distinctBy { it.entity_id }.size == speakers.size)
        speakers.forEach { it.validate() }
        speakers
    }

    suspend fun wake(target: Speaker): Speaker {
        require(target.standby)
        val url = "$base/wake".toHttpUrl().newBuilder()
            .addQueryParameter("entity_id", target.entity_id)
            .addQueryParameter("revision", target.wake_revision).build()
        val command = request("").url(url).post(OneShot(ByteArray(0).toRequestBody())).build()
        return http.studioRequest(command) { body ->
            HavenJson.decodeFromString<Speaker>(body.limitedText()).also {
                it.validate()
                check(it.entity_id == target.entity_id && it.name == target.name && it.available &&
                    it.revision != target.wake_revision)
            }
        }
    }

    suspend fun play(route: SpeakerRoute, file: File, mime: String): Playback {
        require(file.isFile && file.length() in 1..MAX_CLIP_BYTES && route.level in 1..100)
        val upload = file.asRequestBody(mime.toMediaType())
        val target = route.speaker
        val url = "$base/${UUID.fromString(route.playId)}".toHttpUrl().newBuilder()
            .addQueryParameter("entity_id", target.entity_id)
            .addQueryParameter("revision", requireNotNull(target.revision))
            .addQueryParameter("volume", route.level.toString()).build()
        return execute(route, request("").url(url).post(OneShot(upload)))
    }

    suspend fun status(route: SpeakerRoute, stop: Boolean = false): Playback {
        val path = "/${UUID.fromString(route.playId)}"
        val builder = if (stop) request("$path/stop").post(OneShot(ByteArray(0).toRequestBody()))
            else request(path)
        return execute(route, builder)
    }

    private suspend fun execute(route: SpeakerRoute, builder: Request.Builder): Playback {
        require(saved.id == route.pairingId)
        return http.studioRequest(builder.build(), 45) { body ->
            HavenJson.decodeFromString<Playback>(body.limitedText()).also {
                check(it.entity_id == route.speaker.entity_id && it.play_id == route.playId)
                if (it.state == "playing" || it.state == "queued") check(it.volume == route.level)
            }
        }
    }

    private class OneShot(private val body: RequestBody) : RequestBody() {
        override fun isOneShot() = true
        override fun contentType() = body.contentType()
        override fun contentLength() = body.contentLength()
        override fun writeTo(sink: BufferedSink) = body.writeTo(sink)
    }
}
