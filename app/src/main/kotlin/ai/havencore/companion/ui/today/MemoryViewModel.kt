package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.data.SettingsRepository
import ai.havencore.companion.net.StudioHttpError
import ai.havencore.companion.pairing.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.util.UUID

internal enum class Shelf(val wire: String, val title: Int, val description: Int) {
    Suggestions("proposals", S.today_review, S.memory_proposals),
    Episodes("L2", S.memory_episodes, S.memory_l2),
    Summaries("L3", S.memory_summaries, S.memory_l3),
    Persistent("L4", S.memory_persistent, S.memory_l4),
    Activity("activity", S.memory_activity, S.memory_reviews),
}

internal enum class MemoryAction(val wire: String, val title: Int, val explanation: Int, val success: Int) {
    Add("add", S.memory_add, S.memory_add_body, S.memory_added),
    Edit("edit", S.memory_edit, S.memory_edit_body, S.memory_edited),
    Approve("approve", S.memory_approve, S.memory_approve_body, S.memory_approved),
    Reject("reject", S.memory_reject, S.memory_reject_body, S.memory_rejected),
    Demote("demote", S.memory_demote, S.memory_demote_body, S.memory_demoted),
    Delete("delete", S.memory_delete, S.memory_delete_body, S.memory_deleted);

    val editing get() = this == Add || this == Edit
}

internal data class MemoryReview(
    val entry: MemoryEntry?,
    val action: MemoryAction? = null,
    val draft: String = entry?.text.orEmpty(),
    val importance: Int = entry?.importance?.coerceIn(1, 5) ?: 3,
    val confirming: Boolean = false,
    val sources: Sources? = null,
    val fetching: Boolean = false,
    val unavailable: Boolean = false,
) {
    val valid get() = draft.isNotBlank() && draft.length <= 4000 &&
        (entry == null || draft.trim() != entry.text || importance != entry.importance)
}

/** Private content lives only in memory. A retry always reads, never repeats a write. */
internal class MemoryViewModel(
    val origin: String,
    private val id: String,
    private val pairing: PairingController,
    private val settings: SettingsRepository,
) : ViewModel() {
    var shelf by mutableStateOf(Shelf.Suggestions)
        private set
    var page by mutableStateOf<MemoryPage?>(null)
        private set
    private val history = mutableMapOf<Shelf, List<String>>()
    val pageNumber get() = history[shelf].orEmpty().size + 1
    var query by mutableStateOf("")
        private set
    var tiers by mutableStateOf(Layer.entries.toList())
        private set
    var review by mutableStateOf<MemoryReview?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set
    var error by mutableStateOf<Int?>(null)
        private set
    var success by mutableStateOf<Int?>(null)
        private set
    private var request: Job? = null
    private var sourceRequest: Job? = null
    private var submitted = false
    private var visible = false

    fun resume() {
        visible = true
        refresh(restore = true)
    }

    fun pause() {
        visible = false
    }

    private suspend fun api() = withContext(Dispatchers.IO) {
        if (settings.wallDisplayEnabledFlow.first() || httpsOrigin(settings.configFlow.first().baseUrl) != origin)
            throw RoomError(401)
        pairing.memory(origin, id)
    }

    private fun clearPage() {
        request?.cancel()
        dismiss()
        page = null
        loading = false
        error = null
        success = null
    }

    fun leave() {
        if (!saving) clearPage()
        history.clear()
        shelf = Shelf.Suggestions
        query = ""
        tiers = Layer.entries.toList()
        submitted = false
    }

    fun select(next: Shelf) {
        if (saving) return
        query = ""
        submitted = false
        shelf = next
        refresh()
    }

    fun move(next: Boolean) {
        if (saving || loading || query.isNotEmpty()) return
        val cursors = history[shelf].orEmpty()
        history[shelf] = if (next) cursors + (page?.next ?: return) else cursors.dropLast(1)
        refresh()
    }

    fun type(value: String) {
        if (saving || value.length > 512) return
        clearPage()
        query = value
        submitted = false
        if (value.isEmpty()) refresh()
    }

    fun toggle(layer: Layer) {
        if (layer in tiers && tiers.size == 1) return
        tiers = if (layer in tiers) tiers - layer else tiers + layer
        type(query)
    }

    fun search() {
        if (query.isBlank() || saving) return
        submitted = true
        refresh()
    }

    fun refresh(restore: Boolean = false) {
        if (saving || (query.isNotEmpty() && !submitted)) return
        val previous = if (restore) review else null
        clearPage()
        val body = if (submitted) MemoryQuery("search", q = query.trim(), tiers = tiers)
            else MemoryQuery(shelf.wire, history[shelf]?.lastOrNull())
        loading = true
        request = viewModelScope.launch {
            try {
                val fresh = api().browse(body)
                page = fresh
                if (previous != null) {
                    val entry = previous.entry
                    if ((entry == null || fresh.entries.any { it.id == entry.id && it.revision == entry.revision })
                        && (fresh.manage || previous.action == null)) {
                        review = previous.copy(fetching = false, sources = null)
                        if (previous.fetching || previous.sources != null) sources()
                    } else error = S.memory_stale
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                fail(e)
            } finally {
                if (isActive) loading = false
            }
        }
    }

    private fun fail(e: Exception, write: Boolean = false) {
        val status = (e as? StudioHttpError)?.code ?: (e as? RoomError)?.status
        dismiss()
        page = null
        error = when (status) {
            401, 403 -> {
                query = ""
                submitted = false
                history.clear()
                if (status == 401) S.room_revoked else S.memory_denied
            }
            409 -> S.memory_stale
            404 -> S.memory_old
            else -> if (write) S.memory_uncertain else S.memory_failed
        }
    }

    fun inspect(entry: MemoryEntry) {
        if (!saving && page?.entries?.contains(entry) == true) review = MemoryReview(entry)
    }

    fun dismiss() {
        sourceRequest?.cancel()
        review = null
    }

    fun sources() {
        val current = review ?: return
        val entry = current.entry ?: return
        if (current.fetching || saving) return
        if (current.sources != null) {
            review = current.copy(sources = null)
            return
        }
        review = current.copy(fetching = true, unavailable = false)
        sourceRequest = viewModelScope.launch {
            try {
                val result = api().sources(entry)
                review = current.copy(sources = result)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                if (e is RoomError || (e as? StudioHttpError)?.code in listOf(401, 403, 409)) fail(e)
                else review = current.copy(unavailable = true)
            }
        }
    }

    fun choose(action: MemoryAction) {
        if (page?.manage != true || saving) return
        val current = review ?: if (action == MemoryAction.Add) MemoryReview(null) else return
        sourceRequest?.cancel()
        review = current.copy(action = action, confirming = !action.editing, fetching = false)
    }

    fun edit(value: String, importance: Int) {
        if (!saving && importance in 1..5) review = review?.copy(draft = value, importance = importance)
    }

    fun preview() {
        review?.takeIf { it.valid }?.let { review = it.copy(confirming = true) }
    }

    fun cancel() {
        val current = review ?: return
        if (current.confirming && current.action?.editing == true) review = current.copy(confirming = false)
        else if (current.action != null && current.entry != null) review = MemoryReview(current.entry)
        else dismiss()
    }

    fun confirm(onChanged: () -> Unit) {
        val current = review ?: return
        val action = current.action ?: return
        if (saving || !current.confirming || page?.manage != true || (action.editing && !current.valid)) return
        val body = MemoryChange(action.wire, current.entry?.id ?: UUID.randomUUID().toString(),
            current.entry?.revision, current.draft.trim().takeIf { action.editing },
            current.importance.takeIf { action.editing })
        dismiss()
        saving = true
        success = null
        page = null
        viewModelScope.launch {
            try {
                api().change(body)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                fail(e, write = true)
                return@launch
            } finally {
                saving = false
            }
            if (!visible) return@launch
            onChanged()
            history.clear()
            refresh()
            success = action.success
        }
    }
}
