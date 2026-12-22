package ai.havencore.companion.pairing

import android.graphics.Bitmap
import java.time.Instant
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
internal class Suggestion(
    val detection_id: String, val revision: Long, val review_state: String, val camera: String,
    val captured_at: String, val reason: String, val conditions: FaceConditions,
) {
    fun detection(person: Person) = Detection(
        uuid(detection_id), camera, captured_at, review_state, person.id, person.name,
        outcome = "identified", revision = revision, snapshot_available = true, review_eligible = false,
    )
}

@Serializable
internal class FaceGallery(
    val person_id: String, val images: List<GalleryImage>, val coverage: Map<String, Int>,
    val missing: List<String>, val can_review: Boolean, val capture_cameras: List<String>,
    val suggestions: List<Suggestion>,
) {
    fun checkFor(person: Person) {
        check(person_id == person.id && images.map { uuid(it.id) }.toSet() == person.images.map { it.id }.toSet())
        check(coverage.keys == setOf("front", "left", "right", "day", "ir", "outdoor", "hat"))
        check(coverage.values.all { it >= 0 } && missing.toSet() == coverage.filterValues { it == 0 }.keys)
        check(can_review || suggestions.isEmpty() && capture_cameras.isEmpty())
        check(capture_cameras.all { it.matches(Regex("camera\\.[a-z0-9_]+")) })
        check(suggestions.size <= 5 && suggestions.distinctBy { it.detection_id }.size == suggestions.size)
        suggestions.forEach {
            uuid(it.detection_id)
            Instant.parse(it.captured_at)
            check(it.revision >= 0 && it.review_state in listOf("auto", "confirmed") && it.camera.isNotBlank())
        }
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

@Serializable
internal class SuggestionCommand(
    val action: String, val detection_id: String, val expected_revision: Long? = null, val command: ReviewCommand? = null,
)

@Serializable
internal class Skipped(val action: String, val person_id: String, val detection_id: String)
