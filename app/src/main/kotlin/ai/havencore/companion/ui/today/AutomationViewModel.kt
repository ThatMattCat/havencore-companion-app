package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.data.SettingsRepository
import ai.havencore.companion.net.AgendaItem
import ai.havencore.companion.net.AutonomyRun
import ai.havencore.companion.net.StudioHttpError
import ai.havencore.companion.pairing.*
import android.app.KeyguardManager
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

internal class AutomationAccess(
    val origin: String, val id: String, private val pairing: PairingController,
    private val settings: SettingsRepository,
) {
    suspend fun api() = withContext(Dispatchers.IO) {
        if (settings.wallDisplayEnabledFlow.first() || httpsOrigin(settings.configFlow.first().baseUrl) != origin)
            throw RoomError(401)
        pairing.automations(origin, id)
    }
}

internal fun automationIssue(e: Exception, write: Boolean = false): Int =
    when ((e as? StudioHttpError)?.code ?: (e as? RoomError)?.status) {
        401 -> S.room_revoked
        403 -> S.auto_denied
        404 -> S.auto_missing
        409 -> S.auto_stale
        400, 422 -> S.auto_invalid
        else -> if (write) S.auto_uncertain else S.auto_offline
    }

internal enum class RoutineSection(val title: Int) {
    Agenda(S.auto_agenda), Activity(S.auto_activity), Tasks(S.auto_tasks), Engine(S.auto_engine),
}

internal data class ScheduleDraft(
    val item: AgendaItem? = null,
    val id: String = item?.id ?: UUID.randomUUID().toString(),
    val name: String = item?.name.orEmpty(), val cron: String = item?.cron ?: "0 9 * * *",
    val once: Boolean = item?.config?.once ?: true,
) {
    val ready get() = name.isNotBlank() && name.length <= 120 && cron.isNotBlank() &&
        (item == null || name.trim() != item.name || cron.trim() != item.cron)
}

internal class AutomationViewModel(
    private val access: AutomationAccess, private val keyguard: KeyguardManager,
) : ViewModel() {
    var section by mutableStateOf(RoutineSection.Agenda)
        private set
    var filters by mutableStateOf(RunFilters())
        private set
    var history by mutableStateOf<List<AutonomyRun>?>(null)
        private set
    var tasks by mutableStateOf<List<PhoneTask>?>(null)
        private set
    var runId by mutableStateOf<String?>(null)
        private set
    var review by mutableStateOf<RunReview?>(null)
        private set
    var answer by mutableStateOf<Boolean?>(null)
        private set
    var expired by mutableStateOf(false)
        private set
    var item by mutableStateOf<AgendaItem?>(null)
        private set
    var draft by mutableStateOf<ScheduleDraft?>(null)
        private set
    var command by mutableStateOf<ScheduleChange?>(null)
        private set
    var task by mutableStateOf<PhoneTask?>(null)
        private set
    var error by mutableStateOf<Int?>(null)
        private set
    var notice by mutableStateOf<Int?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set
    val dialog get() = runId != null || item != null || command != null || draft != null || task != null
    private var request: Job? = null
    private var expiry: Job? = null
    private var visible = false

    fun resume(initial: String?) {
        visible = true
        if (saving) return
        val run = initial ?: runId
        if (run != null) inspect(run)
        else if (draft == null) reload()
    }

    fun pause() {
        visible = false
        if (saving) return
        val previous = runId
        val editing = draft
        clear()
        runId = previous
        draft = editing
        tasks = null
        history = null
    }

    fun leave() {
        visible = false
        clear()
        section = RoutineSection.Agenda
        tasks = null
        history = null
        filters = RunFilters()
    }

    private fun clear() {
        request?.cancel()
        expiry?.cancel()
        loading = false
        runId = null
        review = null
        answer = null
        expired = false
        item = null
        draft = null
        command = null
        task = null
        notice = null
        error = null
    }

    fun dismiss() {
        if (!saving) clear()
    }

    private suspend fun api(): AutomationApi {
        if (!visible || keyguard.isDeviceLocked) throw RoomError(401)
        return access.api()
    }

    private fun read(block: suspend (AutomationApi) -> Unit) {
        request?.cancel()
        loading = true
        error = null
        request = viewModelScope.launch {
            try {
                block(api())
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                error = automationIssue(e)
                history = null
                tasks = null
            } finally {
                if (isActive) loading = false
            }
        }
    }

    fun select(value: RoutineSection, query: RunFilters = RunFilters()) {
        if (saving) return
        clear()
        filters = query
        section = value
        history = null
        tasks = null
        reload()
    }

    fun reload() {
        if (!visible || saving || loading || dialog) return
        when (section) {
            RoutineSection.Activity -> read { history = it.runs(filters) }
            RoutineSection.Tasks -> read { tasks = it.tasks() }
            else -> error = null
        }
    }

    fun inspect(id: String) {
        if (saving) return
        clear()
        runId = id
        val start = SystemClock.elapsedRealtime()
        read {
            val detail = it.review(id)
            if (detail.proof != null) {
                val ttl = Duration.between(Instant.parse(detail.server_time), Instant.parse(detail.expires_at)).toMillis()
                expiry = viewModelScope.launch {
                    delay((ttl - (SystemClock.elapsedRealtime() - start)).coerceIn(0, 90_000))
                    expired = true
                    answer = null
                }
            }
            review = detail
        }
    }

    fun choose(approved: Boolean?) {
        val current = review ?: return
        if (expired || saving || current.proof == null) return
        if (approved == true && current.blocked != null) return
        answer = approved
    }

    fun open(row: AgendaItem) {
        if (saving) return
        clear()
        item = row
    }

    fun task(value: PhoneTask) {
        if (saving) return
        clear()
        task = value
    }

    fun edit(value: ScheduleDraft?) {
        if (saving || loading) return
        draft = value
        command = null
        error = null
        notice = null
    }

    fun preview(value: ScheduleChange?) {
        if (!saving && !loading) command = value
    }

    fun forecast() {
        val current = draft ?: return
        if (loading || saving || !current.ready) return
        read {
            val due = it.forecast(current.cron.trim())
            command = ScheduleChange(if (current.item == null) "create" else "edit",
                current.id, current.item?.revision, current.name.trim(), current.cron.trim(), due, current.once)
        }
    }

    // Consume the local confirmation synchronously. A lost reply leaves only
    // a read path. Never put the ticket, private text or an action in saved state.
    private fun submit(changed: () -> Unit, block: suspend (AutomationApi) -> Unit) {
        if (!visible || saving || loading) return
        val selected = runId
        clear()
        runId = selected
        saving = true
        viewModelScope.launch {
            try {
                block(api())
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                error = automationIssue(e, write = true)
            } finally {
                saving = false
            }
            if (visible) {
                changed()
                if (selected == null && error == null) reload()
            } else clear()
        }
    }

    fun decide(changed: () -> Unit) {
        val current = review ?: return
        val approved = answer ?: return
        if (expired) return
        submit(changed) { review = it.decide(current, approved) }
    }

    fun change(changed: () -> Unit) {
        val current = command ?: return
        submit(changed) {
            val outcome = it.change(current)
            notice = when (current.action) {
                "delete" -> S.auto_deleted
                "run" -> statusLabel(outcome)
                else -> S.auto_saved
            }
        }
    }

    fun complete(done: Boolean, changed: () -> Unit) {
        val current = task ?: return
        submit(changed) { it.update(current, done) }
    }
}
