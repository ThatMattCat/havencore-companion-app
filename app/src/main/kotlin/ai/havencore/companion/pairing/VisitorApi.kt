package ai.havencore.companion.pairing

import ai.havencore.companion.net.limitedText
import ai.havencore.companion.net.studioRequest
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

@Serializable
internal class CameraView(
    val entity: String, val name: String, val available: Boolean,
    val sensor: String? = null, val zone: String? = null,
)

@Serializable
internal class Person(
    val id: String, val name: String, val access_level: String, val image_count: Int,
    val created_at: String, val last_seen: String? = null, val notes: String? = null,
    val images: List<ReferencePhoto> = emptyList(),
)

@Serializable
internal class ReferencePhoto(
    val id: String, val is_primary: Boolean, val created_at: String,
    val source: String, val quality_score: Float? = null,
)

@Serializable
internal class Detection(
    val id: String, val camera: String, val captured_at: String, val review_state: String,
    val person_id: String? = null, val person_name: String? = null, val confidence: Float? = null,
    val quality_score: Float? = null, val age: Int? = null, val sex: String? = null,
    val outcome: String? = null, val quality_reason: String? = null,
    val snapshot_available: Boolean? = null, val review_eligible: Boolean? = null,
) {
    // Older responses can describe activity, but cannot authorize a review.
    val reviewable get() = review_eligible == true && snapshot_available == true &&
        outcome == "unknown" && person_id == null && person_name == null &&
        (review_state == "auto" || review_state == "pending")

    val noFace get() = outcome == "no_face" || (outcome == null && person_id == null &&
        person_name == null && quality_score == 0f && confidence == null && review_state != "confirmed")
}

@Serializable
internal class Timeline(val events: List<Detection>, val cameras: List<String>, val can_review: Boolean)

internal data class DetectionFilters(val camera: String? = null, val state: String? = null, val limit: Int = 50)

@Serializable
internal class VisitorReview(val action: String, val person_id: String? = null, val name: String? = null)

@Serializable
internal class ReviewReceipt(
    val id: String, val review_state: String, val person_id: String? = null,
    val person_name: String? = null, val embedding_contributed: Boolean,
)

@Serializable private class CameraList(val cameras: List<CameraView>)
@Serializable private class Directory(val people: List<Person>)

private val cameraEntity = Regex("camera\\.[a-z0-9_]+")
private fun uuid(value: String) = value.also { require(UUID.fromString(it).toString() == it) }

internal class VisitorApi(client: OkHttpClient, private val saved: Pairing) {
    private val http = client.newBuilder().cache(null).readTimeout(32, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }

    private fun request(path: String, filters: DetectionFilters? = null, unknowns: Boolean = false): Request.Builder {
        require(httpsOrigin(saved.origin) == saved.origin)
        val url = "${saved.origin}/api/companion/pairing/$path".toHttpUrl().newBuilder()
        if (filters != null) {
            filters.camera?.let { url.addQueryParameter("camera", it) }
            filters.state?.let { url.addQueryParameter("state", it) }
            url.addQueryParameter("limit", filters.limit.toString())
            if (unknowns) url.addQueryParameter("unknowns", "true")
        }
        return Request.Builder().url(url.build()).header("Authorization", "Bearer ${saved.credential}")
            .header("Cache-Control", "no-store")
    }

    private suspend inline fun <reified T> read(builder: Request.Builder): T =
        http.studioRequest(builder.build(), 25) { json.decodeFromString<T>(it.limitedText()) }

    suspend fun cameras() = read<CameraList>(request("cameras")).cameras.also { list ->
        require(list.distinctBy { it.entity }.size == list.size)
        list.forEach { require(it.entity.matches(cameraEntity)) }
    }

    suspend fun people() = read<Directory>(request("people")).people.also { list ->
        require(list.distinctBy { it.id }.size == list.size)
        list.forEach {
            uuid(it.id)
            require(it.name.isNotBlank())
        }
    }

    suspend fun profile(id: String) = read<Person>(request("people/${uuid(id)}")).also { person ->
        check(person.id == id && person.name.isNotBlank())
        person.images.forEach { uuid(it.id) }
    }

    suspend fun timeline(filters: DetectionFilters, unknowns: Boolean) =
        read<Timeline>(request("detections", filters, unknowns)).also { page ->
            require(page.events.distinctBy { it.id }.size == page.events.size)
            page.events.forEach {
                uuid(it.id)
                it.person_id?.let(::uuid)
                Instant.parse(it.captured_at)
                check(filters.camera == null || filters.camera == it.camera)
                check(filters.state == null || filters.state == it.review_state)
            }
        }

    suspend fun current(camera: CameraView): Bitmap {
        require(camera.available && camera.entity.matches(cameraEntity))
        return jpeg("cameras/${camera.entity}/snapshot")
    }

    suspend fun savedFrame(event: Detection): Bitmap {
        require(event.snapshot_available != false)
        return jpeg("detections/${uuid(event.id)}/snapshot")
    }

    suspend fun photo(person: Person, image: ReferencePhoto) =
        jpeg("people/${uuid(person.id)}/images/${uuid(image.id)}")

    // Decode on OkHttp's worker. Bound compressed and decoded sizes independently
    // for wide panoramic cameras. Never write private media to a file or disk cache.
    private suspend fun jpeg(path: String): Bitmap =
        http.studioRequest(request(path).build(), 35) { body ->
            decodeCameraJpeg(body)
        }

    suspend fun review(page: Timeline, event: Detection, choice: VisitorReview): ReviewReceipt {
        require(page.can_review && event.reviewable && event in page.events)
        val reject = choice.action == "reject"
        require(if (reject) choice.person_id == null && choice.name == null
            else choice.action == "confirm" && (choice.person_id != null) != (choice.name != null))
        choice.person_id?.let(::uuid)
        choice.name?.let { require(it.isNotBlank() && it == it.trim() && it.length <= 200) }
        val builder = request("detections/${uuid(event.id)}/review").post(object : RequestBody() {
            override fun contentType() = "application/json".toMediaType()
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) { sink.writeUtf8(json.encodeToString(choice)) }
        })
        return read<ReviewReceipt>(builder).also {
            check(it.id == event.id)
            if (reject) check(it.review_state == "rejected" && it.person_id == null)
            else {
                check(it.review_state == "confirmed" && !it.person_name.isNullOrBlank())
                uuid(requireNotNull(it.person_id))
                check(choice.person_id == null || it.person_id == choice.person_id)
                check(choice.name == null || it.person_name == choice.name)
            }
        }
    }
}

internal fun decodeCameraJpeg(body: okhttp3.ResponseBody): Bitmap {
    require(body.contentType()?.let { it.type == "image" && it.subtype == "jpeg" } == true)
    require(!body.source().request(8L * 1024 * 1024 + 1))
    val bytes = body.bytes()
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    require(options.outMimeType == "image/jpeg" && options.outWidth in 1..32768 && options.outHeight in 1..32768)
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 2048) {
        options.inSampleSize = options.inSampleSize * 2
    }
    return requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
}
