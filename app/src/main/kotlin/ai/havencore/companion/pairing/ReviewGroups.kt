package ai.havencore.companion.pairing

import java.time.Instant
import kotlinx.serialization.Serializable

@Serializable internal class BatchItem(val id: String, val command: ReviewCommand)
@Serializable internal class ReviewBatch(val token: String, val items: List<BatchItem>)
@Serializable internal class CleanupScope(val scope: String, val camera: String? = null)
@Serializable internal class CleanupCounts(
    val scope: String, val camera: String? = null, val events: Int, val ignored: Int, val no_face: Int, val snapshots: Int,
)

internal class FaceAppearance(val time: String, val preview: ReviewPreview)
internal class RelatedFaces(val token: String, val anchor: Detection, val items: List<FaceAppearance>)

@Serializable
internal class RelatedReply(val token: String, val items: List<Candidate>) {
    fun verified(anchor: Detection): RelatedFaces {
        check(items.size in 1..8 && items.distinctBy { it.id }.size == items.size)
        check(items.first().id == anchor.id && items.first().revision == anchor.revision)
        check(items.first().review_state == anchor.review_state)
        return RelatedFaces(uuid(token), anchor, items.map { it.verified(anchor.camera) })
    }
}

@Serializable
internal class Candidate(
    val id: String, val revision: Long, val review_state: String, val camera: String,
    val captured_at: String, val evidence_id: String, val crop_jpeg: String,
) {
    fun verified(source: String): FaceAppearance {
        check(camera == source)
        Instant.parse(captured_at)
        val event = Detection(uuid(id), camera, captured_at, review_state, outcome = "unknown",
            snapshot_available = true, review_eligible = true)
        val details = ReviewDetails(id, revision, review_state, null, null, false,
            listOf(ReviewAction.Label, ReviewAction.Dismiss), evidence_id, crop_jpeg, null)
        return FaceAppearance(captured_at, details.preview(event))
    }
}
