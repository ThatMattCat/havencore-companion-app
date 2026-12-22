package ai.havencore.companion.pairing

import ai.havencore.companion.net.limitedText
import ai.havencore.companion.net.studioRequest
import android.graphics.Bitmap
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.time.ZoneId

@Serializable
internal enum class AlertKind {
    @SerialName("reminder") Reminder,
    Camera,
    @SerialName("doorbell") Doorbell,
    @SerialName("security") Security,
}

@Serializable
internal data class RoomAlert(
    val id: String, val kind: AlertKind, val message: String, val camera: Boolean,
    val triggered_at: String, val expires_at: String,
    @Transient val delivery: String? = null,
) {
    val receipt get() = delivery ?: id
    val start: Instant get() = Instant.parse(triggered_at)
    val end: Instant get() = Instant.parse(expires_at)

    fun eligible(now: Instant, zone: ZoneId, options: DisplayPreferences): Boolean = runCatching {
        uuid(id)
        uuid(receipt)
        val enabled = if (kind == AlertKind.Camera) options.cameraAlerts && delivery != null
            else options.alerts && delivery == null
        enabled && message.isNotBlank() && message.length <= 200 &&
            message.none { it.isISOControl() } && !(camera && kind == AlertKind.Reminder) &&
            start <= now && now < end && end <= start.plusSeconds(45) &&
            options.allowAlerts(start.atZone(zone).hour) && options.allowAlerts(now.atZone(zone).hour)
    }.getOrDefault(false)
}

@Serializable
internal data class AlertFeed(val pairing_id: String, val assignment: String, val events: List<RoomAlert>)

@Serializable
private class PublicItem(
    val id: String, val delivery_id: String, val message: String, val observed_at: String, val expires_at: String,
    val preview: Boolean = false,
)

@Serializable
private class PublicFeed(
    val schema_version: Int, val pairing_id: String, val assignment: String, val items: List<PublicItem>,
)

internal class DisplayAlertApi(client: OkHttpClient, private val saved: Pairing, private val assignment: String) {
    private val http = client.newBuilder().cache(null).build()
    private val base = "${saved.origin}/api/companion/pairing/display/${uuid(assignment)}"

    init {
        require(!saved.reminders && httpsOrigin(saved.origin) == saved.origin)
    }

    private fun request(path: String) = Request.Builder().url(base + path)
        .header("Authorization", "Bearer ${saved.credential}").header("Cache-Control", "no-store")

    suspend fun poll(): List<RoomAlert> = http.studioRequest(request("/alerts").build(), 4) { body ->
        val feed = Json.decodeFromString<AlertFeed>(body.limitedText())
        check(feed.pairing_id == saved.id && feed.assignment == assignment)
        check(feed.events.size <= 8 && feed.events.distinctBy { it.id }.size == feed.events.size)
        feed.events
    }

    suspend fun cameraAlerts() = http.studioRequest(request("/camera-alerts").build(), 4) { body ->
        val feed = Json.decodeFromString<PublicFeed>(body.limitedText())
        check(feed.schema_version == 1 && feed.pairing_id == saved.id && feed.assignment == assignment)
        check(feed.items.distinctBy { it.id }.size == feed.items.size)
        check(feed.items.distinctBy { it.delivery_id }.size == feed.items.size)
        feed.items.map {
            check(it.message == "Camera activity")
            RoomAlert(uuid(it.id), AlertKind.Camera, it.message, it.preview, it.observed_at, it.expires_at, uuid(it.delivery_id))
        }
    }

    private fun path(event: RoomAlert) = if (event.kind == AlertKind.Camera)
        "/camera-alerts/${uuid(requireNotNull(event.delivery))}" else "/alerts/${uuid(event.id)}"

    suspend fun dismiss(event: RoomAlert) {
        val req = if (event.kind == AlertKind.Camera) request(path(event)).delete()
            else request(path(event) + "/dismiss").post(byteArrayOf().toRequestBody())
        http.studioRequest(req.build(), 4) { Unit }
    }

    suspend fun frame(event: RoomAlert): Bitmap {
        require(event.camera && event.kind != AlertKind.Reminder && Instant.now() < event.end)
        return http.studioRequest(request(path(event) + "/frame").build(), 4, ::decodeCameraJpeg)
    }
}
