package ai.havencore.companion.pairing

import ai.havencore.companion.net.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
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
internal data class ReceiverOptions(val enabled: Boolean = false, val limit: Int = 35, val quietNights: Boolean = true) {
    fun quiet(hour: Int) = quietNights && (hour >= 22 || hour < 7)
}

@Serializable
internal data class AudioTarget(
    val id: String, val name: String, val area: String?, val shared: Boolean,
    val state: String, val revision: String?, val limit: Int?,
) {
    val available get() = state == "available" && revision != null && limit != null && limit in 1..100
}

@Serializable
internal data class AudioRoute(val owner: String, val playId: String, val targets: List<AudioTarget>, val volume: Int)

@Serializable
internal data class AudioTrack(val id: String, val state: String, val volume: Int? = null)

@Serializable
internal data class AudioReport(val play_id: String, val outputs: List<AudioTrack>)

@Serializable
internal data class ReceiverBeat(
    val session: String, val assignment: String?, val limit: Int, val quiet: Boolean,
    val play_id: String?, val state: String, val volume: Int?,
)

@Serializable
internal data class ReceiverAction(val action: String, val play_id: String? = null, val volume: Int? = null)

internal interface ReceiverTransport {
    suspend fun poll(beat: ReceiverBeat): ReceiverAction
    suspend fun fetch(id: String, session: String): ByteArray
}

internal class RoomAudioApi(private val http: OkHttpClient, private val saved: Pairing) : ReceiverTransport {
    private val base = "${saved.origin}/api/companion/pairing/receivers"
    private fun request(url: String): Request.Builder {
        require(httpsOrigin(saved.origin) == saved.origin)
        return Request.Builder().url(url).header("Authorization", "Bearer ${saved.credential}")
    }

    private fun post(url: String, body: RequestBody = byteArrayOf().toRequestBody()) =
        request(url).post(object : RequestBody() {
            override fun isOneShot() = true
            override fun contentType() = body.contentType()
            override fun contentLength() = body.contentLength()
            override fun writeTo(sink: BufferedSink) = body.writeTo(sink)
        }).build()

    suspend fun outputs() = http.studioRequest(request(base).build()) {
        HavenJson.decodeFromString<List<AudioTarget>>(it.limitedText()).also { rows ->
            check(rows.distinctBy { row -> row.id }.size == rows.size)
            rows.forEach { row ->
                check(UUID.fromString(row.id).toString() == row.id && row.id != saved.id && row.name.isNotBlank())
                row.revision?.let { rev -> check(UUID.fromString(rev).toString() == rev) }
            }
        }
    }

    suspend fun send(route: AudioRoute, file: File, mime: String): AudioReport {
        require(file.length() in 1..MAX_CLIP_BYTES && route.owner == saved.id)
        require(route.targets.size in 1..8 && route.targets.distinctBy { it.id }.size == route.targets.size)
        val url = "$base/${UUID.fromString(route.playId)}".toHttpUrl().newBuilder()
            .addQueryParameter("household", "true").addQueryParameter("volume", route.volume.toString())
        for (target in route.targets) {
            check(target.available && route.volume in 1..requireNotNull(target.limit))
            url.addQueryParameter("target", target.id).addQueryParameter("revision", target.revision)
        }
        return report(route, post(url.build().toString(), file.asRequestBody(mime.toMediaType())))
    }

    suspend fun status(route: AudioRoute, stop: Boolean = false): AudioReport {
        val url = "$base/${UUID.fromString(route.playId)}"
        return report(route, if (stop) post("$url/stop") else request(url).build())
    }

    private suspend fun report(route: AudioRoute, command: Request): AudioReport {
        require(route.owner == saved.id)
        return http.studioRequest(command, 30) { body ->
            HavenJson.decodeFromString<AudioReport>(body.limitedText()).also { report ->
                check(report.play_id == route.playId && report.outputs.map { it.id } == route.targets.map { it.id })
                report.outputs.filter { it.state == "playing" }.forEach { check(it.volume in 0..route.volume) }
            }
        }
    }

    override suspend fun poll(beat: ReceiverBeat): ReceiverAction {
        val json = HavenJson.encodeToString(beat).toRequestBody("application/json".toMediaType())
        return http.studioRequest(post("$base/receive", json), 3) {
            HavenJson.decodeFromString<ReceiverAction>(it.limitedText())
        }
    }

    override suspend fun fetch(id: String, session: String): ByteArray {
        val url = "$base/${UUID.fromString(id)}/fetch?session=${UUID.fromString(session)}"
        return http.studioRequest(post(url), 5) { body ->
            require(body.contentType()?.type == "audio" && body.contentLength() in 1..MAX_CLIP_BYTES)
            check(!body.source().request(MAX_CLIP_BYTES + 1))
            body.bytes()
        }
    }
}
