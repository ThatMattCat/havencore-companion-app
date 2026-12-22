package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.data.SettingsRepository
import ai.havencore.companion.net.StudioHttpError
import ai.havencore.companion.pairing.*
import android.app.KeyguardManager
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

internal enum class VisitorPanel { Snapshot, Event, Profile, Gallery, Reference, Review, Choose, Confirm, Filters, Related, Cleanup }

/** Owned by one resumed, unlocked composition. No profile, draft, photo or
 * pending review survives a pause in a ViewModel, saved state or disk cache. */
internal class VisitorSession(
    val page: Destination, private val scope: CoroutineScope, private val origin: String,
    private val id: String, private val pairing: PairingController,
    private val settings: SettingsRepository, private val lock: KeyguardManager,
) {
    var cameras by mutableStateOf(emptyList<CameraView>())
        private set
    var people by mutableStateOf(emptyList<Person>())
        private set
    var timeline by mutableStateOf<Timeline?>(null)
        private set
    private val defaults = DetectionFilters(limit = if (page == Destination.Unknowns) 100 else 50)
    var filters by mutableStateOf(defaults)
        private set
    var panel by mutableStateOf<VisitorPanel?>(null)
        private set
    var camera by mutableStateOf<CameraView?>(null)
        private set
    var event by mutableStateOf<Detection?>(null)
        private set
    var profile by mutableStateOf<Person?>(null)
        private set
    var gallery by mutableStateOf<FaceGallery?>(null)
        private set
    var suggestion by mutableStateOf<Suggestion?>(null)
        private set
    var selected by mutableStateOf<SelectedSample?>(null)
        private set
    private var sample: Sample? = null
    private var sampleExpiry: Job? = null
    var photo by mutableStateOf<ReferencePhoto?>(null)
        private set
    var frame by mutableStateOf<Bitmap?>(null)
        private set
    var fetched by mutableLongStateOf(0L)
        private set
    var preview by mutableStateOf<ReviewPreview?>(null)
        private set
    var choice by mutableStateOf<VisitorReview?>(null)
        private set
    var related by mutableStateOf<RelatedFaces?>(null)
        private set
    var cleanup by mutableStateOf<CleanupCounts?>(null)
        private set
    var savedBatch by mutableStateOf<RelatedFaces?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set
    var failure by mutableStateOf<Int?>(null)
        private set
    var notice by mutableStateOf<Int?>(null)
        private set
    private var request: Job? = null
    private var expiry: Job? = null
    private var active = false
    private var failedPhotos by mutableStateOf(emptySet<String>())
    fun photoUnavailable(row: Detection) = row.snapshot_available == false || row.id in failedPhotos
    fun needsReview(row: Detection) = row.reviewable && !photoUnavailable(row)
    val canReview get() = timeline?.can_review == true && event?.let { row ->
        row.review_eligible != null && (row.namedMatch || row.review_state == "rejected" ||
            (needsReview(row) && frame != null))
    } == true

    private suspend fun api(): VisitorApi = withContext(Dispatchers.IO) {
        if (settings.wallDisplayEnabledFlow.first() || httpsOrigin(settings.configFlow.first().baseUrl) != origin ||
            lock.isDeviceLocked || lock.isKeyguardLocked) throw RoomError(401)
        pairing.visitors(origin, id)
    }

    fun start() {
        active = true
        refresh()
    }

    fun stop() {
        active = false
        saving = false
        reset()
    }

    fun dismiss() {
        if (savedBatch != null) refresh(result = S.vis_batch_saved) else close()
    }

    fun close() {
        if (saving) return
        request?.cancel()
        loading = false
        failure = null
        panel = null
        camera = null
        event = null
        discardSample()
        gallery = null
        suggestion = null
        profile = null
        photo = null
        frame = null
        related = null
        savedBatch = null
        cleanup = null
        preview = null
        choice = null
        if (page != Destination.People) people = emptyList()
    }

    private fun reset() {
        close()
        expiry?.cancel()
        cameras = emptyList()
        people = emptyList()
        timeline = null
        failedPhotos = emptySet()
        filters = defaults
        notice = null
    }

    private fun run(write: Boolean = false, block: suspend (VisitorApi) -> Unit) {
        if (!active || saving) return
        request?.cancel()
        saving = write
        loading = true
        failure = null
        notice = null
        request = scope.launch(Dispatchers.Main.immediate) {
            try {
                block(api())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val status = (e as? StudioHttpError)?.code ?: (e as? RoomError)?.status
                saving = false
                if (write || status == 401 || status == 403) reset()
                failure = when {
                    status == 401 -> S.room_revoked
                    status == 403 -> if (page == Destination.Cameras) S.vis_camera_denied else S.vis_people_denied
                    write && (status == 409 || status == 410) -> S.vis_changed
                    write -> S.vis_uncertain
                    panel == VisitorPanel.Reference && status == 422 -> S.gallery_unclear
                    panel == VisitorPanel.Reference -> S.vis_preview_failed
                    panel == VisitorPanel.Review || panel == VisitorPanel.Related -> S.vis_preview_failed
                    status == 404 || status == 410 -> S.vis_missing
                    status == 409 -> S.vis_unavailable
                    else -> S.vis_offline
                }
            } finally {
                if (isActive) {
                    loading = false
                    saving = false
                }
            }
        }
    }

    private fun expire() {
        expiry?.cancel()
        expiry = scope.launch {
            delay(120_000)
            if (!saving) {
                reset()
                failure = S.vis_expired
            }
        }
    }

    fun refresh(query: DetectionFilters = filters, result: Int? = null) {
        if (!active || saving) return
        reset()
        filters = query
        run { api ->
            when (page) {
                Destination.Cameras -> cameras = api.cameras()
                Destination.People -> people = api.people()
                else -> timeline = api.timeline(filters, page == Destination.Unknowns)
            }
            expire()
        }
        notice = result
    }

    fun suggestions() {
        val current = timeline ?: return
        val row = event ?: return
        if (!canReview || loading || row.group_revision == null || panel != VisitorPanel.Event) return
        frame = null
        panel = VisitorPanel.Related
        run { api ->
            val result = api.related(current, row)
            if (result.items.size > 1) people = api.people()
            related = result
        }
    }

    fun applySelected(rows: List<FaceAppearance>, target: VisitorReview) {
        val current = timeline ?: return
        val group = related ?: return
        if (loading || savedBatch != null || panel != VisitorPanel.Related) return
        run(write = true) {
            val result = it.applyRelated(current, group, rows, target)
            saving = false
            // Start the normal private-view timeout again after slow work.
            expire()
            savedBatch = result
        }
    }

    fun undoSelected() {
        val current = timeline ?: return
        val saved = savedBatch ?: return
        if (loading || panel != VisitorPanel.Related) return
        run(write = true) {
            it.applyRelated(current, saved, saved.items, VisitorReview(ReviewAction.Undo))
            saving = false
            refresh(result = S.vis_undone)
        }
    }

    fun previewCleanup(camera: String?, all: Boolean) {
        val current = timeline ?: return
        if (loading || !current.can_review || page != Destination.Unknowns) return
        panel = VisitorPanel.Cleanup
        cleanup = null
        run {
            cleanup = it.cleanup(current, CleanupScope(if (all) "all_unknowns" else "rejected", camera))
        }
    }

    fun filter() { panel = VisitorPanel.Filters }

    fun view(row: CameraView) {
        if (!row.available) return
        close()
        panel = VisitorPanel.Snapshot
        camera = row
        run {
            frame = it.current(row)
            fetched = SystemClock.elapsedRealtime()
        }
    }

    fun inspect(row: Detection) {
        close()
        panel = VisitorPanel.Event
        event = row
        if (row.snapshot_available == false) return
        run { api ->
            try {
                frame = api.savedFrame(row)
                failedPhotos -= row.id
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failedPhotos += row.id
                throw e
            }
        }
    }

    fun show(id: String) {
        close()
        panel = VisitorPanel.Profile
        run { api ->
            val person = api.profile(id)
            profile = person
            val first = person.images.firstOrNull() ?: return@run
            photo = first
            frame = api.photo(person, first)
        }
    }

    fun coverage() {
        val person = profile ?: return
        if (saving) return
        discardSample()
        suggestion = null
        preview = null
        frame = null
        photo = null
        gallery = null
        panel = VisitorPanel.Gallery
        run {
            gallery = it.gallery(person)
            expire()
        }
    }

    private fun discardSample() {
        sampleExpiry?.cancel()
        val pending = sample
        sample = null
        selected = null
        // A lost discard or disposal of the whole composition also has a
        // hard deadline in the service. Never send the approval proof here.
        if (pending != null) scope.launch {
            try {
                api().discard(pending)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The sample expires without a save.
            }
        }
    }

    fun capture(camera: String, hat: Boolean) {
        val report = gallery ?: return
        if (loading || saving || panel != VisitorPanel.Gallery || camera !in report.capture_cameras) return
        val draft = Sample(report.person_id, camera, hat)
        sample = draft
        panel = VisitorPanel.Reference
        run {
            val result = it.capture(report, draft)
            if (draft !== sample) return@run
            selected = result
            expire()
            sampleExpiry = scope.launch {
                delay(requireNotNull(result.preview.ttl_seconds) * 1000L)
                if (!saving && draft === sample) {
                    discardSample()
                    failure = S.gallery_expired
                }
            }
        }
    }

    fun openSuggestion(row: Suggestion) {
        val person = profile ?: return
        val report = gallery ?: return
        if (loading || saving || panel != VisitorPanel.Gallery || row !in report.suggestions) return
        suggestion = row
        panel = VisitorPanel.Reference
        run {
            preview = it.suggestion(person, report, row)
            expire()
        }
    }

    fun decideReference(approve: Boolean) {
        val person = profile ?: return
        if (saving || loading || panel != VisitorPanel.Reference) return
        val capture = selected
        val row = suggestion
        val face = preview
        if (capture != null && approve) {
            sampleExpiry?.cancel()
            sample = null
            selected = null
            run(write = true) {
                it.saveReference(person, capture)
                saving = false
                refresh(result = S.vis_enrolled)
            }
        } else if (face != null && row != null) {
            run(write = true) {
                it.decideSuggestion(person, row, face, approve)
                saving = false
                refresh(result = if (approve) S.vis_enrolled else S.gallery_skipped)
            }
        }
    }

    fun select(row: ReferencePhoto) {
        val person = profile ?: return
        photo = row
        frame = null
        run { frame = it.photo(person, row) }
    }

    fun reviewFace() {
        val page = timeline ?: return
        val row = event ?: return
        if (!canReview || loading || saving || panel != VisitorPanel.Event) return
        panel = VisitorPanel.Review
        frame = null
        run { preview = it.preview(page, row) }
    }

    fun identify() {
        val actions = preview?.details?.actions ?: return
        if (loading || saving || panel !in listOf(VisitorPanel.Review, VisitorPanel.Choose) ||
            (ReviewAction.Label !in actions && ReviewAction.Correct !in actions)) return
        panel = VisitorPanel.Choose
        run { people = it.people() }
    }

    fun confirm(value: VisitorReview) {
        val review = preview ?: return
        if (loading || saving || value.action !in review.details.actions) return
        choice = value
        panel = VisitorPanel.Confirm
    }

    fun cancel() {
        if (saving) return
        choice = null
        panel = VisitorPanel.Review
    }

    fun submit() {
        val page = timeline ?: return
        val row = event ?: return
        val target = choice ?: return
        val reviewed = preview ?: return
        if (panel != VisitorPanel.Confirm || saving || loading) return
        choice = null
        run(write = true) {
            val result = it.review(page, row, reviewed, target)
            saving = false
            refresh(result = when (result.action) {
                ReviewAction.Dismiss -> if (result.removed > 0) S.vis_removed else S.vis_ignored
                ReviewAction.AddReference -> S.vis_enrolled
                ReviewAction.Correct -> if (result.removed > 0) S.vis_retracted else S.vis_labeled
                ReviewAction.Label -> S.vis_labeled
                ReviewAction.Undo -> if (result.removed > 0) S.vis_unlearned else S.vis_undone
            })
        }
    }
}
