package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.net.StudioHttpError
import ai.havencore.companion.pairing.*
import androidx.compose.runtime.*
import kotlinx.coroutines.*

/** A single resumed editor. Neither private data nor pending writes enter saved state. */
internal class SetupSession(
    private val scope: CoroutineScope,
    private val unlocked: () -> Boolean,
    private val client: suspend () -> CameraSetupApi,
) {
    var access by mutableStateOf<SetupAccess?>(null)
        private set
    var settings by mutableStateOf<SetupSettings?>(null)
        private set
    var review by mutableStateOf<SetupPreview?>(null)
        private set
    var tested by mutableStateOf<StreamTest?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var failure by mutableStateOf<Int?>(null)
        private set
    var notice by mutableStateOf<Int?>(null)
        private set
    private var pending: SetupChange? = null
    private var operation: Job? = null
    private var monitor: Job? = null
    private var resumed = false

    fun start() {
        resumed = true
        refresh()
    }

    fun stop() {
        resumed = false
        clear()
    }

    private fun clear(error: Int? = null) {
        operation?.cancel()
        monitor?.cancel()
        access = null
        settings = null
        busy = false
        discardReview()
        failure = error
    }

    fun discardReview() {
        pending = null
        review = null
        tested = null
        notice = null
    }

    private suspend fun guard() {
        currentCoroutineContext().ensureActive()
        if (!resumed || !unlocked()) {
            clear(S.setup_locked)
            throw CancellationException()
        }
    }

    private suspend fun authorized(): CameraSetupApi {
        guard()
        val api = client()
        val fresh = api.access()
        guard()
        if (access != null && access != fresh) throw RoomError(403)
        access = fresh
        return api
    }

    private fun fail(e: Exception, writing: Boolean = false) {
        val code = (e as? StudioHttpError)?.code ?: (e as? RoomError)?.status
        clear(when {
            code == 401 -> S.room_revoked
            code == 403 -> S.setup_denied
            code == 409 -> S.setup_conflict
            writing -> S.setup_unknown
            code == 404 -> S.setup_unavailable
            else -> S.vis_offline
        })
    }

    fun refresh() {
        if (busy || !resumed) return
        clear()
        monitor = scope.launch {
            launch {
                while (isActive) {
                    delay(500)
                    guard()
                }
            }
            while (isActive) {
                delay(10_000)
                try {
                    authorized()
                } catch (e: Exception) {
                    ensureActive()
                    fail(e)
                }
            }
        }
        request {
            val cameras = access!!.config_cameras
            if (cameras.size == 1) read(it, cameras.single())
        }
    }

    private fun request(writing: Boolean = false, rejected: Int = S.setup_rejected, block: suspend (CameraSetupApi) -> Unit) {
        if (!resumed || busy) return
        busy = true
        discardReview()
        operation = scope.launch {
            try {
                block(authorized())
                guard()
                busy = false
            } catch (e: Exception) {
                ensureActive()
                if (!writing && settings != null && (e as? StudioHttpError)?.code == 422) {
                    notice = rejected
                    busy = false
                } else fail(e, writing)
            }
        }
    }

    fun select(camera: String) {
        if (camera !in access?.config_cameras.orEmpty() || busy) return
        settings = null
        request { read(it, camera) }
    }

    private suspend fun read(api: CameraSetupApi, target: String, revision: Long? = null,
                             expected: Effective? = null, geometry: Geometry? = null) {
        val current = api.load(target)
        authorized()
        if (revision != null) {
            require(current.revision == revision && current.camera.effective == expected)
            require(current.camera.draft.geometry == geometry)
            notice = if (expected?.enabled == false) S.setup_pause_saved else S.setup_saved
        }
        settings = current
    }

    fun inspect(change: SetupChange) {
        val current = settings ?: return
        if (current.camera.id != change.camera || current.revision != change.expected) return
        request(rejected = if (change.action == "test") S.setup_test_failed else S.setup_rejected) { api ->
            when (change.action) {
                "test" -> {
                    val result = api.test(change)
                    authorized()
                    tested = result
                }
                "preview" -> {
                    val result = api.preview(change)
                    require(current.camera.video == (result.replay != null))
                    require(current.camera.effective == result.before)
                    authorized()
                    pending = result.review?.let { change.copy(action = "publish", review = it) }
                    review = result
                }
            }
        }
    }

    fun publish() {
        val change = pending ?: return
        val after = review?.after ?: return
        save(change, after)
    }

    fun pause() {
        val current = settings ?: return
        val active = current.camera.effective ?: return
        if (active.enabled) {
            save(SetupChange(current.camera.id, current.revision, "pause", 1), active.copy(enabled = false))
        }
    }

    private fun save(change: SetupChange, expected: Effective) = request(writing = true) { api ->
        val geometry = change.draft?.geometry ?: settings?.camera?.draft?.geometry
        val revision = api.save(change)
        guard()
        read(api, change.camera, revision, expected, geometry)
    }
}
