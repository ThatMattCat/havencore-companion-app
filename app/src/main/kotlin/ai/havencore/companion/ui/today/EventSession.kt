package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.data.SettingsRepository
import ai.havencore.companion.pairing.*
import android.app.KeyguardManager
import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/** The open event, where its clip was and which subject stood out. */
internal data class EventMarker(
    val event: String, val position: Long, val playing: Boolean, val full: Boolean, val highlight: String? = null,
)

/** Holds the filter and the open event only while the activity is rebuilt for a rotation,
 * which is also how full screen turns the phone. Never saved, and empty after any other pause. */
internal class EventResume : ViewModel() {
    var filter: EventFilter? = null
    var marker: EventMarker? = null
}

/** The name a row's picture is kept under: the event and the version of its small pictures. A
 * picture that changed on the server has another version, so it is asked for again. */
internal fun thumbKey(row: EventRow) = row.thumbs?.let { "${row.id}@${it.v}" } ?: row.id

/** Recorded camera events for one paired phone. Read-only.
 * Everything private is dropped when the phone locks, the app leaves the screen, access ends
 * or two minutes pass without use. Nothing is written to disk. */
internal class EventSession(
    private val scope: CoroutineScope, private val origin: String, private val id: String,
    private val pairing: PairingController, private val settings: SettingsRepository,
    private val lock: KeyguardManager,
    private val video: (EventClip, Long, Boolean, (EventError) -> Unit) -> EventPlayer,
    /** Words a name that was carried over from another event, for the label on its box. */
    private val probably: (String) -> String = { it },
) {
    var filter by mutableStateOf(EventFilter())
        private set
    var rows by mutableStateOf(emptyList<EventRow>())
        private set
    var cameras by mutableStateOf(emptyList<EventCamera>())
        private set
    var next by mutableStateOf<String?>(null)
        private set
    var truncated by mutableStateOf(false)
        private set
    var loaded by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var paging by mutableStateOf(false)
        private set
    var failure by mutableStateOf<Int?>(null)
        private set
    /** A plain line above the list: the event a notification pointed at could not be opened. */
    var notice by mutableStateOf<Int?>(null)
        private set
    var pageFailure by mutableStateOf<Int?>(null)
        private set
    /** The list's pictures by [thumbKey]. The paired answers are never stored by HTTP, so this is
     * the only copy. It is emptied with everything else here and holds a bounded number. */
    val thumbs = mutableStateMapOf<String, Bitmap>()

    var open by mutableStateOf<String?>(null)
        private set
    var report by mutableStateOf<EventReport?>(null)
        private set
    var opening by mutableStateOf(false)
        private set
    var issue by mutableStateOf<Int?>(null)
        private set
    var player by mutableStateOf<EventPlayer?>(null)
        private set
    var clipIssue by mutableStateOf<Int?>(null)
        private set
    var full by mutableStateOf(false)
        private set
    val faces = mutableStateMapOf<String, Bitmap>()
    val zoom = EventZoom()
    /** Boxes, paths and zones for the open clip. Null until loaded, and when there are none. */
    var drawing by mutableStateOf<EventDrawing?>(null)
        private set
    /** Why something is not drawn over the clip. The clip plays either way. */
    var drawingNotes by mutableStateOf(emptyList<Int>())
        private set
    /** The bits of [EventLayer] that are shown. Remembered between visits. */
    var layers by mutableIntStateOf(DefaultEventLayers)
        private set
    /** The subject whose box and path stand out, chosen on its card. */
    var highlight by mutableStateOf<String?>(null)
        private set

    private val work = SupervisorJob(scope.coroutineContext[Job])
    private val order = ArrayDeque<String>()
    private val asked = mutableSetOf<String>()
    private val askedFaces = mutableSetOf<String>()
    private var active = false
    private var turn = 0
    private var expiry: Job? = null
    private var resume = 0L

    /** The filter and the open event as they were when the screen was last left. */
    var parked: Pair<EventFilter, EventMarker?>? = null
        private set

    private suspend fun api() = withContext(Dispatchers.IO) {
        if (settings.wallDisplayEnabledFlow.first() || httpsOrigin(settings.configFlow.first().baseUrl) != origin ||
            lock.isDeviceLocked || lock.isKeyguardLocked) throw RoomError(401)
        pairing.events(origin, id)
    }

    private fun launch(block: suspend CoroutineScope.() -> Unit) = scope.launch(work + Dispatchers.Main.immediate, block = block)

    fun start(saved: EventFilter? = null, marker: EventMarker? = null) {
        active = true
        parked = null
        failure = null
        saved?.let { filter = it }
        launch { settings.eventLayersFlow.first()?.let { layers = it } }
        load()
        marker?.let {
            inspect(it.event, it.position, it.playing, it.full)
            // Full screen turns the phone, which rebuilds the screen. The chosen subject comes along.
            highlight = it.highlight
        }
    }

    fun stop() {
        if (active) parked = filter to open?.let {
            EventMarker(it, player?.position ?: resume, player?.playing ?: false, full, highlight)
        }
        active = false
        clear()
        failure = null
        notice = null
    }

    private fun closePlayer() {
        player?.close()
        player = null
    }

    private fun closeEvent() {
        closePlayer()
        open = null
        report = null
        opening = false
        issue = null
        clipIssue = null
        full = false
        faces.clear()
        askedFaces.clear()
        zoom.reset()
        resume = 0
        drawing = null
        drawingNotes = emptyList()
        highlight = null
    }

    private fun clear() {
        turn++
        work.cancelChildren()
        expiry = null
        closeEvent()
        rows = emptyList()
        cameras = emptyList()
        next = null
        truncated = false
        loaded = false
        loading = false
        paging = false
        pageFailure = null
        thumbs.clear()
        order.clear()
        asked.clear()
    }

    /** Access ended or the view expired. Nothing private stays on screen. */
    private fun fail(message: Int) {
        clear()
        // A withdrawn camera must not keep refusing the whole list.
        filter = EventFilter()
        failure = message
    }

    private fun fatal(e: Exception) = e is RoomError || (e as? EventError)?.status.let { it == 401 || it == 403 }

    private fun message(e: Exception, event: Boolean = false): Int {
        if (e is RoomError) return S.room_revoked
        val error = e as? EventError ?: return S.vis_offline
        return when (error.status) {
            401 -> S.room_revoked
            403 -> S.evt_denied
            404, 410 -> if (event) S.evt_missing else S.evt_unsupported
            501 -> S.evt_unsupported
            503 -> if (error.detail == "storage_unavailable") S.evt_storage else S.evt_camera_down
            502 -> S.evt_camera_down
            else -> S.vis_offline
        }
    }

    /** Restarts the two minute limit. A playing clip keeps the view open, a paused one does not. */
    fun touch() {
        expiry?.cancel()
        expiry = launch {
            delay(120_000)
            if (player?.playing == true) touch() else fail(S.vis_expired)
        }
    }

    fun refresh() {
        if (active) load()
    }

    fun choose(next: EventFilter) {
        if (!active || next == filter) return
        notice = null
        // The heading and the filters stay on screen while the new list loads.
        rows = emptyList()
        this.next = null
        truncated = false
        thumbs.clear()
        order.clear()
        asked.clear()
        filter = next
        load()
    }

    private fun load() {
        val mine = ++turn
        loading = true
        paging = false
        failure = null
        pageFailure = null
        launch {
            try {
                val page = api().list(filter)
                if (mine != turn) return@launch
                cameras = page.cameras
                rows = page.events
                next = page.next
                truncated = page.truncated
                loaded = true
                // A row whose pictures changed has another key, so its old picture goes too.
                val kept = rows.map(::thumbKey).toSet()
                thumbs.keys.retainAll(kept)
                order.retainAll(kept)
                // A picture that failed earlier gets another try.
                asked.clear()
                asked.addAll(thumbs.keys)
                touch()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (mine == turn) fail(message(e))
            } finally {
                if (mine == turn) loading = false
            }
        }
    }

    /** The next older page. */
    fun more() {
        val before = next ?: return
        if (!active || paging || loading) return
        val mine = turn
        paging = true
        pageFailure = null
        launch {
            try {
                val page = api().list(filter, before)
                if (mine != turn) return@launch
                val known = rows.map { it.id }.toSet()
                rows = rows + page.events.filter { it.id !in known }
                next = page.next
                truncated = page.truncated
                touch()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (mine == turn) {
                    if (fatal(e)) fail(message(e)) else pageFailure = message(e)
                }
            } finally {
                if (mine == turn) paging = false
            }
        }
    }

    /** Called as a row scrolls into view. Only a bounded number of pictures stay in memory.
     * [sharp] asks for a small picture at twice the size, for a dense screen. */
    fun thumbnail(row: EventRow, sharp: Boolean = false) {
        val key = thumbKey(row)
        if (!active || !row.available || !asked.add(key)) return
        val mine = turn
        launch {
            try {
                val picture = api().thumbnail(row.id, row.thumbs, sharp)
                if (mine != turn || rows.none { thumbKey(it) == key }) return@launch
                thumbs[key] = picture
                order.addLast(key)
                while (order.size > MaxThumbnails) {
                    val old = order.removeFirst()
                    thumbs.remove(old)
                    asked.remove(old)
                }
                touch()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (mine == turn && fatal(e)) fail(message(e))
            }
        }
    }

    /** [linked] marks an event that a notification pointed at. If it is gone, or its camera was
     * withdrawn, the list is shown again with a line that says so. */
    fun inspect(event: String, at: Long = 0, play: Boolean = true, wide: Boolean = false, linked: Boolean = false) {
        if (!active) return
        closeEvent()
        notice = null
        open = event
        opening = true
        full = wide
        resume = at
        val mine = turn
        launch {
            try {
                val found = api().report(event)
                if (mine != turn || open != event) return@launch
                report = found
                touch()
                // Full screen only lasts while there is a clip to show.
                if (found.has_video) {
                    draw(event, found)
                    show(event, at, play)
                } else full = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (mine == turn && open == event) {
                    if (linked && (e as? EventError)?.status in setOf(403, 404, 410)) {
                        closeEvent()
                        notice = S.note_gone
                        // Asked again, so a phone that lost every camera is told that instead.
                        return@launch load()
                    }
                    if (fatal(e)) return@launch fail(message(e))
                    full = false
                    issue = message(e, true)
                }
            } finally {
                if (mine == turn && open == event) opening = false
            }
        }
    }

    /** Asks for what to draw over the clip. The clip never waits for it and plays without it. */
    private fun draw(event: String, found: EventReport) {
        val mine = turn
        drawingNotes = emptyList()
        launch {
            try {
                val overlay = api().overlay(event)
                if (mine != turn || open != event) return@launch
                val built = eventDrawing(overlay, found, probably)
                drawing = built.takeIf { it.traces.isNotEmpty() || it.shapes.isNotEmpty() }
                drawingNotes = built.notes
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (mine != turn || open != event) return@launch
                if (fatal(e)) return@launch fail(message(e))
                val error = e as? EventError
                // A server from before the overlay has no such route. The event itself did answer.
                val older = error?.status == 501 || (error?.status == 404 && error.detail == null)
                drawingNotes = listOf(if (older) S.evt_draw_unsupported else S.evt_draw_failed)
            }
        }
    }

    fun layer(layer: EventLayer) {
        layers = layers xor layer.bit
        val chosen = layers
        // Kept even if the screen closes before it is written.
        scope.launch(NonCancellable) { settings.setEventLayers(chosen) }
        touch()
    }

    /** Makes one subject stand out in the picture. Choosing it again shows all alike. */
    fun pick(subject: String) {
        highlight = subject.takeIf { it != highlight }
        touch()
    }

    private suspend fun show(event: String, at: Long, play: Boolean) {
        val clip = api().clip(event)
        if (open != event) return
        closePlayer()
        clipIssue = null
        player = video(clip, at, play) { e -> refused(event, e) }
    }

    private fun refused(event: String, e: EventError) {
        if (!active || open != event) return
        resume = player?.position ?: resume
        closePlayer()
        if (fatal(e)) return fail(message(e))
        full = false
        zoom.reset()
        clipIssue = when (e.status) {
            404 -> S.evt_no_clip
            415 -> S.evt_decoder
            0, 416 -> S.evt_clip_failed
            else -> message(e, true)
        }
    }

    /** Opens the clip again from where it stopped. */
    fun replay() {
        val event = open ?: return
        if (!active || report?.has_video != true) return
        clipIssue = null
        val mine = turn
        if (drawing == null) report?.let { draw(event, it) }
        launch {
            try {
                show(event, resume, true)
                touch()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (mine == turn && open == event) {
                    if (fatal(e)) return@launch fail(message(e))
                    full = false
                    clipIssue = message(e, true)
                }
            }
        }
    }

    /** The first picture never arrived. */
    fun stalled() {
        open?.let { refused(it, EventError(0)) }
    }

    fun widen(wide: Boolean) {
        if (wide && player == null) return
        full = wide
        zoom.reset()
        touch()
    }

    fun face(name: String) {
        val event = open ?: return
        if (!active || !askedFaces.add(name)) return
        val mine = turn
        launch {
            try {
                val picture = api().face(event, name)
                if (mine == turn && open == event) faces[name] = picture
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (mine == turn && fatal(e)) fail(message(e))
            }
        }
    }

    fun dismiss() {
        closeEvent()
        touch()
    }

    /** The line above the list was read. */
    fun acknowledge() {
        notice = null
    }

    private companion object {
        const val MaxThumbnails = 40
    }
}
