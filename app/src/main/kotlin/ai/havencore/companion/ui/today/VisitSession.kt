package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.net.StudioHttpError
import ai.havencore.companion.pairing.*
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.time.Instant

/** One resumed personal view. The only retained navigation state outside
 * this object is the public name of the Visits tab. */
internal class VisitSession(
    private val scope: CoroutineScope,
    private val unlocked: () -> Boolean,
    private val inbox: suspend () -> CameraAlertApi,
    private val delivery: String? = null,
    private val client: suspend () -> VisitApi,
) {
    var access by mutableStateOf<VisitAccess?>(null)
        private set
    var camera by mutableStateOf<String?>(null)
        private set
    var page by mutableStateOf<VisitPage?>(null)
        private set
    var detail by mutableStateOf<VisitDetail?>(null)
        private set
    var opening by mutableStateOf(false)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var pathCheck by mutableIntStateOf(0)
        private set
    var recording by mutableStateOf<RecordingPlayback?>(null)
        private set
    var checkingRecording by mutableStateOf(false)
        private set
    val recordingOpen get() = checkingRecording || recording != null
    val canRefreshVisit get() = !saving && !checkingRecording &&
        (selection == null || media != null && (selection?.review == null || review != null))
    var failure by mutableStateOf<Int?>(null)
        private set
    var selection by mutableStateOf<VisitEvidence?>(null)
        private set
    var media by mutableStateOf<VisitMedia?>(null)
        private set
    var unavailable by mutableStateOf(emptySet<String>())
        private set
    var review by mutableStateOf<ReviewPreview?>(null)
        private set
    var people by mutableStateOf(emptyList<Person>())
        private set
    var saving by mutableStateOf(false)
        private set
    var reviewSaved by mutableStateOf(false)
        private set
    var mediaError by mutableStateOf<Int?>(null)
        private set
    var alerts by mutableStateOf(emptyList<CameraAlert>())
        private set
    var alertsUnavailable by mutableStateOf(false)
        private set
    var currentAlert by mutableStateOf<CameraAlert?>(null)
        private set
    var health by mutableStateOf<CameraHealth?>(null)
        private set
    var healthExpired by mutableStateOf(false)
        private set
    var recap by mutableStateOf<VisitRecap?>(null)
        private set
    var frame by mutableStateOf<WildlifeFrame?>(null)
        private set
    var image by mutableStateOf<WildlifeImage?>(null)
        private set
    var frameUnavailable by mutableStateOf(false)
        private set
    private var cursors by mutableStateOf(emptyList<String>())
    val hasNewer get() = cursors.isNotEmpty()
    private var request: Job? = null
    private var monitor: Job? = null
    private var active = false

    fun start() {
        active = true
        refresh()
    }

    fun stop() {
        active = false
        clear()
    }

    fun closeMedia(error: Int? = null) {
        if (selection != null || recordingOpen) {
            request?.cancel()
            refreshing = false
        }
        recording = null
        checkingRecording = false
        review = null
        saving = false
        reviewSaved = false
        people = emptyList()
        media = null
        selection = null
        mediaError = error
    }

    fun close() {
        request?.cancel()
        closeMedia()
        hidePreview()
        detail = null
        unavailable = emptySet()
        opening = false
        refreshing = false
    }

    private fun clear(error: Int? = null) {
        close()
        monitor?.cancel()
        page = null
        health = null
        healthExpired = false
        recap = null
        currentAlert = null
        alerts = emptyList()
        alertsUnavailable = false
        camera = null
        cursors = emptyList()
        access = null
        failure = error
    }

    private suspend fun guard() {
        currentCoroutineContext().ensureActive()
        if (currentAlert?.current(Instant.now()) == false) missingAlert()
        if (!active || !unlocked()) {
            clear(S.visit_locked)
            throw CancellationException()
        }
    }

    private fun missingAlert(): Nothing {
        clear(S.camera_alert_missing)
        throw CancellationException()
    }

    // An intent is only a pointer. Recheck the exact delivery before and after
    // each private read, even if the underlying visit remains authorized.
    private suspend fun grants(api: VisitApi, expected: VisitAccess?): VisitAccess {
        guard()
        val fresh = api.access()
        guard()
        if (expected != null && expected != fresh) {
            clear(S.visit_changed)
            throw CancellationException()
        }
        if (delivery != null) {
            val match = inbox().poll().active().singleOrNull { it.delivery_id == delivery } ?: missingAlert()
            guard()
            match.checkAccess(fresh)
            val previous = currentAlert
            if (previous != null && previous.copy(posted = match.posted) != match) missingAlert()
            currentAlert = match
        }
        return fresh
    }

    private fun failed(error: Exception) {
        clear(when ((error as? StudioHttpError)?.code ?: (error as? RoomError)?.status) {
            401 -> S.room_revoked
            403 -> S.visit_denied
            400, 409 -> S.visit_changed
            404, 410 -> S.visit_missing
            else -> S.vis_offline
        })
    }

    // Continue checking access even while a still or paused video is on screen.
    private fun watch() {
        monitor = scope.launch {
            launch {
                delay(120_000)
                clear(S.vis_expired)
            }
            launch {
                while (isActive) {
                    delay(500)
                    guard()
                    if (!healthExpired && health?.current(Instant.now()) == false) healthExpired = true
                    if (alerts.isNotEmpty()) alerts = alerts.filter { it.current(Instant.now()) }
                    if (image?.expires?.isAfter(Instant.now()) == false) hidePreview()
                    detail?.evidence?.forEach {
                        if (it.evidence_id !in unavailable && it.expired) unavailable += it.evidence_id
                    }
                    val visit = detail
                    if (selection == null && visit?.recording?.expired == true) {
                        if (recordingOpen) closeMedia(S.recording_expired)
                        detail = visit.copy(recording = null)
                    }
                    if (selection?.expired == true) closeMedia(S.visit_media_missing)
                }
            }
            while (isActive) {
                delay(if (recordingOpen) 9_000 else 10_000)
                val expected = access ?: continue
                // A user action supersedes a poll. Never cancel a transfer
                // or a review write to check for a newer report.
                if (request?.isActive != true) {
                    if (detail != null) {
                        refreshVisit(automatic = true)
                        continue
                    }
                    val selected = camera
                    if (selected != null && !hasNewer && page?.items?.any { visitStage(it.report_stage) != null } == true) {
                        read(expected) { api, current ->
                            val first = api.page(current, selected, null)
                            grants(api, current)
                            page = first
                            refreshAlerts(current)
                        }
                        continue
                    }
                }
                try {
                    grants(client(), expected)
                    if (delivery == null) refreshAlerts(expected)
                } catch (e: Exception) {
                    ensureActive()
                    failed(e)
                }
            }
        }
    }

    private fun read(
        expected: VisitAccess?, manualRefresh: Boolean = false, block: suspend (VisitApi, VisitAccess) -> Unit,
    ) {
        if (!active) return
        request?.cancel()
        refreshing = manualRefresh
        request = scope.launch(Dispatchers.Main.immediate) {
            try {
                guard()
                val api = client()
                if (recordingOpen && !checkingRecording) {
                    // Bound access checks too. Never leave a paused picture
                    // visible indefinitely behind a stalled network request.
                    withTimeoutOrNull(9_000) {
                        block(api, grants(api, expected))
                        true
                    } ?: clear(S.vis_offline)
                } else block(api, grants(api, expected))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                failed(e)
            } finally {
                if (isActive) refreshing = false
            }
        }
    }

    private suspend fun refreshAlerts(current: VisitAccess) {
        try {
            val result = inbox().poll().active()
            guard()
            result.forEach { it.checkAccess(current) }
            alerts = result
            alertsUnavailable = false
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            val status = (e as? StudioHttpError)?.code ?: (e as? RoomError)?.status
            if (status in listOf(401, 403)) throw e
            alerts = emptyList()
            // Older agents do not advertise camera alerts.
            alertsUnavailable = status != 404
        }
    }

    fun refresh() {
        if (health != null) return showHealth()
        if (recap != null) return showRecap()
        if (delivery == null) return load(camera)
        clear()
        if (!active) return
        watch()
        read(null) { api, current ->
            val alert = checkNotNull(currentAlert)
            access = current
            val result = api.detail(current, alert.camera, alert.visit_id)
            grants(api, current)
            publish(result)
        }
    }
    fun select(camera: String) = load(camera, expected = access)
    fun older() {
        val next = page?.next ?: return
        if (next in cursors) return clear(S.visit_changed)
        load(camera, cursors + next, access)
    }
    fun newer() = load(camera, cursors.dropLast(1), access)

    private fun load(target: String? = null, history: List<String> = emptyList(), expected: VisitAccess? = null) {
        clear()
        if (!active) return
        watch()
        read(expected) { api, current ->
            val chosen = target?.takeIf { it in current.visit_cameras } ?: current.visit_cameras.firstOrNull()
            if (chosen == null) throw RoomError(403)
            val result = api.page(current, chosen, history.lastOrNull())
            grants(api, current)
            access = current
            camera = chosen
            page = result
            cursors = history
            refreshAlerts(current)
        }
    }

    fun showHealth() {
        val selected = camera ?: return
        val expected = access ?: return
        clear()
        watch()
        read(expected) { api, current ->
            val result = try {
                api.health(current, selected)
            } catch (error: StudioHttpError) {
                if (error.code !in listOf(404, 502, 503, 504)) throw error
                null
            }
            grants(api, current)
            access = current
            camera = selected
            health = result?.checked(current, selected, Instant.now()) ?: CameraHealth(1, selected, "offline")
        }
    }

    fun showRecap(until: String? = null) {
        val selected = camera ?: return
        val expected = access ?: return
        clear()
        watch()
        read(expected) { api, current ->
            val result = api.recap(current, selected, until)
            grants(api, current)
            access = current
            camera = selected
            recap = result
        }
    }

    fun timeline() = load(camera, expected = access)

    fun open(source: EncounterSource) {
        val result = recap ?: return
        if (result.encounters.none { source in it.sources }) return
        inspect(result.camera, source.visit_id)
    }

    fun hidePreview() {
        if (frame != null) request?.cancel()
        frame = null
        image = null
        frameUnavailable = false
    }

    fun preview(target: WildlifeFrame) {
        val result = recap ?: return
        if (result.encounters.none { it.preview == target }) return
        hidePreview()
        frame = target
        read(access) { api, current ->
            val loaded = try {
                api.preview(current, result.camera, target)
            } catch (e: StudioHttpError) {
                if (e.code !in listOf(404, 503)) throw e
                null
            }
            grants(api, current)
            if (loaded == null || !loaded.expires.isAfter(Instant.now())) frameUnavailable = true
            else image = loaded
        }
    }

    fun open(row: VisitRow) {
        if (row !in page?.items.orEmpty()) return
        inspect(row.camera, row.visit_id)
    }

    fun follow(link: VisitLink) {
        val source = detail ?: return
        if (link !in source.links) return
        val peer = link.peer(source)
        inspect(peer.camera, peer.visit_id, source, link)
    }

    private fun inspect(camera: String, id: String, source: VisitDetail? = null, link: VisitLink? = null) {
        close()
        opening = true
        read(access) { api, current ->
            if (source != null) {
                val latest = api.detail(current, source.camera, source.visit_id)
                if (link !in latest.links) throw RoomError(404)
                guard()
            }
            val result = api.detail(current, camera, id)
            if (link != null && link !in result.links) throw RoomError(404)
            grants(api, current)
            publish(result)
            opening = false
        }
    }

    fun refreshVisit(automatic: Boolean = false) {
        val visit = detail ?: return
        if (!canRefreshVisit || refreshing || automatic && request?.isActive == true) return
        recording?.let {
            return loadRecording(it.target, it.mode, recheck = true, manual = !automatic)
        }
        read(access, manualRefresh = !automatic) { api, current ->
            val fresh = api.detail(current, visit.camera, visit.visit_id)
            grants(api, current)
            if (detail !== visit) return@read
            if (!automatic) {
                unavailable = emptySet()
                mediaError = null
                // A mask can withdraw measurements at the same version.
                pathCheck++
            }
            publish(fresh)
            if (delivery == null) refreshAlerts(current)
        }
    }

    // A stage can repeat. Replace the entire authorized projection, including
    // the row behind the sheet, without inserting linked or recap visits.
    private fun publish(fresh: VisitDetail) {
        val previous = detail
        if (previous == fresh) return
        detail = fresh
        page = page?.let { current ->
            current.copy(items = current.items.map { row ->
                if (row.camera == fresh.camera && row.visit_id == fresh.visit_id) fresh.summary() else row
            })
        }
        unavailable = emptySet()
        reviewSaved = false
        val item = selection ?: return
        if (item.expired || item !in fresh.evidence ||
            previous?.observations?.filter { it.member_id == item.member_id } !=
                fresh.observations.filter { it.member_id == item.member_id }) {
            closeMedia(S.visit_media_missing)
        }
    }

    // A mask change or deletion can withdraw bytes without changing phone grants.
    private suspend fun checkEvidence(
        api: VisitApi, current: VisitAccess, visit: VisitDetail, item: VisitEvidence,
    ): Boolean {
        val fresh = api.detail(current, visit.camera, visit.visit_id)
        grants(api, current)
        if (detail !== visit || selection !== item) return false
        publish(fresh)
        if (item.expired) closeMedia(S.visit_media_missing)
        return selection === item
    }

    // Called from the visible path panel only. Leaving it cancels the read
    // without interrupting the session monitor or an in-flight media request.
    suspend fun paths(visit: VisitDetail, after: String?): VisitPaths? {
        val expected = access ?: return null
        if (visit !== detail) return null
        try {
            val api = client()
            grants(api, expected)
            val item = selection
            if (item != null && !checkEvidence(api, expected, visit, item)) return null
            if (detail !== visit) return null
            val result = try {
                api.paths(expected, visit, after)
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                when ((e as? StudioHttpError)?.code) {
                    401, 403 -> throw e
                    404, 409 -> {
                        // Never retry a cursor against a different report.
                        if (detail === visit) refreshVisit(automatic = true)
                        return null
                    }
                }
                null
            }
            grants(api, expected)
            return result.takeIf { detail === visit && selection === item && item?.expired != true }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            failed(e)
            return null
        }
    }

    fun openRecording() {
        if (saving || recordingOpen) return
        closeMedia()
        loadRecording(0, RecordingMode())
    }

    // All transitions, including adjacent parts and paused seeks, pass through
    // the personal session. A late decoder callback cannot reopen a closed view.
    fun seekRecording(
        source: RecordingPlayback, target: Int?, mode: RecordingMode = source.mode,
        play: Boolean = false, member: String? = source.path?.member_id,
    ) {
        if (source !== recording || checkingRecording) return
        loadRecording(target, mode, play, member)
    }

    private fun loadRecording(
        target: Int?, mode: RecordingMode, play: Boolean = false, member: String? = null,
        recheck: Boolean = false, manual: Boolean = false,
    ) {
        val visit = detail ?: return
        val ref = visit.recording ?: return
        if (ref.expired) return closeMedia(S.recording_expired)
        val previous = recording
        checkingRecording = !recheck
        read(access, manualRefresh = manual) { api, current ->
            suspend fun sameVisit(): Boolean {
                val fresh = api.detail(current, visit.camera, visit.visit_id)
                grants(api, current)
                if (fresh != visit || ref.expired) {
                    publish(fresh)
                    closeMedia(if (ref.expired) S.recording_expired else S.recording_changed)
                    return false
                }
                return true
            }
            if (!sameVisit()) return@read
            try {
                val index = api.recordingIndex(current, visit, mode.annotated, mode.labels)
                grants(api, current)
                val paths = if (mode.overview) {
                    val remaining = index.strokes.orEmpty().map { it.member_id }.toMutableSet()
                    val items = mutableListOf<MemberPath>()
                    var after: String? = null
                    while (remaining.isNotEmpty()) {
                        val page = api.paths(current, visit, after)
                        grants(api, current)
                        for (path in page.items) if (remaining.remove(path.member_id)) items.add(path)
                        after = page.next ?: break
                    }
                    index.paths(items)
                } else emptyList()
                if (ref.expired) return@read closeMedia(S.recording_expired)
                if (previous?.changed(index, mode, paths) == true) return@read closeMedia(S.recording_changed)
                if (recheck) return@read

                val path = paths.find { it.member_id == member } ?: paths.firstOrNull()
                val position = target ?: path?.points?.let { it[it.size / 2].ms } ?: previous?.frame ?: previous?.target ?: 0
                require(position in 0..ref.duration_ms)
                val part = index.partAt(position)
                val clip = when {
                    part == null -> null
                    previous?.part == part -> previous.clip
                    else -> {
                        val bytes = api.recordingPart(current, visit, part)
                        grants(api, current)
                        if (!sameVisit()) return@read
                        // A profile or mask can change during a slow encode
                        // without advancing the visible report.
                        if (mode.annotated) {
                            val latest = api.recordingIndex(current, visit, true, mode.labels)
                            grants(api, current)
                            if (index != latest) return@read closeMedia(S.recording_changed)
                        }
                        bytes
                    }
                }
                if (ref.expired) return@read closeMedia(S.recording_expired)
                recording = RecordingPlayback(index, mode, paths, path, position, clip, play)
                checkingRecording = false
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                val code = (e as? StudioHttpError)?.code ?: (e as? RoomError)?.status
                if (code == 401 || code == 403) throw e
                // Drop the picture and measurements before checking whether the
                // sequence still exists, including on an older or offline server.
                recording = null
                checkingRecording = true
                if (sameVisit()) closeMedia(when {
                    code == 409 -> S.recording_changed
                    mode.annotated -> S.recording_overlay_error
                    else -> S.recording_missing
                })
            }
        }
    }

    fun view(item: VisitEvidence) {
        val visit = detail ?: return
        if (item !in visit.evidence) return
        closeMedia()
        if (item.expired || item.evidence_id in unavailable) return closeMedia(S.visit_media_missing)
        selection = item
        read(access) { api, current ->
            val result = try {
                api.evidence(current, visit, item)
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                if ((e as? StudioHttpError)?.code in listOf(401, 403)) throw e
                // A missing file can also mean a withdrawn visit. Re-read
                // the sequence before leaving it available without media.
                val fresh = api.detail(current, visit.camera, visit.visit_id)
                grants(api, current)
                publish(fresh)
                if (item in fresh.evidence) unavailable += item.evidence_id
                closeMedia(S.visit_media_missing)
                return@read
            }
            if (!checkEvidence(api, current, visit, item)) return@read
            media = result
            val offer = item.review ?: return@read
            val checked = checkNotNull(detail)
            val directory = api.reviewPeople()
            if (!checkEvidence(api, current, checked, item)) return@read
            val face = requireNotNull(checked.observations.single { it.id == item.observation_id }.face)
            val person = face.person_id?.let { id -> directory.single { it.id == id } }
            val action = if (person == null) ReviewAction.Label else ReviewAction.Correct
            people = directory
            val before = ReviewDetails(item.evidence_id, offer.revision, if (person == null) "pending" else "auto",
                person?.id, person?.name, false, listOf(action, ReviewAction.Dismiss), offer.proof, null, null)
            review = ReviewPreview(before, (result as VisitMedia.Still).bitmap)
        }
    }

    fun saveReview(before: ReviewPreview, choice: VisitorReview) {
        if (saving || review !== before) return
        val item = selection ?: return
        val visit = detail ?: return
        saving = true
        read(access) { api, current ->
            if (!checkEvidence(api, current, visit, item)) return@read
            try {
                api.review(current, checkNotNull(detail), item, before, choice)
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                if ((e as? StudioHttpError)?.code in listOf(401, 403, 409)) throw e
                clear(S.visit_review_unconfirmed)
                return@read
            }
            grants(api, current)
            val fresh = api.detail(current, visit.camera, visit.visit_id)
            grants(api, current)
            val face = fresh.observations.singleOrNull { it.id == item.observation_id }?.face
            if (face == null || face.person_id != choice.person?.id ||
                face.reason != (if (choice.person == null) "dismissed" else "owner_label")) {
                clear(S.visit_review_unconfirmed)
                return@read
            }
            publish(fresh)
            closeMedia()
            reviewSaved = true
        }
    }
}
