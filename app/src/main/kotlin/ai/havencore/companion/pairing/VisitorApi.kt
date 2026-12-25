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
    val group_revision: String? = null, val revision: Long? = null,
    val appearances: Int? = null, private val thumb_jpeg: String? = null,
    val snapshot_available: Boolean? = null, val review_eligible: Boolean? = null,
) {
    @kotlinx.serialization.Transient val thumbnail = thumb_jpeg?.let { decodeFaceCrop(it, 128) }

    // Older responses can describe activity, but cannot authorize a review.
    val reviewable get() = review_eligible == true && snapshot_available == true &&
        outcome == "unknown" && person_id == null && person_name == null &&
        (review_state == "auto" || review_state == "pending")

    val namedMatch get() = review_eligible == false && person_id != null && !person_name.isNullOrBlank() &&
        review_state != "rejected" && (outcome == "identified" || outcome == "unknown" && review_state == "confirmed")

    val noFace get() = outcome == "no_face" || (outcome == null && person_id == null &&
        person_name == null && quality_score == 0f && confidence == null && review_state != "confirmed")
}

@Serializable
internal class Timeline(val events: List<Detection>, val cameras: List<String>, val can_review: Boolean)

internal data class DetectionFilters(val camera: String? = null, val state: String? = null, val limit: Int = 50)

@Serializable private class CameraList(val cameras: List<CameraView>)
@Serializable private class Directory(val people: List<Person>)

private val cameraEntity = Regex("camera\\.[a-z0-9_]+")
internal fun uuid(value: String) = value.also { require(UUID.fromString(it).toString() == it) }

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
            if (unknowns) url.addQueryParameter("unknowns", "true").addQueryParameter("grouped", "true")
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
        http.studioRequest(request("detections", filters, unknowns).build(), 25) { body ->
            require(!body.source().request(8L * 1024 * 1024))
            json.decodeFromString<Timeline>(body.string())
        }.also { page ->
            require(page.events.distinctBy { it.id }.size == page.events.size)
            page.events.forEach {
                uuid(it.id)
                it.person_id?.let(::uuid)
                Instant.parse(it.captured_at)
                if (it.group_revision != null) {
                    check(unknowns && it.reviewable && it.group_revision.matches(Regex("[0-9a-f]{64}")))
                    check(requireNotNull(it.revision) >= 0 && requireNotNull(it.appearances) > 0)
                }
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

    private fun reviewRequest(page: Timeline, event: Detection): Request.Builder {
        require(page.can_review && event in page.events && event.review_eligible != null)
        require(event.reviewable || event.namedMatch || event.review_state == "rejected")
        return request("detections/${uuid(event.id)}/review/v2")
    }

    suspend fun preview(page: Timeline, event: Detection): ReviewPreview =
        readPreview(reviewRequest(page, event), event)

    private suspend fun readPreview(builder: Request.Builder, event: Detection): ReviewPreview =
        http.studioRequest(builder.build(), 25) { body ->
            // Base64 crop plus metadata can exceed the ordinary 1 MiB JSON bound.
            require(!body.source().request(2L * 1024 * 1024))
            json.decodeFromString<ReviewDetails>(body.string()).preview(event)
        }

    private inline fun <reified T> Request.Builder.jsonPost(command: T) = post(object : RequestBody() {
        override fun contentType() = "application/json".toMediaType()
        override fun isOneShot() = true
        override fun writeTo(sink: BufferedSink) { sink.writeUtf8(json.encodeToString(command)) }
    })

    private fun galleryRequest(person: String) = request("people/${uuid(person)}/gallery/v1")

    suspend fun gallery(person: Person) = read<FaceGallery>(galleryRequest(person.id)).also { it.checkFor(person) }

    suspend fun capture(gallery: FaceGallery, sample: Sample): SelectedSample {
        require(sample.person == gallery.person_id && gallery.can_review && sample.camera in gallery.capture_cameras)
        val command = SampleCommand("capture", sample.id, sample.camera, hat = sample.hat)
        return http.studioRequest(galleryRequest(sample.person).jsonPost(command).build(), 25) { body ->
            require(!body.source().request(2L * 1024 * 1024))
            val result = json.decodeFromString<SampleReply>(body.string())
            result.verify(sample, command.action)
            check(result.conditions?.hat == sample.hat && result.ttl_seconds in 1..60)
            check(result.proof?.matches(Regex("[0-9a-f]{64}")) == true)
            SelectedSample(sample, result, decodeFaceCrop(requireNotNull(result.crop_jpeg)))
        }
    }

    suspend fun discard(sample: Sample) {
        val command = SampleCommand("discard", sample.id, sample.camera)
        read<SampleReply>(galleryRequest(sample.person).jsonPost(command)).verify(sample, command.action)
    }

    suspend fun saveReference(person: Person, selected: SelectedSample) {
        val sample = selected.sample
        require(sample.person == person.id)
        val save = SampleCommand("save_reference", sample.id, sample.camera, proof = requireNotNull(selected.preview.proof))
        val receipt = read<SampleReply>(galleryRequest(sample.person).jsonPost(save))
        receipt.verify(sample, save.action)
        check(person.images.none { it.id == receipt.reference_id })
    }

    suspend fun suggestion(person: Person, gallery: FaceGallery, row: Suggestion): ReviewPreview {
        require(gallery.person_id == person.id && gallery.can_review && row in gallery.suggestions)
        val event = row.detection(person)
        val selected = readPreview(request("detections/${uuid(event.id)}/review/v2"), event)
        check(selected.crop != null && ReviewAction.AddReference in selected.details.actions)
        return selected
    }

    suspend fun decideSuggestion(person: Person, row: Suggestion, selected: ReviewPreview, approve: Boolean) {
        val details = selected.details
        require(details.id == row.detection_id && details.revision == row.revision && details.person_id == person.id)
        val request = galleryRequest(person.id)
        if (approve) {
            val choice = VisitorReview(ReviewAction.AddReference)
            val command = choice.command(selected)
            val body = SuggestionCommand("approve", row.detection_id, command = command)
            val receipt = read<ReviewReceipt>(request.jsonPost(body))
            receipt.verify(details, choice, command)
            check(person.images.none { it.id == receipt.reference_id })
        } else {
            val body = SuggestionCommand("skip", row.detection_id, row.revision)
            val saved = read<Skipped>(request.jsonPost(body))
            check(saved.action == body.action && saved.person_id == person.id && saved.detection_id == row.detection_id)
        }
    }

    suspend fun related(page: Timeline, event: Detection): RelatedFaces {
        require(page.can_review && event in page.events && event.reviewable)
        val revision = requireNotNull(event.group_revision)
        require(revision.matches(Regex("[0-9a-f]{64}")))
        val path = "detections/${uuid(event.id)}/related/v1?group_revision=$revision"
        return http.studioRequest(request(path).build(), 25) { body ->
            require(!body.source().request(4L * 1024 * 1024))
            json.decodeFromString<RelatedReply>(body.string()).verified(event)
        }
    }

    suspend fun applyRelated(page: Timeline, group: RelatedFaces, selected: List<FaceAppearance>,
                             choice: VisitorReview): RelatedFaces {
        require(page.can_review && group.anchor in page.events && selected.isNotEmpty())
        require(selected.all { it in group.items } && selected.distinct().size == selected.size)
        require(choice.name == null && choice.action in listOf(ReviewAction.Label, ReviewAction.Dismiss, ReviewAction.Undo))
        val items = selected.map { BatchItem(it.preview.details.id, choice.command(it.preview)) }
        val path = "detections/${uuid(group.anchor.id)}/related/v1"
        val saved = read<List<ReviewReceipt>>(request(path).jsonPost(ReviewBatch(group.token, items)))
        check(saved.size == selected.size)
        val undo = selected.mapIndexed { index, item ->
            val result = saved[index]
            val before = item.preview.details
            result.verify(before, choice, items[index].command)
            val previous = PreviousReview(result.request_id, result.action, before.review_state, null, null)
            val details = ReviewDetails(result.id, result.revision, result.review_state, result.person_id,
                result.person_name, false, listOf(ReviewAction.Undo), null, null, previous)
            FaceAppearance(item.time, ReviewPreview(details, null))
        }
        return RelatedFaces(group.token, group.anchor, undo)
    }

    suspend fun cleanup(page: Timeline, scope: CleanupScope): CleanupCounts {
        require(page.can_review && (scope.camera == null || scope.camera in page.cameras))
        return read<CleanupCounts>(request("detections/cleanup/v1").jsonPost(scope)).also {
            check(it.scope == scope.scope && it.camera == scope.camera)
            check(it.events >= 0 && listOf(it.snapshots, it.ignored, it.no_face).all { n -> n in 0..it.events })
        }
    }

    suspend fun review(page: Timeline, event: Detection, preview: ReviewPreview, choice: VisitorReview): ReviewReceipt {
        require(preview.details.id == event.id)
        val command = choice.command(preview)
        val builder = reviewRequest(page, event).jsonPost(command)
        return read<ReviewReceipt>(builder).also { it.verify(preview.details, choice, command) }
    }
}

/** Samples a large picture down until its longer side is at most [edge] pixels. */
internal fun decodeCameraJpeg(body: okhttp3.ResponseBody, edge: Int = 2048): Bitmap {
    require(body.contentType()?.let { it.type == "image" && it.subtype == "jpeg" } == true)
    require(!body.source().request(8L * 1024 * 1024 + 1))
    val bytes = body.bytes()
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    require(options.outMimeType == "image/jpeg" && options.outWidth in 1..32768 && options.outHeight in 1..32768)
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > edge) {
        options.inSampleSize = options.inSampleSize * 2
    }
    return requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
}
