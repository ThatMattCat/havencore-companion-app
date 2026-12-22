package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.net.StudioHttpError
import ai.havencore.companion.pairing.*
import androidx.compose.runtime.*
import kotlinx.coroutines.*

/** One unlocked personal session. Reviews, settings and opt-ins never enter saved state. */
internal class RuleSession(
    private val scope: CoroutineScope, private val unlocked: () -> Boolean,
    private val consentChanged: () -> Unit = {},
    private val client: suspend () -> CameraRulesApi,
) {
    var access by mutableStateOf<RuleAccess?>(null)
        private set
    var current by mutableStateOf<RuleSettings?>(null)
        private set
    var review by mutableStateOf<RuleReview?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var failure by mutableStateOf<Int?>(null)
        private set
    var notice by mutableStateOf<Int?>(null)
        private set
    private var pending: RuleChange? = null
    private var job: Job? = null
    private var watch: Job? = null
    private var resumed = false

    fun start() {
        resumed = true
        refresh()
    }

    fun stop() {
        resumed = false
        clear()
    }

    fun discard() {
        pending = null
        review = null
        notice = null
    }

    private fun clear(error: Int? = null) {
        job?.cancel()
        watch?.cancel()
        discard()
        current = null
        access = null
        busy = false
        failure = error
    }

    private suspend fun guard() {
        currentCoroutineContext().ensureActive()
        if (!resumed || !unlocked()) {
            clear(S.setup_locked)
            throw CancellationException()
        }
    }

    private suspend fun checked(): CameraRulesApi {
        guard()
        val api = client()
        val fresh = api.access()
        guard()
        if (fresh.cameras.isEmpty() || (access != null && access != fresh)) throw RoomError(403)
        access = fresh
        return api
    }

    private fun fail(error: Exception, writing: Boolean = false) {
        val code = (error as? StudioHttpError)?.code ?: (error as? RoomError)?.status
        clear(when {
            code == 401 -> S.room_revoked
            code == 403 -> S.rules_denied
            code == 409 -> S.setup_conflict
            writing -> S.setup_unknown
            else -> S.vis_offline
        })
    }

    fun refresh() {
        if (busy || !resumed) return
        clear()
        watch = scope.launch {
            launch {
                while (isActive) {
                    delay(500)
                    guard()
                }
            }
            while (isActive) {
                delay(10_000)
                try {
                    checked()
                } catch (e: Exception) {
                    ensureActive()
                    fail(e)
                }
            }
        }
        request { api -> access!!.cameras.singleOrNull()?.let { read(api, it) } }
    }

    private fun request(writing: Boolean = false, block: suspend (CameraRulesApi) -> Unit) {
        if (busy || !resumed) return
        busy = true
        discard()
        job = scope.launch {
            try {
                block(checked())
                guard()
                busy = false
            } catch (e: Exception) {
                ensureActive()
                if (!writing && current != null && (e as? StudioHttpError)?.code == 422) {
                    notice = S.rules_invalid
                    busy = false
                } else fail(e, writing)
            }
        }
    }

    private suspend fun read(api: CameraRulesApi, camera: String, expected: RuleSettings? = null) {
        val result = api.load(camera, access!!)
        checked()
        if (expected != null) require(result == expected)
        current = result
    }

    fun select(camera: String) {
        if (busy || camera !in access?.cameras.orEmpty()) return
        current = null
        request { read(it, camera) }
    }

    fun preview(policy: RulePolicy, sample: RuleSample) {
        val s = current ?: return
        if (s.settings == null) return
        val change = RuleChange(camera = s.camera, expected = s.revision, action = "preview",
            settings = policy, sample = sample)
        request {
            val result = it.preview(change)
            checked()
            pending = change.copy(action = "save", review = result.review)
            review = result
        }
    }

    fun confirm() = pending?.let { save(it) }

    fun consent() {
        val s = current ?: return
        val enabled = s.opted_in ?: return
        save(RuleChange(camera = s.camera, expected = s.revision, action = "consent", opted_in = !enabled))
    }

    private fun save(change: RuleChange) {
        val s = current ?: return
        val receipt = when {
            change.action == "consent" -> S.rules_consent_saved
            review?.unsupported?.isEmpty() == true -> S.rules_saved
            else -> S.rules_saved_draft
        }
        request(writing = true) { api ->
            api.save(change)
            if (change.action == "consent") consentChanged()
            guard()
            read(api, s.camera, s.copy(revision = s.revision + 1,
                settings = change.settings ?: s.settings, opted_in = change.opted_in ?: s.opted_in))
            notice = receipt
        }
    }
}
