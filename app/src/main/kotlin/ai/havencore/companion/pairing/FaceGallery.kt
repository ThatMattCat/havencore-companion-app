package ai.havencore.companion.pairing

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.Serializable

@Serializable
internal class FaceConditions(
    val angle: String?, val lighting: String?, val outdoor: Boolean?, val hat: Boolean?,
) {
    val tags get() = listOfNotNull(angle, lighting, "outdoor".takeIf { outdoor == true }, "hat".takeIf { hat == true })
}

@Serializable
internal class GalleryImage(
    val id: String, val source: String, val is_primary: Boolean, val automatic: Boolean,
    val available: Boolean, val camera: String?, val conditions: FaceConditions,
)

@Serializable
internal class FaceGallery(
    val person_id: String, val images: List<GalleryImage>, val coverage: Map<String, Int>,
    val missing: List<String>, val capture_cameras: List<String>,
) {
    fun checkFor(person: Person) {
        check(person_id == person.id && images.map { uuid(it.id) }.toSet() == person.images.map { it.id }.toSet())
        check(coverage.keys == setOf("front", "left", "right", "day", "ir", "outdoor", "hat"))
        check(coverage.values.all { it >= 0 } && missing.toSet() == coverage.filterValues { it == 0 }.keys)
        check(capture_cameras.all { it.matches(Regex("camera\\.[a-z0-9_]+")) })
    }
}

internal class Sample(val person: String, val camera: String, val hat: Boolean) {
    val id = UUID.randomUUID().toString()
}

internal class SelectedSample(val sample: Sample, val preview: SampleReply, val crop: Bitmap)

@Serializable
internal class SampleCommand(
    val action: String, val sample_id: String, val camera: String, val hat: Boolean? = null, val proof: String? = null,
)

@Serializable
internal class SampleReply(
    val action: String, val person_id: String, val sample_id: String, val camera: String,
    val conditions: FaceConditions? = null, val proof: String? = null, val crop_jpeg: String? = null,
    val ttl_seconds: Int? = null, val reference_id: String? = null,
) {
    fun verify(sample: Sample, expected: String) {
        check(action == expected && person_id == sample.person && sample_id == sample.id && camera == sample.camera)
        check((expected == "save_reference") == (reference_id != null))
        reference_id?.let(::uuid)
    }
}

internal fun decodeFaceCrop(encoded: String): Bitmap {
    val bytes = Base64.getDecoder().decode(encoded.also { check(it.length <= 2_000_000) })
    check(bytes.size >= 4 && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() &&
        bytes[bytes.lastIndex - 1] == 0xff.toByte() && bytes.last() == 0xd9.toByte())
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    check(bounds.outMimeType == "image/jpeg" && bounds.outWidth in 1..512 && bounds.outHeight in 1..512)
    return checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
}
