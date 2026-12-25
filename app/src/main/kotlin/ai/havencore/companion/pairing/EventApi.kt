package ai.havencore.companion.pairing

import android.graphics.Bitmap
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.BufferedSource
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resumeWithException

// The camera worker's own ids. An event id ends with its camera.
private val eventId = Regex("[0-9]{8}-[0-9]{6}-[a-z0-9_]{1,48}")
private val eventCamera = Regex("[a-z0-9_]{1,48}")
private val faceFile = Regex("[a-z0-9]{1,16}")
private val eventLevels = setOf("concern", "notable", "none", "unknown")
// The server's fixed refusal codes. Anything else stays out of the app.
private val eventProblems = setOf(
    "event_access_required", "not_found", "storage_unavailable", "camera_unavailable", "camera_error",
    "range_not_satisfiable",
)
private val eventJson = Json { ignoreUnknownKeys = true }
private val partRange = Regex("bytes ([0-9]{1,15})-[0-9]{1,15}/[0-9]{1,15}")
private val pastEnd = Regex("bytes \\*/([0-9]{1,15})")

internal fun eventId(value: String) = value.also { require(eventId.matches(it)) }

@Serializable
internal data class EventVerdict(
    val level: String? = null, val reason: String? = null, val by: String? = null,
    val at: String? = null, val pictures: Boolean = false, val seen: String? = null,
)

@Serializable
internal data class EventRow(
    val id: String, val camera: String, val started_at: String? = null, val duration_ms: Long = 0,
    val state: String = "unknown", val labels: Map<String, Int> = emptyMap(),
    val names: List<String> = emptyList(), val tags: List<String> = emptyList(),
    val verdict: EventVerdict? = null, val has_video: Boolean = false,
    val available: Boolean = true, val quiet: Boolean = false,
)

@Serializable
internal data class EventCamera(val id: String, val name: String)

@Serializable
internal data class EventPage(
    val events: List<EventRow>, val cameras: List<EventCamera> = emptyList(),
    val next: String? = null, val truncated: Boolean = false,
)

@Serializable
internal data class EventLink(val event: String, val gap_ms: Long = 0)

@Serializable
internal data class EventCarried(val name: String, val event: String)

@Serializable
internal data class EventSpecies(val name: String? = null, val sure: String? = null)

@Serializable
internal data class EventFrame(val width: Int, val height: Int, val bytes: Long? = null)

@Serializable
internal data class EventSubject(
    val id: String, val label: String = "object", val type: String? = null,
    val species: EventSpecies? = null, val name: String? = null, val carried: EventCarried? = null,
    val continues_from: EventLink? = null, val continues_in: EventLink? = null,
    val confidence: Double? = null, val face_result: String? = null, val face_frames: Int? = null,
    val faces: List<String> = emptyList(), val static: Boolean = false, val ignored: Boolean = false,
    val start_ms: Long = 0, val end_ms: Long = 0, val seen_ms: Long = 0, val pieces: Int = 1,
    val summary: String? = null, val tags: List<String> = emptyList(), val joins: List<String> = emptyList(),
)

@Serializable
internal data class EventReport(
    val id: String, val camera: String, val camera_name: String? = null, val started_at: String? = null,
    val duration_ms: Long = 0, val state: String = "unknown", val labels: Map<String, Int> = emptyMap(),
    val names: List<String> = emptyList(), val verdict: EventVerdict? = null,
    val has_video: Boolean = false, val stored: String = "local", val video: EventFrame? = null,
    val subjects: List<EventSubject> = emptyList(),
)

/** One stretch of a subject's path. [gap] says what came before it: null for the first piece,
 * "joined" for another joined track, "lapse" when the detector lost the same track. */
@Serializable
internal data class EventPathPiece(val gap: String? = null, val points: List<List<Float>> = emptyList())

/** Where one subject of the report was in the picture. Each point is the clip time in
 * milliseconds, then left, top, right and bottom as shares of the picture. */
@Serializable
internal data class EventPath(
    val id: String, val order: Int = 0, val static: Boolean = false, val start_ms: Long = 0, val end_ms: Long = 0,
    val box: List<Float>? = null, val pieces: List<EventPathPiece> = emptyList(),
)

@Serializable
internal data class EventArea(val name: String = "", val kind: String = "other", val points: List<List<Float>> = emptyList())

@Serializable
internal data class EventLine(val name: String = "", val inside: String = "right", val points: List<List<Float>> = emptyList())

/** [state] is "current" only while the shapes are the ones the event was tagged with. */
@Serializable
internal data class EventZones(
    val state: String = "none", val areas: List<EventArea> = emptyList(), val lines: List<EventLine> = emptyList(),
)

/** What to draw over an event's clip. [state] is "ready", "none" or "too_large". */
@Serializable
internal data class EventOverlay(
    val id: String, val camera: String, val state: String = "none",
    val subjects: List<EventPath> = emptyList(), val zones: EventZones = EventZones(),
)

/** [quiet] also lists events in which nothing moved. The dashboard hides them as well. */
internal data class EventFilter(val camera: String? = null, val level: String? = null, val quiet: Boolean = false)

/** A refused or failed read. [detail] is one of the server's fixed codes, never its free text.
 * 415 marks a clip this phone cannot decode and 501 a server without these routes. */
internal class EventError(val status: Int, val detail: String? = null) : IOException("HTTP $status")

@Serializable
private class EventProblem(val detail: String? = null)

private fun Response.eventError(): EventError {
    val detail = runCatching {
        val body = requireNotNull(body)
        require(body.contentType()?.subtype == "json" && !body.source().request(4097))
        eventJson.decodeFromString<EventProblem>(body.string()).detail
    }.getOrNull()
    return EventError(code, detail?.takeIf { it in eventProblems })
}

private fun ResponseBody.isType(type: String, subtype: String) =
    contentType()?.let { it.type == type && it.subtype == subtype } == true

/** Read-only recorded events for one paired phone. Every path is fixed below
 * `/api/companion/pairing/camera-events` on the paired origin. */
internal class EventApi(client: OkHttpClient, private val saved: Pairing) {
    private val http = client.newBuilder().cache(null).readTimeout(32, TimeUnit.SECONDS).build()
    // A clip plays for minutes, so only a stalled read ends its transfer.
    private val stream = http.newBuilder().callTimeout(0, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

    private fun request(path: String = ""): Request.Builder {
        require(httpsOrigin(saved.origin) == saved.origin)
        return Request.Builder().url("${saved.origin}/api/companion/pairing/camera-events$path")
            .header("Authorization", "Bearer ${saved.credential}").header("Cache-Control", "no-store")
    }

    private suspend fun <T> read(req: Request, type: String, subtype: String, read: (ResponseBody) -> T): T =
        suspendCancellableCoroutine { result ->
            val call = http.newCall(req)
            call.timeout().timeout(25, TimeUnit.SECONDS)
            result.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = result.resumeWithException(e)
                override fun onResponse(call: Call, response: Response) {
                    result.resumeWith(runCatching {
                        response.use {
                            if (it.code != 200) throw it.eventError()
                            val body = requireNotNull(it.body)
                            // A server without these routes answers with its dashboard page.
                            if (!body.isType(type, subtype)) throw EventError(501)
                            read(body)
                        }
                    })
                }
            })
        }

    private suspend inline fun <reified T> json(req: Request, limit: Long = 4L * 1024 * 1024): T =
        read(req, "application", "json") { body ->
            require(!body.source().request(limit))
            eventJson.decodeFromString<T>(body.string())
        }

    /** Newest first. Pass the last page's `next` as [before] for older events. */
    suspend fun list(filter: EventFilter, before: String? = null, limit: Int = 30): EventPage {
        val url = request().build().url.newBuilder()
        filter.camera?.let { url.addQueryParameter("camera", it.also { id -> require(eventCamera.matches(id)) }) }
        filter.level?.let { url.addQueryParameter("level", it.also { level -> require(level in eventLevels) }) }
        url.addQueryParameter("quiet", filter.quiet.toString())
        before?.let { url.addQueryParameter("before", eventId(it)) }
        url.addQueryParameter("limit", limit.toString())
        return json<EventPage>(request().url(url.build()).build()).also { page ->
            require(page.cameras.all { eventCamera.matches(it.id) })
            val granted = page.cameras.map { it.id }.toSet()
            require(page.events.all { eventId.matches(it.id) && it.camera == it.id.drop(16) && it.camera in granted })
            require(page.events.distinctBy { it.id }.size == page.events.size)
            page.next?.let(::eventId)
        }
    }

    suspend fun report(event: String): EventReport = json<EventReport>(request("/${eventId(event)}").build()).also {
        check(it.id == event && it.camera == event.drop(16))
        require(it.subjects.all { subject ->
            subject.faces.all(faceFile::matches) && listOfNotNull(
                subject.carried?.event, subject.continues_from?.event, subject.continues_in?.event,
            ).all { link -> eventId.matches(link) && link.drop(16) == it.camera }
        })
    }

    /** Boxes, paths and zone shapes for the clip. A server from before this route answers 404 or its
     * dashboard page. The reply is small, so anything large is refused unread. */
    suspend fun overlay(event: String): EventOverlay =
        json<EventOverlay>(request("/${eventId(event)}/overlay").build(), 512L * 1024).also {
            check(it.id == event && it.camera == event.drop(16))
        }

    suspend fun thumbnail(event: String): Bitmap = picture("/${eventId(event)}/thumb.jpg")

    suspend fun face(event: String, name: String): Bitmap {
        require(faceFile.matches(name))
        return picture("/${eventId(event)}/faces/$name.jpg")
    }

    // Thumbnails are wide panoramas. Half size is enough for a list row.
    private suspend fun picture(path: String) =
        read(request(path).build(), "image", "jpeg") { decodeCameraJpeg(it, 1024) }

    /** The playback video of one event. Nothing is requested until a player opens it. */
    fun clip(event: String) = EventClip(stream, request("/${eventId(event)}/video.mp4").build())
}

/** One event's clip for a player. Each [open] is one credentialed, ranged read of the fixed
 * path. Nothing is cached or written to disk. [close] ends every transfer in flight. */
internal class EventClip(private val client: OkHttpClient, private val start: Request) : AutoCloseable {
    private val closed = AtomicBoolean()
    private val loading = ConcurrentHashMap.newKeySet<Call>()

    inner class Part internal constructor(
        private val call: Call, private val response: Response?, private val source: BufferedSource?, val length: Long,
    ) : AutoCloseable {
        fun read(target: ByteArray, offset: Int, count: Int): Int = checkNotNull(source).read(target, offset, count)

        override fun close() {
            loading.remove(call)
            response?.close()
        }
    }

    /** Opens at byte [position]. [length] below one reads to the end of the clip. */
    fun open(position: Long, length: Long = -1): Part {
        require(position >= 0)
        val builder = start.newBuilder()
        if (position > 0 || length > 0) {
            builder.header("Range", "bytes=$position-" + if (length > 0) "${position + length - 1}" else "")
        }
        val call = client.newCall(builder.build())
        loading.add(call)
        var response: Response? = null
        try {
            if (closed.get()) throw EventError(410)
            response = call.execute()
            val body = requireNotNull(response.body)
            val total = pastEnd.matchEntire(response.header("Content-Range").orEmpty())
            if (response.code == 416 && total?.groupValues?.get(1)?.toLong() == position) {
                // A player may ask for the byte just past the end. That is an empty read.
                response.close()
                return Part(call, null, null, 0)
            }
            if (response.code != 200 && response.code != 206) throw response.eventError()
            if (!body.isType("video", "mp4")) throw EventError(501)
            var available = body.contentLength()
            if (available < 0) throw EventError(502)
            val source = body.source()
            if (response.code == 206) {
                val part = partRange.matchEntire(response.header("Content-Range").orEmpty())
                if (part?.groupValues?.get(1)?.toLong() != position) throw EventError(502)
            } else if (position > 0) {
                // The whole clip came back although a range was asked for. Read up to the position.
                if (position > available) throw EventError(416)
                source.skip(position)
                available -= position
            }
            return Part(call, response, source, if (length > 0) minOf(available, length) else available)
        } catch (e: Exception) {
            loading.remove(call)
            response?.close()
            throw e
        }
    }

    override fun close() {
        closed.set(true)
        loading.forEach(Call::cancel)
        loading.clear()
    }
}
