package ai.havencore.companion.pairing

import android.graphics.Bitmap
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID

private val noticeKinds = setOf("first", "escalation", "test")
private val noticeEvent = Regex("[0-9]{8}-[0-9]{6}-[a-z0-9_]{1,48}")
// The only picture address a notification may carry: the paired small picture of its own event.
private val noticeThumb = Regex(
    "/api/companion/pairing/camera-events/([0-9]{8}-[0-9]{6}-[a-z0-9_]{1,48})/thumb\\.jpg\\?kind=subject&size=1&v=([0-9a-f]{8,32})",
)
// The server's fixed refusal codes. Anything else stays out of the app.
private val noticeProblems = setOf("notify_access_required", "not_found", "camera_error", "camera_unavailable")
private val noticeJson = Json { ignoreUnknownKeys = true }

/** The levels a notification is sent at, lowest first. */
internal val noticeLevels = listOf("notable", "concern")

internal fun noticeId(value: String): String = UUID.fromString(value).toString().also { require(it == value.lowercase()) }

@Serializable
private class NoticeWire(
    val id: String, val kind: String = "first", val visit: String? = null, val event: String? = null,
    val camera: String? = null, val camera_name: String? = null, val started_at: String? = null,
    val level: String? = null, val current_level: String? = null, val previous_level: String? = null,
    val sentence: String? = null, val more: Int = 0, val thumb: String? = null,
    val created_at: String? = null, val expires_at: String? = null, val seen_at: String? = null,
)

/** One camera notification as the paired server describes it now. Held in memory only.
 * [visit] is the collapse key: a later notification of the same visit replaces the earlier.
 * [startedAt] keeps the home's own offset, so its wall-clock time can be shown as it was there.
 * [thumbVersion] is the version of the event's small picture, or null when there is none. */
internal data class CameraNotice(
    val id: String, val kind: String, val visit: String, val event: String?, val camera: String?,
    val cameraName: String?, val startedAt: OffsetDateTime?, val level: String?, val currentLevel: String?,
    val previousLevel: String?, val sentence: String?, val more: Int, val thumbVersion: String?,
    val createdAt: Instant, val expiresAt: Instant, val seen: Boolean,
) {
    val test get() = kind == "test"
    /** 0 for a test, then 1 for notable and 2 for a concern. */
    val rank get() = noticeLevels.indexOf(level) + 1
}

private fun words(text: String?, limit: Int) = text?.filterNot { it.isISOControl() }?.trim()?.take(limit)?.ifBlank { null }

private fun time(text: String?) = runCatching { OffsetDateTime.parse(text) }.getOrNull()

/** Null for anything that is not a notification this app can show. Nothing is thrown. */
private fun NoticeWire.checked(): CameraNotice? = runCatching {
    val id = noticeId(id)
    require(kind in noticeKinds)
    val created = requireNotNull(time(created_at)).toInstant()
    val expires = requireNotNull(time(expires_at)).toInstant()
    val more = more.coerceIn(0, 999)
    if (kind == "test") {
        return@runCatching CameraNotice(id, kind, id, null, null, null, null, null, null, null,
            words(sentence, 400), 0, null, created, expires, seen_at != null)
    }
    val event = requireNotNull(event).also { require(noticeEvent.matches(it)) }
    // An event id ends with its camera.
    val camera = requireNotNull(camera).also { require(event.drop(16) == it) }
    require(level in noticeLevels)
    val picture = thumb?.let(noticeThumb::matchEntire)?.takeIf { it.groupValues[1] == event }?.groupValues?.get(2)
    val visit = visit?.takeIf { it.length in 1..128 && it.none(Char::isISOControl) } ?: event
    CameraNotice(id, kind, visit, event, camera, words(camera_name, 80), time(started_at), level,
        current_level?.takeIf { it in setOf("concern", "notable", "none", "unknown") },
        previous_level?.takeIf { it in noticeLevels }, words(sentence, 400), more, picture, created, expires,
        seen_at != null)
}.getOrNull()

private fun notices(list: JsonElement?): List<CameraNotice> {
    require(list is JsonArray)
    // One unreadable row never hides the others. A repeated id is shown once.
    return list.mapNotNull { row ->
        runCatching { noticeJson.decodeFromJsonElement<NoticeWire>(row) }.getOrNull()?.checked()
    }.distinctBy { it.id }
}

/** What the server answered to a registration: what this phone has not seen yet, and whether
 * the hint destination was accepted. */
internal class NoticePickup(val notices: List<CameraNotice>, val push: Boolean)

@Serializable
private class NoticeProblem(val detail: JsonElement? = null)

/** A phone's own camera notifications. Every path is fixed below
 * `/api/companion/pairing/camera-notifications` on the paired origin. The only write that
 * changes anything is [seen]. A refusal is an [EventError] with one of the fixed codes. */
internal class NoticeApi(client: OkHttpClient, private val saved: Pairing) {
    private val http = client.newBuilder().cache(null).build()
    private val pictures = EventApi(client, saved)

    private fun request(path: String = ""): Request.Builder {
        require(httpsOrigin(saved.origin) == saved.origin)
        return Request.Builder().url("${saved.origin}/api/companion/pairing/camera-notifications$path")
            .header("Authorization", "Bearer ${saved.credential}").header("Cache-Control", "no-store")
    }

    private fun Response.problem(): EventError {
        val detail = runCatching {
            val body = requireNotNull(body)
            require(body.contentType()?.subtype == "json" && !body.source().request(4097))
            (noticeJson.decodeFromString<NoticeProblem>(body.string()).detail as? JsonPrimitive)
                ?.takeIf { it.isString }?.content
        }.getOrNull()
        return EventError(code, detail?.takeIf { it in noticeProblems })
    }

    private fun <T> read(builder: Request.Builder, read: (JsonObject) -> T): T =
        http.newCall(builder.build()).execute().use {
            if (it.code != 200) throw it.problem()
            val body = requireNotNull(it.body)
            // A server without these routes answers with its dashboard page.
            if (body.contentType()?.subtype != "json") throw EventError(501)
            try {
                require(!body.source().request(2L * 1024 * 1024 + 1))
                read(noticeJson.decodeFromString<JsonObject>(body.string()))
            } catch (e: java.io.IOException) {
                throw e
            } catch (_: Exception) {
                // An answer that cannot be read is the server's fault, not a reason to stop.
                throw EventError(502)
            }
        }

    private fun json(body: String) = body.toRequestBody("application/json".toMediaType())

    /** Says where this phone's hints go, or with null that none should be sent, and reads what
     * it has not seen yet. */
    fun register(endpoint: String?): NoticePickup {
        val body = JsonObject(mapOf("endpoint" to (endpoint?.let(::JsonPrimitive) ?: JsonNull)))
        return read(request().post(json(noticeJson.encodeToString(body)))) {
            NoticePickup(notices(it["notifications"]), (it["push"] as? JsonPrimitive)?.booleanOrNull == true)
        }
    }

    /** Tells the server to send this phone no more hints, quickly and without reading the answer.
     * Used when the pairing is about to be forgotten here. */
    fun withdraw() {
        val quick = http.newBuilder().callTimeout(4, java.util.concurrent.TimeUnit.SECONDS).build()
        quick.newCall(request().post(json("""{"endpoint":null}""")).build()).execute().close()
    }

    /** The last seven days, newest first. */
    fun list(limit: Int = 50): List<CameraNotice> {
        require(limit in 1..100)
        return read(request("?limit=$limit")) { notices(it["notifications"]) }
    }

    /** The notification a hint named. */
    fun one(id: String): CameraNotice = read(request("/${noticeId(id)}")) { row ->
        val found = runCatching { noticeJson.decodeFromJsonElement<NoticeWire>(row) }.getOrNull()?.checked()
        requireNotNull(found?.takeIf { it.id == id })
    }

    /** Marks these as seen on this phone. Unknown ids count for nothing and are not an error. */
    fun seen(ids: List<String>) {
        require(ids.size in 1..100)
        val body = JsonObject(mapOf("ids" to JsonArray(ids.map { JsonPrimitive(noticeId(it)) })))
        read(request("/seen").post(json(noticeJson.encodeToString(body)))) { }
    }

    /** The small picture of the notification's event, over the paired event route. Null when
     * there is none or it could not be read. A notification is shown without it. */
    suspend fun picture(notice: CameraNotice): Bitmap? {
        val event = notice.event ?: return null
        val version = notice.thumbVersion ?: return null
        return try {
            pictures.thumbnail(event, EventThumbs(version))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}
