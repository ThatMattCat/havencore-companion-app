package ai.havencore.companion.pairing

import ai.havencore.companion.net.StudioHttpError
import ai.havencore.companion.net.studioRequest
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant

internal val serviceId = Regex("[a-z][a-z0-9_]{0,47}")
private val sounds = setOf("knock", "bark", "impact", "alarm", "horn", "glass_break", "loud_change")

@Serializable
internal data class VisitAccess(
    val schema_version: Int, val visit_cameras: List<String>, val clip_cameras: List<String>,
    val sound_cameras: List<String>, val people: Boolean, val review: Boolean = false,
) {
    fun checkCamera(camera: String) {
        require(camera in visit_cameras && serviceId.matches(camera))
    }

    fun checkLabels(camera: String, labels: List<String>) {
        require(camera in sound_cameras || labels.none { it in sounds })
    }
}

@Serializable
internal data class VisitRow(
    val camera: String, val visit_id: String, val started_at: String, val last_at: String,
    val labels: List<String>, val report_stage: String? = null,
)

@Serializable
internal data class VisitPage(val schema_version: Int, val items: List<VisitRow>, val next: String?)

@Serializable
internal data class VisitDetail(
    val schema_version: Int, val camera: String, val visit_id: String, val started_at: String,
    val last_at: String, val labels: List<String>, val observations: List<VisitObservation>,
    val evidence: List<VisitEvidence>, val links: List<VisitLink>,
    val path_version: String? = null, val report_stage: String? = null,
    val recording: VisitRecording? = null,
) {
    fun summary() = VisitRow(camera, visit_id, started_at, last_at, labels, report_stage)
}

@Serializable
internal data class VisitObservation(
    val id: String, val member_id: String, val observed_at: String, val kind: String,
    val label: String, val validity: String, val ha_state: String? = null, val score: Float? = null,
    val spatial: List<VisitFact> = emptyList(), val face: VisitFace? = null,
)

@Serializable
internal data class VisitFact(
    val kind: String, val zone: String? = null, val line: String? = null,
    val duration_ms: Long? = null, val direction: String? = null,
)

@Serializable
internal data class VisitFace(
    val outcome: String, val person_id: String? = null, val reason: String? = null,
    val quality: Float? = null, val similarity: Float? = null,
)

@Serializable
internal data class VisitEndpoint(
    val camera: String, val visit_id: String, val observation_id: String, val line: String, val direction: String,
)

@Serializable
internal data class VisitLink(
    val route_id: String, val departure: VisitEndpoint, val arrival: VisitEndpoint,
    val travel_ms: Long, val uncertainty_ms: Long,
) {
    fun peer(visit: VisitDetail) = if (departure.visit_id == visit.visit_id) arrival else departure
}

@Serializable
internal data class VisitReview(val revision: Long, val proof: String)

@Serializable
internal data class VisitEvidence(
    val evidence_id: String, val kind: String, val member_id: String, val expires_at: String,
    val observation_id: String? = null, val start_at: String? = null, val end_at: String? = null,
    val review: VisitReview? = null,
) {
    val clip get() = kind == "clip"
    val expired get() = !Instant.parse(expires_at).isAfter(Instant.now())
}

internal sealed interface VisitMedia {
    class Still(val bitmap: Bitmap) : VisitMedia
    class Clip(val bytes: ByteArray) : VisitMedia
}

/** Full reads only. The player can seek within one bounded, authorized response.
 * Neither a network URI nor an authentication header enters the decoder. */
internal class VisitApi(client: OkHttpClient, private val saved: Pairing) {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = client.newBuilder().cache(null).followRedirects(false).followSslRedirects(false)
        .addInterceptor { chain ->
            val response = chain.proceed(chain.request())
            if (response.isSuccessful && (response.code != 200 || response.header("Content-Range") != null)) {
                response.close()
                throw StudioHttpError(response.code)
            }
            response
        }.build()

    private fun request(
        path: String, camera: String? = null, after: String? = null, until: String? = null, version: String? = null,
        annotations: Boolean = false,
    ): Request {
        require(httpsOrigin(saved.origin) == saved.origin)
        val url = "${saved.origin}/api/companion/pairing/visits$path".toHttpUrl().newBuilder()
        camera?.let { url.addQueryParameter("camera", it) }
        if (path.isEmpty()) url.addQueryParameter("limit", "50")
        until?.let { url.addQueryParameter("until", it) }
        version?.let { url.addQueryParameter("version", it) }
        if (annotations) url.addQueryParameter("annotations", "true")
        after?.let { url.addQueryParameter("after", uuid(it)) }
        return Request.Builder().url(url.build())
            .header("Authorization", "Bearer ${saved.credential}").header("Cache-Control", "no-store").build()
    }

    private suspend inline fun <reified T> read(request: Request) = http.studioRequest(request, 25) {
        require(!it.source().request(4L * 1024 * 1024 + 1))
        json.decodeFromString<T>(it.string())
    }

    suspend fun access() = read<VisitAccess>(request("/access")).also { access ->
        require(!access.review || access.people)
        require(access.schema_version == 1 && access.visit_cameras.size <= 64)
        listOf(access.visit_cameras, access.clip_cameras, access.sound_cameras).forEach { ids ->
            require(ids.distinct().size == ids.size)
            ids.forEach(access::checkCamera)
        }
    }

    suspend fun page(access: VisitAccess, camera: String, after: String?): VisitPage {
        access.checkCamera(camera)
        return read<VisitPage>(request("", camera, after)).also { page ->
            require(page.schema_version == 1 && page.items.size <= 50)
            require(page.items.distinctBy { it.visit_id }.size == page.items.size)
            page.next?.let { require(uuid(it) != after) }
            page.items.forEach {
                uuid(it.visit_id)
                require(it.camera == camera && Instant.parse(it.started_at) <= Instant.parse(it.last_at))
                access.checkLabels(camera, it.labels)
            }
        }
    }

    suspend fun health(access: VisitAccess, camera: String): CameraHealth {
        access.checkCamera(camera)
        return read<CameraHealth>(request("/health", camera)).checked(access, camera, Instant.now())
    }

    suspend fun recap(access: VisitAccess, camera: String, until: String?): VisitRecap {
        access.checkCamera(camera)
        return read<VisitRecap>(request("/recap", camera, until = until)).also {
            it.validate(access, camera, until)
        }
    }

    suspend fun preview(access: VisitAccess, camera: String, frame: WildlifeFrame): WildlifeImage {
        access.checkCamera(camera)
        require(camera in access.clip_cameras)
        val path = "/${uuid(frame.visit_id)}/wildlife/${uuid(frame.observation_id)}"
        val response = read<WildlifeResponse>(request(path, camera))
        return withContext(Dispatchers.Default) {
            response.decode(camera, frame)
        }
    }

    suspend fun detail(access: VisitAccess, camera: String, id: String): VisitDetail {
        access.checkCamera(camera)
        return read<VisitDetail>(request("/${uuid(id)}", camera)).also { visit ->
            require(visit.schema_version == 1 && visit.visit_id == id && visit.camera == camera)
            require(Instant.parse(visit.started_at) <= Instant.parse(visit.last_at))
            access.checkLabels(camera, visit.labels)
            visit.recording?.let {
                require(camera in access.clip_cameras && it.duration_ms > 0)
                uuid(it.recording_id)
                Instant.parse(it.review_at)
                Instant.parse(it.expires_at)
                require(visit.path_version?.matches(Regex("[a-f0-9]{64}")) == true)
            }
            val rows = visit.observations.associateBy { it.id }
            require(rows.size == visit.observations.size)
            for (row in rows.values) {
                uuid(row.id)
                uuid(row.member_id)
                Instant.parse(row.observed_at)
                require((row.kind == "sound") == (row.label in sounds))
                require(row.kind != "sound" || camera in access.sound_cameras)
                require(row.face == null || access.people && row.kind == "object" && row.label == "person")
                row.face?.person_id?.let(::uuid)
            }
            for (link in visit.links) {
                val peer = link.peer(visit)
                val local = if (peer == link.arrival) link.departure else link.arrival
                require(local.visit_id == id && local.camera == camera && local.observation_id in rows)
                access.checkCamera(peer.camera)
                require(peer.camera != camera && uuid(peer.visit_id) != id)
            }
            require(visit.evidence.distinctBy { it.evidence_id }.size == visit.evidence.size)
            for (media in visit.evidence) {
                uuid(media.evidence_id)
                uuid(media.member_id)
                Instant.parse(media.expires_at)
                media.review?.let {
                    require(access.review && media.kind == "face" && it.revision in 0 until Long.MAX_VALUE)
                    require(it.proof.matches(Regex("[a-f0-9]{64}")))
                    val face = requireNotNull(rows[media.observation_id]?.face)
                    require((face.outcome == "identified") == (face.person_id != null))
                }
                when (media.kind) {
                    "clip" -> {
                        require(camera in access.clip_cameras)
                        val start = Instant.parse(media.start_at)
                        val end = Instant.parse(media.end_at)
                        require(media.observation_id == null && start < end)
                        require(rows.values.any {
                            it.kind == "object" && it.member_id == media.member_id &&
                                Instant.parse(it.observed_at).let { at -> at >= start && at < end }
                        })
                    }
                    "face", "thumbnail" -> {
                        val owner = rows[media.observation_id]
                        require(access.people && owner != null && owner.member_id == media.member_id)
                        require(owner.face?.outcome in setOf("identified", "unmatched"))
                    }
                    else -> error("Unknown media")
                }
            }
        }.let { if (it.recording?.expired == true) it.copy(recording = null) else it }
    }

    suspend fun paths(access: VisitAccess, visit: VisitDetail, after: String?): VisitPaths {
        access.checkCamera(visit.camera)
        val version = requireNotNull(visit.path_version)
        require(version.matches(Regex("[a-f0-9]{64}")))
        val path = "/${uuid(visit.visit_id)}/paths"
        return read<VisitPaths>(request(path, visit.camera, after, version = version)).also {
            it.check(visit, after)
        }
    }

    private fun recordingRequest(
        access: VisitAccess, visit: VisitDetail, annotations: Boolean = false, part: Int? = null,
    ): Request {
        access.checkCamera(visit.camera)
        val recording = requireNotNull(visit.recording)
        require(visit.camera in access.clip_cameras && !recording.expired)
        val version = requireNotNull(visit.path_version)
        require(version.matches(Regex("[a-f0-9]{64}")))
        val path = "/${uuid(visit.visit_id)}/recordings/${uuid(recording.recording_id)}"
        val suffix = if (part == null) "" else "/parts/$part"
        return request(path + suffix, visit.camera, version = version, annotations = annotations)
    }

    suspend fun recordingIndex(
        access: VisitAccess, visit: VisitDetail, annotations: Boolean, labels: Boolean,
    ): RecordingIndex {
        val index = read<RecordingIndex>(recordingRequest(access, visit, annotations))
        return withContext(Dispatchers.Default) { index.check(visit, annotations, labels && access.people) }
    }

    suspend fun recordingPart(access: VisitAccess, visit: VisitDetail, part: Int): VisitMedia.Clip {
        require(part in 0 until 262144)
        return media(recordingRequest(access, visit, part = part), clip = true) as VisitMedia.Clip
    }

    suspend fun reviewPeople() = VisitorApi(http, saved).people()

    suspend fun review(
        access: VisitAccess, visit: VisitDetail, item: VisitEvidence,
        preview: ReviewPreview, choice: VisitorReview,
    ) {
        access.checkCamera(visit.camera)
        val review = requireNotNull(item.review)
        require(access.people && access.review && item.kind == "face" && item in visit.evidence && !item.expired)
        require(preview.details.id == item.evidence_id && preview.details.revision == review.revision)
        require(choice.name == null && choice.action in listOf(ReviewAction.Label, ReviewAction.Correct, ReviewAction.Dismiss))
        val command = choice.command(preview)
        require(command.evidence_id == review.proof)
        val path = "/${uuid(visit.visit_id)}/reviews/${uuid(item.evidence_id)}"
        val post = request(path, visit.camera).newBuilder().post(object : RequestBody() {
            override fun contentType() = "application/json".toMediaType()
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) { sink.writeUtf8(json.encodeToString(command)) }
        }).build()
        read<ReviewReceipt>(post).verify(preview.details, choice, command)
    }

    suspend fun evidence(access: VisitAccess, visit: VisitDetail, item: VisitEvidence): VisitMedia {
        access.checkCamera(visit.camera)
        require(item in visit.evidence && !item.expired)
        require(if (item.clip) visit.camera in access.clip_cameras else access.people)
        val path = "/${uuid(visit.visit_id)}/evidence/${uuid(item.evidence_id)}"
        return media(request(path, visit.camera), item.clip)
    }

    private suspend fun media(request: Request, clip: Boolean): VisitMedia {
        return http.studioRequest(request, 35) { body ->
            val mime = if (clip) "video/mp4" else "image/png"
            require(body.contentType()?.let { "${it.type}/${it.subtype}" } == mime)
            val size = body.contentLength()
            require(size in 1..(64L shl 20))
            val bytes = ByteArray(size.toInt())
            body.source().readFully(bytes)
            require(body.source().exhausted())
            if (clip) {
                require(bytes.size >= 12 && String(bytes, 4, 4, Charsets.US_ASCII) == "ftyp")
                VisitMedia.Clip(bytes)
            } else {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                require(options.outMimeType == mime && options.outWidth in 1..16384 && options.outHeight in 1..16384)
                options.inJustDecodeBounds = false
                options.inSampleSize = 1
                while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 2048) {
                    options.inSampleSize *= 2
                }
                VisitMedia.Still(requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)))
            }
        }
    }
}
