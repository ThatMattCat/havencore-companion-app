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
    val created_at: String, val notes: String? = null,
    val images: List<ReferencePhoto> = emptyList(),
)

@Serializable
internal class ReferencePhoto(
    val id: String, val is_primary: Boolean, val created_at: String,
    val source: String, val quality_score: Float? = null,
)

@Serializable private class CameraList(val cameras: List<CameraView>)
@Serializable private class Directory(val people: List<Person>)

private val cameraEntity = Regex("camera\\.[a-z0-9_]+")
internal fun uuid(value: String) = value.also { require(UUID.fromString(it).toString() == it) }

internal class VisitorApi(client: OkHttpClient, private val saved: Pairing) {
    private val http = client.newBuilder().cache(null).readTimeout(32, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }

    private fun request(path: String): Request.Builder {
        require(httpsOrigin(saved.origin) == saved.origin)
        return Request.Builder().url("${saved.origin}/api/companion/pairing/$path".toHttpUrl())
            .header("Authorization", "Bearer ${saved.credential}").header("Cache-Control", "no-store")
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

    suspend fun current(camera: CameraView): Bitmap {
        require(camera.available && camera.entity.matches(cameraEntity))
        return jpeg("cameras/${camera.entity}/snapshot")
    }

    suspend fun photo(person: Person, image: ReferencePhoto) =
        jpeg("people/${uuid(person.id)}/images/${uuid(image.id)}")

    // Decode on OkHttp's worker. Bound compressed and decoded sizes independently
    // for wide panoramic cameras. Never write private media to a file or disk cache.
    private suspend fun jpeg(path: String): Bitmap =
        http.studioRequest(request(path).build(), 35) { body ->
            decodeCameraJpeg(body)
        }

    private inline fun <reified T> Request.Builder.jsonPost(command: T) = post(object : RequestBody() {
        override fun contentType() = "application/json".toMediaType()
        override fun isOneShot() = true
        override fun writeTo(sink: BufferedSink) { sink.writeUtf8(json.encodeToString(command)) }
    })

    private fun galleryRequest(person: String) = request("people/${uuid(person)}/gallery/v1")

    suspend fun gallery(person: Person) = read<FaceGallery>(galleryRequest(person.id)).also { it.checkFor(person) }

    suspend fun capture(gallery: FaceGallery, sample: Sample): SelectedSample {
        require(sample.person == gallery.person_id && sample.camera in gallery.capture_cameras)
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
