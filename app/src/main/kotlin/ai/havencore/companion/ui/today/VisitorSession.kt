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

internal enum class VisitorPanel { Snapshot, Profile, Gallery, Reference }

/** Owned by one resumed, unlocked composition. No profile, photo or
 * captured sample survives a pause in a ViewModel, saved state or disk cache. */
internal class VisitorSession(
    val page: Destination, private val scope: CoroutineScope, private val origin: String,
    private val id: String, private val pairing: PairingController,
    private val settings: SettingsRepository, private val lock: KeyguardManager,
) {
    var cameras by mutableStateOf(emptyList<CameraView>())
        private set
    var people by mutableStateOf(emptyList<Person>())
        private set
    var panel by mutableStateOf<VisitorPanel?>(null)
        private set
    var camera by mutableStateOf<CameraView?>(null)
        private set
    var profile by mutableStateOf<Person?>(null)
        private set
    var gallery by mutableStateOf<FaceGallery?>(null)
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

    fun close() {
        if (saving) return
        request?.cancel()
        loading = false
        failure = null
        panel = null
        camera = null
        discardSample()
        gallery = null
        profile = null
        photo = null
        frame = null
    }

    private fun reset() {
        close()
        expiry?.cancel()
        cameras = emptyList()
        people = emptyList()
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

    fun refresh(result: Int? = null) {
        if (!active || saving) return
        reset()
        run { api ->
            if (page == Destination.Cameras) cameras = api.cameras() else people = api.people()
            expire()
        }
        notice = result
    }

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

    fun saveReference() {
        val person = profile ?: return
        val capture = selected ?: return
        if (saving || loading || panel != VisitorPanel.Reference) return
        sampleExpiry?.cancel()
        sample = null
        selected = null
        run(write = true) {
            it.saveReference(person, capture)
            saving = false
            refresh(result = S.vis_enrolled)
        }
    }

    fun select(row: ReferencePhoto) {
        val person = profile ?: return
        photo = row
        frame = null
        run { frame = it.photo(person, row) }
    }
}
