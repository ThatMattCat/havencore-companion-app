package ai.havencore.companion.pairing

import ai.havencore.companion.net.limitedText
import ai.havencore.companion.net.studioRequest
import android.graphics.Bitmap
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.time.ZoneId

@Serializable
internal enum class AlertKind {
    @SerialName("reminder") Reminder,
    @SerialName("doorbell") Doorbell,
    @SerialName("security") Security,
}

@Serializable
internal data class RoomAlert(
    val id: String, val kind: AlertKind, val message: String, val camera: Boolean,
    val triggered_at: String, val expires_at: String,
) {
    val start: Instant get() = Instant.parse(triggered_at)
    val end: Instant get() = Instant.parse(expires_at)

    fun eligible(now: Instant, zone: ZoneId, options: DisplayPreferences): Boolean = runCatching {
        uuid(id)
        options.alerts && message.isNotBlank() && message.length <= 200 &&
            message.none { it.isISOControl() } && !(camera && kind == AlertKind.Reminder) &&
            start <= now && now < end && end <= start.plusSeconds(45) &&
            options.allowAlerts(start.atZone(zone).hour) && options.allowAlerts(now.atZone(zone).hour)
    }.getOrDefault(false)
}

@Serializable
internal data class AlertFeed(val pairing_id: String, val assignment: String, val events: List<RoomAlert>)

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

    suspend fun dismiss(event: RoomAlert) {
        val req = request("/alerts/${uuid(event.id)}/dismiss").post(byteArrayOf().toRequestBody())
        http.studioRequest(req.build(), 4) { Unit }
    }

    suspend fun frame(event: RoomAlert): Bitmap {
        require(event.camera && event.kind != AlertKind.Reminder && Instant.now() < event.end)
        return http.studioRequest(request("/alerts/${uuid(event.id)}/frame").build(), 4, ::decodeCameraJpeg)
    }
}
