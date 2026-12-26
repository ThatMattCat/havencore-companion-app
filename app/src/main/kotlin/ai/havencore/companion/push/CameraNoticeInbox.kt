package ai.havencore.companion.push

import ai.havencore.companion.HavenCoreApp
import ai.havencore.companion.data.SettingsRepository
import ai.havencore.companion.pairing.CameraNotice
import ai.havencore.companion.pairing.EventError
import ai.havencore.companion.pairing.NoticeLedger
import ai.havencore.companion.pairing.NoticeMark
import ai.havencore.companion.pairing.Pairing
import ai.havencore.companion.pairing.PairingApi
import ai.havencore.companion.pairing.PairingController
import ai.havencore.companion.pairing.PairingStore
import ai.havencore.companion.pairing.noticeId
import ai.havencore.companion.pairing.noticeTag
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

/** What the server last said about this phone's camera notifications. */
internal enum class NoticeAccess { Unknown, Granted, NotGranted, Revoked, Unsupported }

/** [push] is whether the server accepted the hint destination, or null before it said. */
internal data class NoticeStatus(val access: NoticeAccess = NoticeAccess.Unknown, val push: Boolean? = null)

/** Camera notifications for one personal phone.
 *
 * A `camera_hint` carries an id and nothing else. Everything shown comes from the paired
 * server, where the owner's permission is checked for every request. Registration doubles as
 * the catch-up: it returns what the phone has not seen, so a hint that never arrived loses
 * nothing. Only ids, times, visit hashes and level numbers are kept, in [ledger]. */
internal class CameraNoticeInbox(
    private val store: PairingStore,
    private val controller: PairingController,
    private val settings: SettingsRepository,
    private val notifier: CameraNotifier,
    private val ledger: NoticeLedger,
    private val api: PairingApi = PairingApi(),
    private val personal: () -> Boolean = { true },
    /** Asks the system to call [retrySeen] once there is a network. */
    private val later: () -> Unit = {},
) {
    private val mutex = Mutex()
    private val scope = CoroutineScope(Dispatchers.IO)
    private val queued = AtomicBoolean()
    private val current = MutableStateFlow(NoticeStatus())
    val status = current.asStateFlow()

    /** Set by a refusal. Hints are ignored until the app is next opened. */
    @Volatile private var stopped = false

    private data class Watch(val pairing: String?, val on: Boolean, val endpoint: String?, val wall: Boolean)

    /** Registers again at the moments the reminder endpoint is registered or changes, withdraws
     * when this phone's switch goes off, and clears everything when the pairing ends. */
    fun observe(appScope: CoroutineScope) {
        controller.leaving = ::leave
        appScope.launch {
            combine(controller.state.filterNot { it.busy }, settings.pushEndpointFlow, settings.pushEnabledFlow,
                settings.wallDisplayEnabledFlow, settings.cameraNotifyFlow) { pairing, endpoint, push, wall, on ->
                // Without a pairing nothing else matters, so nothing else starts the clearing again.
                if (pairing.id == null || pairing.unreadable) Watch(null, false, null, wall)
                else Watch(pairing.id, on, endpoint.takeIf { push }, wall)
            }.distinctUntilChanged().collect {
                when {
                    it.wall || !personal() -> notifier.cancelAll()
                    it.pairing == null -> forget()
                    !it.on -> withdraw()
                    else -> sync()
                }
            }
        }
    }

    /** App start, coming to the foreground, or with [network] the connection returning. */
    fun refresh(network: Boolean = false) {
        if (network && stopped) return
        if (queued.compareAndSet(false, true)) scope.launch {
            queued.set(false)
            sync()
        }
    }

    private suspend fun active(): Pairing? {
        if (!personal() || settings.wallDisplayEnabled() || !settings.cameraNotifyFlow.first()) return null
        return runCatching { store.read() }.getOrNull()
    }

    private suspend fun still(saved: Pairing) = active()?.let { it.id == saved.id && it.credential == saved.credential } == true

    /** The sign-out on this phone: tell the server to send no more hints while it still listens. */
    private fun leave(pairing: Pairing) {
        runCatching { api.notices(pairing).withdraw() }
    }

    /** The pairing is gone. Nothing of it stays posted or on disk. */
    private suspend fun forget() = mutex.withLock {
        notifier.cancelAll()
        ledger.clear()
        stopped = false
        current.value = NoticeStatus()
    }

    /** This phone's own switch went off: stop the hints and take down what is posted. */
    private suspend fun withdraw() = mutex.withLock {
        notifier.cancelAll()
        withContext(Dispatchers.IO) {
            val saved = runCatching { store.read() }.getOrNull() ?: return@withContext
            if (personal() && !settings.wallDisplayEnabled()) leave(saved)
        }
    }

    /** Registers the hint destination and posts what this phone has not seen yet. */
    suspend fun sync() = mutex.withLock {
        withContext(Dispatchers.IO) {
            val saved = active() ?: return@withContext
            try {
                catchUp(saved)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                refused(e)
            }
        }
    }

    private suspend fun catchUp(saved: Pairing) {
        ledger.open(saved.id)
        val notices = api.notices(saved)
        runCatching { send(saved) }
        val endpoint = settings.pushEndpointFlow.first().takeIf { settings.pushEnabledFlow.first() }
        val answer = notices.register(endpoint)
        if (!still(saved)) return
        stopped = false
        current.value = NoticeStatus(NoticeAccess.Granted, answer.push)
        ledger.prune(Instant.now().epochSecond)
        // The list is what this phone may still show. Anything else that is posted was deleted,
        // is on a camera that was withdrawn, has expired or was seen.
        val unseen = answer.notices.filterNot { it.seen }.map { it.id }.toSet()
        notifier.posted().filter { it.id !in unseen }.forEach { notifier.cancel(it.tag) }
        deliver(saved, answer.notices)
    }

    /** A hint named this notification. A repeated hint, an unknown id and a hint while the
     * phone is switched off, unpaired or refused all do nothing. */
    suspend fun hint(id: String?) = mutex.withLock {
        withContext(Dispatchers.IO) {
            val wanted = runCatching { noticeId(requireNotNull(id)) }.getOrNull() ?: return@withContext
            val saved = active() ?: return@withContext
            if (stopped) return@withContext
            ledger.open(saved.id)
            if (ledger.known(wanted)) return@withContext
            try {
                val notice = try {
                    api.notices(saved).one(wanted)
                } catch (e: EventError) {
                    if (e.status != 404) throw e
                    // The event was deleted or its camera withdrawn. Ask what is left, which
                    // also takes down a posted notification that is no longer listed.
                    return@withContext catchUp(saved)
                }
                if (still(saved)) deliver(saved, listOf(notice))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                refused(e)
            }
        }
    }

    private fun refused(e: Exception) {
        val status = (e as? EventError)?.status ?: return // Offline. The next catch-up has it.
        when (status) {
            401 -> {
                notifier.cancelAll()
                ledger.clear()
                stopped = true
                current.value = NoticeStatus(NoticeAccess.Revoked)
            }
            403 -> {
                notifier.cancelAll()
                stopped = true
                current.value = NoticeStatus(NoticeAccess.NotGranted)
            }
            // A server from before these routes.
            404, 405, 501 -> {
                stopped = true
                current.value = NoticeStatus(NoticeAccess.Unsupported)
            }
        }
    }

    private fun mark(notice: CameraNotice, tag: String, alerted: Boolean = false) =
        ledger.mark(notice.id, NoticeMark(notice.createdAt.epochSecond, notice.expiresAt.epochSecond, tag, notice.rank, alerted))

    private suspend fun deliver(saved: Pairing, notices: List<CameraNotice>) {
        val now = Instant.now()
        val fresh = notices.filter { !it.seen && !ledger.known(it.id) }.sortedBy { it.createdAt }
        val tags = fresh.associateWith { noticeTag(saved.id, it.visit) }
        // Too late to alert for. It stays in the list in the app.
        val (live, late) = fresh.partition { it.expiresAt.isAfter(now) }
        late.forEach { mark(it, tags.getValue(it)) }
        // Of several notifications of one visit only the newest is shown.
        val newest = live.groupBy(tags::getValue).mapValues { it.value.last() }
        fun rises(notice: CameraNotice) = notice.rank > ledger.alerted(tags.getValue(notice))
        // A catch-up can bring many at once. One sound for all of them: the gravest, then the newest.
        val loud = newest.values.filter(::rises).maxWithOrNull(compareBy<CameraNotice> { it.rank }.thenBy { it.createdAt })
        for (notice in live) {
            val tag = tags.getValue(notice)
            val shown = ledger.newest(tag)
            if (newest.getValue(tag) !== notice || (shown != null && shown > notice.createdAt.epochSecond)) {
                // An older notification of a visit that already shows a newer one.
                mark(notice, tag)
                continue
            }
            // Android would not show it now. It is tried again while it may still alert.
            if (!notifier.ready(notice.level)) continue
            val picture = withTimeoutOrNull(6_000) { api.notices(saved).picture(notice) }
            if (!still(saved)) return
            val alert = notice === loud && rises(notice)
            if (notifier.post(notice, tag, picture, alert, settings.cameraNotifyLockFlow.first())) mark(notice, tag, alert)
        }
    }

    /** Sends the seen marks that wait. Marks the server can never take are dropped. */
    private fun send(saved: Pairing) {
        val waiting = ledger.unsent()
        for (ids in waiting.chunked(100)) {
            try {
                api.notices(saved).seen(ids)
            } catch (e: EventError) {
                if (e.status !in setOf(401, 403, 404, 422)) throw e
            }
            ledger.sent(ids)
        }
    }

    /** A hint arrived while the app may not be running. The work outlives the broadcast. */
    fun onHint(id: String?): Job = scope.launch { hint(id) }

    private fun queue(ids: List<String>): Boolean {
        val wanted = ids.mapNotNull { runCatching { noticeId(it) }.getOrNull() }
        val saved = runCatching { store.read() }.getOrNull()
        if (wanted.isEmpty() || saved == null || !personal()) return false
        ledger.open(saved.id)
        // The notification shown replaced the earlier ones of its visit. They are seen with it.
        wanted.flatMap(ledger::visit).distinct().forEach { id ->
            ledger.queue(id)
            notifier.cancelNotice(id)
        }
        return true
    }

    /** These were opened in the app. The marks are kept until the server has them. */
    fun seen(ids: List<String>) {
        scope.launch { if (queue(ids) && retrySeen()) later() }
    }

    /** One was swiped away. The mark is on disk before this returns, and a job sends it. */
    fun dismissed(id: String) {
        if (queue(listOf(id))) later()
    }

    /** True when the marks still wait for a network. */
    suspend fun retrySeen(): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            val saved = runCatching { store.read() }.getOrNull() ?: return@withContext false
            if (!personal() || settings.wallDisplayEnabled()) return@withContext false
            ledger.open(saved.id)
            try {
                send(saved)
                false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                true
            }
        }
    }
}

private const val SeenJob = 71_041

/** Queues the persisted job that sends waiting seen marks when there is a network. */
internal fun scheduleSeen(context: Context) {
    val job = JobInfo.Builder(SeenJob, ComponentName(context, CameraSeenService::class.java))
        .setPersisted(true).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build()
    try {
        context.getSystemService(JobScheduler::class.java).schedule(job)
    } catch (_: IllegalStateException) {
        // The system's job limit. The next catch-up sends the marks.
    }
}

/** A camera notification was swiped away. Only its id crosses the process boundary. */
class CameraNoticeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = (context.applicationContext as HavenCoreApp).container
        if (app.display.active.value) return
        val id = intent.getStringExtra(CameraNotifier.EXTRA_NOTICE) ?: return
        app.cameraNotices.dismissed(id)
    }
}

class CameraSeenService : JobService() {
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val inbox = (application as HavenCoreApp).container.cameraNotices
        running = CoroutineScope(Dispatchers.Main).launch {
            val retry = inbox.retrySeen()
            running = null
            jobFinished(params, retry)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true
    }
}
