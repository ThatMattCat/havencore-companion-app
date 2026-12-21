package ai.havencore.companion.ui.today

import ai.havencore.companion.data.SettingsRepository
import ai.havencore.companion.net.TodayApi
import ai.havencore.companion.net.TodaySnapshot
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import ai.havencore.companion.pairing.PairingController
import ai.havencore.companion.pairing.httpsOrigin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant

/** An unavailable integration must neither delay Today nor erase a successful sibling. */
internal class HomeSource<T : Any>(
    private val scope: CoroutineScope,
    private val load: suspend () -> T?,
) {
    var value by mutableStateOf<T?>(null)
        private set
    var updated by mutableStateOf<Instant?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    var refreshing by mutableStateOf(false)
        private set
    private var request: Job? = null

    fun refresh() {
        if (request?.isActive == true) return
        refreshing = true
        request = scope.launch {
            val result = load()
            // Publish the value and its freshness in one composition.
            Snapshot.withMutableSnapshot {
                if (result != null) {
                    value = result
                    updated = Instant.now()
                }
                failed = result == null
                refreshing = false
            }
        }
    }

    fun pause() {
        request?.cancel()
        refreshing = false
    }
}

internal class Dashboard(
    val url: String, api: TodayApi, scope: CoroutineScope,
    private val privateCount: (suspend () -> Int?)?,
    val access: AutomationAccess?,
) {
    val today = HomeSource(scope) {
        if (access == null) {
            api.load(url, privateCount).takeUnless { it.unavailable }?.let { TodayFeed(it, url) }
        } else coroutineScope {
            val pending = async { privateCount?.invoke() }
            var issue: Int? = null
            val page = try {
                access.api().overview()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                issue = automationIssue(e)
                null
            }
            // Never fall back to LAN routes after a pairing or grant failure.
            TodayFeed(TodaySnapshot(page?.status, page?.items, page?.awaiting, page?.recent, null,
                Instant.now(), scoped = true, pendingCount = pending.await()), url, page, issue)
        }
    }
    val conversations = HomeSource(scope) { api.conversations(url) }
    // Probe media services only while System health is open.
    val services = mapOf(
        Destination.Speech to "tts", Destination.Transcribe to "stt",
        Destination.Image to "comfy", Destination.Vision to "vision",
    ).mapValues { (_, name) -> HomeSource(scope) { api.service(url, name) } }
    val health = HomeSource(scope) { api.health(url) }
    val devices = HomeSource(scope) { api.domains(url) }
    val tools = HomeSource(scope) { api.tools(url) }
    val events = HomeSource(scope) { if (access == null) api.sources(url) else emptyMap() }
    val sources = listOf(today, conversations, health, devices, tools, events)
}

internal class TodayViewModel(
    private val settings: SettingsRepository,
    api: TodayApi,
    pairing: PairingController,
) : ViewModel() {
    val dashboard = settings.configFlow.map { it.baseUrl }.distinctUntilChanged()
        .combine(pairing.state.filter { !it.busy }) { url, identity ->
            val origin = httpsOrigin(url)
            val id = identity.id
            // Only the legacy unpaired LAN flow reads suggestion text on Home.
            val legacy = url.startsWith("http://", ignoreCase = true) && id == null && !identity.unreadable
            val count: suspend () -> Int? = {
                if (origin == null || origin != identity.origin || id == null) null
                else try {
                    withContext(Dispatchers.IO) { pairing.memory(origin, id).count() }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    null
                }
            }
            val access = if (origin != null && origin == identity.origin && id != null)
                AutomationAccess(origin, id, pairing, settings) else null
            Dashboard(url, api, viewModelScope, if (legacy) null else count, access)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val pins = settings.homePinsFlow.map { names ->
        names.mapNotNull { name -> Destination.entries.find { it.name == name && it.pinnable } }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun editPin(url: String, destination: Destination, first: Boolean) {
        viewModelScope.launch {
            settings.editHomePins(url) { list ->
                val id = destination.name
                when {
                    first -> listOf(id) + (list - id)
                    id in list -> list - id
                    else -> list + id
                }
            }
        }
    }

    suspend fun prepareNewChat() = settings.setLastSessionId(null)
}
