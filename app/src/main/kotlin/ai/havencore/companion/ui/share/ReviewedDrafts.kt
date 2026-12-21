package ai.havencore.companion.ui.share

import java.util.UUID

/** Main-thread, single-use handoff. Neither an exported intent nor a navigation
 * argument can supply message text. Drafts are not persisted across process death. */
class ReviewedDrafts {
    private var pending: Pair<String, String>? = null

    fun clear() { pending = null }

    fun prepare(text: String): String {
        val id = UUID.randomUUID().toString()
        pending = id to text
        return id
    }

    fun take(id: String?): String? {
        val (expected, text) = pending ?: return null
        if (id != expected) return null
        pending = null
        return text
    }
}
