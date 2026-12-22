package ai.havencore.companion.pairing

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal enum class ReviewAction {
    @SerialName("label") Label,
    @SerialName("correct") Correct,
    @SerialName("dismiss") Dismiss,
    @SerialName("add_reference") AddReference,
    @SerialName("undo") Undo,
}

@Serializable
internal class PreviousReview(
    val request_id: String, val action: ReviewAction, val review_state: String,
    val person_id: String?, val person_name: String?,
)

internal class ReviewPreview(val details: ReviewDetails, val crop: Bitmap?)

@Serializable
internal class ReviewDetails(
    val id: String, val revision: Long, val review_state: String, val person_id: String?,
    val person_name: String?, val embedding_contributed: Boolean, val actions: List<ReviewAction>,
    val evidence_id: String?, val crop_jpeg: String?, val undo: PreviousReview?,
) {
    fun preview(row: Detection): ReviewPreview {
        check(id == row.id && revision in 0 until Long.MAX_VALUE && review_state == row.review_state)
        check(row.revision == null || row.revision == revision)
        check(person_id == row.person_id && person_name == row.person_name)
        checkIdentity(person_id, person_name)
        check(!embedding_contributed || person_id != null)
        check(actions.isNotEmpty() && (ReviewAction.Undo in actions) == (undo != null))
        undo?.let {
            uuid(it.request_id)
            check(it.action != ReviewAction.Undo && it.review_state in listOf("auto", "pending", "confirmed", "rejected"))
            checkIdentity(it.person_id, it.person_name)
            check((it.action == ReviewAction.AddReference) == embedding_contributed)
        }
        if (actions.all { it == ReviewAction.Undo } && crop_jpeg == null && evidence_id == null) {
            return ReviewPreview(this, null)
        }
        check(row.snapshot_available == true && (row.reviewable || row.namedMatch))
        check(ReviewAction.Label !in actions || row.reviewable)
        check(ReviewAction.Correct !in actions || row.namedMatch)
        check(ReviewAction.AddReference !in actions || (row.namedMatch && !embedding_contributed))
        check(evidence_id?.matches(Regex("[0-9a-f]{64}")) == true)
        return ReviewPreview(this, decodeFaceCrop(requireNotNull(crop_jpeg)))
    }

    private fun checkIdentity(id: String?, name: String?) {
        if (id == null) check(name == null) else {
            uuid(id)
            check(!name.isNullOrBlank())
        }
    }
}

internal class VisitorReview(val action: ReviewAction, val person: Person? = null, val name: String? = null) {
    fun command(preview: ReviewPreview): ReviewCommand {
        val details = preview.details
        require(action in details.actions)
        val undo = action == ReviewAction.Undo
        require(undo || preview.crop != null)
        if (action == ReviewAction.Label || action == ReviewAction.Correct) {
            require((person == null) != (name == null))
            person?.let { require(uuid(it.id) != details.person_id) }
            name?.let { require(it.isNotBlank() && it == it.trim() && it.length <= 200 && it.none(Char::isISOControl)) }
        } else require(person == null && name == null)
        return ReviewCommand(
            UUID.randomUUID().toString(), details.revision, action,
            evidence_id = if (undo) null else requireNotNull(details.evidence_id),
            person_id = if (action == ReviewAction.AddReference) requireNotNull(details.person_id) else person?.id,
            name = name, undo_request_id = if (undo) requireNotNull(details.undo).request_id else null,
        )
    }
}

@Serializable
internal class ReviewCommand(
    val request_id: String, val expected_revision: Long, val action: ReviewAction,
    val evidence_id: String? = null, val person_id: String? = null,
    val name: String? = null, val undo_request_id: String? = null,
)

@Serializable
internal class ReviewReceipt(
    val id: String, val revision: Long, val request_id: String, val action: ReviewAction,
    val review_state: String, val person_id: String?, val person_name: String?,
    val embedding_contributed: Boolean, val reference_id: String?, val removed: Int,
    val undo_request_id: String?,
) {
    fun verify(before: ReviewDetails, choice: VisitorReview, command: ReviewCommand) {
        check(id == before.id && revision == before.revision + 1 && request_id == command.request_id)
        check(action == command.action && undo_request_id == command.undo_request_id)
        check(embedding_contributed == (action == ReviewAction.AddReference))
        check((reference_id != null) == embedding_contributed)
        reference_id?.let(::uuid)
        check(if (before.embedding_contributed) removed > 0 else removed == 0)
        when (action) {
            ReviewAction.Label, ReviewAction.Correct -> {
                check(review_state == "confirmed" && uuid(requireNotNull(person_id)) != before.person_id)
                check(person_name == (choice.person?.name ?: choice.name))
                check(command.person_id == null || person_id == command.person_id)
            }
            ReviewAction.Dismiss -> check(review_state == "rejected" && person_id == null && person_name == null)
            ReviewAction.AddReference -> check(review_state == before.review_state &&
                person_id == before.person_id && person_name == before.person_name)
            ReviewAction.Undo -> with(requireNotNull(before.undo)) {
                check(this@ReviewReceipt.review_state == review_state &&
                    this@ReviewReceipt.person_id == person_id && this@ReviewReceipt.person_name == person_name)
            }
        }
    }
}

internal fun decodeFaceCrop(encoded: String, limit: Int = 512): Bitmap {
    val bytes = Base64.getDecoder().decode(encoded.also { check(it.length <= 2_000_000) })
    check(bytes.size >= 4 && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() &&
        bytes[bytes.lastIndex - 1] == 0xff.toByte() && bytes.last() == 0xd9.toByte())
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    check(bounds.outMimeType == "image/jpeg" && bounds.outWidth in 1..limit && bounds.outHeight in 1..limit)
    return checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
}
