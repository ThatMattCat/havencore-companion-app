package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.pairing.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.*
import java.time.Duration
import java.time.Instant

/** One unlocked editor lifetime. Never stored in saved instance state. */
internal class OwnerDraft(
    private val base: DisplayState,
    private val release: (EditorGrant) -> Unit = {},
) {
    private val room = base.room
    private var closed = false
    private var expiry: Job? = null
    private var grant: EditorGrant? = null
    private var lookup = 0L
    var catalog by mutableStateOf<Catalog?>(null)
        private set
    var cameras by mutableStateOf<List<CatalogEntry>?>(null)
        private set
    private var staged by mutableStateOf(emptySet<String>())
    var area by mutableStateOf(room?.area_id.orEmpty())
    val initial = room?.dashboard ?: legacyLayout(base.favorites)
    var document by mutableStateOf(initial)
    val requiresEditor get() = room?.dashboard?.access != document.access

    fun hasWakeSources(options: DisplayPreferences): Boolean {
        val selected = document.access
        return listOfNotNull(options.motion, options.doorbell).all { it in selected }
    }

    private fun clearAccess() {
        expiry?.cancel()
        expiry = null
        catalog = null
        cameras = null
        staged = emptySet()
        takeGrant()?.let(release)
        lookup++
    }

    // The publisher keeps the session until the one-shot write finishes.
    fun takeGrant() = grant.also { grant = null }

    fun close() {
        closed = true
        clearAccess()
    }

    fun sameBase(state: DisplayState) = state.pairingId == base.pairingId &&
        state.origin == base.origin && state.room?.assignment == room?.assignment &&
        state.room?.revision == room?.revision && state.connection == base.connection &&
        (room?.dashboard != null || state.order == base.order)

    fun current(state: DisplayState) = !closed && sameBase(state) && state.pending == null

    suspend fun loadCatalog(api: PairingApi, saved: Pairing, scope: CoroutineScope) {
        check(!closed && saved.id == base.pairingId && saved.origin == base.origin)
        clearAccess()
        val sequence = lookup
        var opening: EditorGrant? = null
        try {
            // Even if the panel disappears during the exchange, release a late receipt.
            withContext(Dispatchers.IO) { opening = api.editor(saved) }
            if (sequence != lookup) return
            val active = checkNotNull(opening)
            grant = active
            opening = null
            val result = withContext(Dispatchers.IO) { api.catalog(saved, active, "") }
            if (sequence != lookup) return
            check(active.expiresAt.isAfter(Instant.now()))
            catalog = result
            expiry = scope.launch {
                delay(Duration.between(Instant.now(), active.expiresAt).toMillis())
                if (grant === active) clearAccess()
            }
        } catch (e: Exception) {
            if (sequence == lookup) clearAccess()
            throw e
        } finally {
            opening?.let(release)
        }
    }

    fun approvedCamera(tile: Tile) = tile.actions == listOf("stream") &&
        (tile.entity_id in staged || tile.entity_id in room?.cameraIds.orEmpty())

    /** A new editor session invalidates all prior camera receipts. Do not carry them
     * through reconnection or restore them with a failed publication. */
    suspend fun camera(api: PairingApi, saved: Pairing, choice: CatalogEntry?) {
        val active = checkNotNull(grant)
        check(!closed && catalog != null)
        try {
            if (choice == null) {
                val rows = withContext(Dispatchers.IO) { api.cameras(saved, active) }
                if (grant === active && active.expiresAt.isAfter(Instant.now())) cameras = rows
            } else {
                check(choice.streamable && choice in cameras.orEmpty())
                val before = document
                val next = if (choice.entity_id in before.access) before
                    else before.addCamera(choice) ?: throw NoCameraSpace()
                withContext(Dispatchers.IO) { api.selectCamera(saved, active, choice, room?.revision ?: 0) }
                if (grant === active && active.expiresAt.isAfter(Instant.now()) && document == before) {
                    staged = staged + choice.entity_id
                    document = next
                }
            }
        } catch (error: RoomError) {
            if (grant === active && error.status in listOf(401, 403, 409)) clearAccess()
            throw error
        }
    }

    fun authorized(): Boolean {
        if (grant?.expiresAt?.isAfter(Instant.now()) == false) clearAccess()
        return !closed && (!requiresEditor || catalog != null) &&
            document.tiles.all { !it.entity_id.startsWith("camera.") || approvedCamera(it) }
    }

    fun publication(state: DisplayState): PublishRequest {
        check(current(state))
        require(area.isNotBlank() && (room == null || area == room.area_id))
        // The owner must explicitly disable or replace a hidden wake source
        // before migration. Never silently add it to the locked screen.
        require(hasWakeSources(state.preferences))
        require(document.validGrids())
        check(authorized())
        val proof = if (requiresEditor) checkNotNull(grant) else null
        return PublishRequest(Publication(room?.assignment, area, room?.revision ?: 0, document), proof)
    }
}

internal fun legacyLayout(rows: List<Reading>) = LayoutDocument(rows.mapIndexed { index, row ->
    val actions = when {
        !row.controllable -> emptyList()
        row.domain == "light" -> listOf("power")
        row.domain == "climate" -> listOf("target")
        else -> emptyList()
    }
    Tile(row.entity_id, (1..4).associate { columns ->
        columns.toString() to Cell(index % columns, index / columns, 1, 1)
    }, actions)
})

internal class NoCameraSpace : Exception()

internal enum class PublicationOutcome { Confirmed, Conflict, Rejected, Unconfirmed }

/** Single attempt. A missing receipt can still be reconciled with a fresh read. */
internal class PublishRequest(val body: Publication, private val proof: EditorGrant?) {
    fun send(api: PairingApi, saved: Pairing): PublicationOutcome? {
        try {
            api.publish(saved, body, proof)
        } catch (e: RoomError) {
            when (e.status) {
                401 -> throw e
                409 -> return PublicationOutcome.Conflict
                403, 422 -> return PublicationOutcome.Rejected
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The server may have committed before the connection closed.
        }
        return null
    }

    fun verify(room: Dashboard) =
        if (body.matches(room)) PublicationOutcome.Confirmed else PublicationOutcome.Unconfirmed
}

internal fun Publication.matches(room: Dashboard) =
    (assignment == null || assignment == room.assignment) && area_id == room.area_id &&
        room.revision == revision + 1 && room.dashboard == dashboard
