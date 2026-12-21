package ai.havencore.companion.ui.today

import ai.havencore.companion.HavenCoreApp
import ai.havencore.companion.R.string as S
import ai.havencore.companion.net.StudioHttpError
import ai.havencore.companion.net.SystemHealth
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.studio.CheckServices
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import android.app.Activity
import android.app.KeyguardManager
import android.view.WindowManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.time.Instant

internal class Operation<T>(val result: T? = null, val issue: Int? = null, val updated: Instant? = null)

/** A single foreground read. Never retain device labels or activity in Home,
 * saved state, disk cache or a transition's outgoing composition. */
@Composable
internal fun <T> operation(url: String, refresh: Int, read: suspend OperationsApi.() -> T): Operation<T> {
    val activity = LocalContext.current as Activity
    val app = (activity.application as HavenCoreApp).container
    val lock = activity.getSystemService(KeyguardManager::class.java)
    val pairing by app.pairing.state.collectAsStateWithLifecycle()
    val origin = httpsOrigin(url)
    val id = pairing.id
    if (pairing.busy) return Operation()
    if (id == null || origin == null || pairing.origin != origin) return Operation(issue = S.ops_pair)

    DisposableEffect(activity) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val window = activity.window
        val secure = window.attributes.flags and flag != 0
        window.addFlags(flag)
        onDispose { if (!secure) window.clearFlags(flag) }
    }
    val scope = rememberCoroutineScope()
    var state by remember(origin, id, refresh) { mutableStateOf(Operation<T>()) }
    LifecycleResumeEffect(origin, id, refresh) {
        val job = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    if (lock.isDeviceLocked || lock.isKeyguardLocked || app.settings.wallDisplayEnabledFlow.first() ||
                        httpsOrigin(app.settings.configFlow.first().baseUrl) != origin) return@withContext null
                    app.pairing.operations(origin, id).read()
                }
                if (result == null || lock.isDeviceLocked || lock.isKeyguardLocked) {
                    state = Operation(issue = S.ops_locked)
                    return@launch
                }
                state = Operation(result, updated = Instant.now())
                delay(120_000)
                state = Operation(issue = S.ops_expired)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                state = Operation(issue = when ((e as? StudioHttpError)?.code ?: (e as? RoomError)?.status) {
                    401 -> S.room_revoked
                    403 -> S.ops_denied
                    404 -> S.ops_upgrade
                    else -> S.ops_offline
                })
            }
        }
        onPauseOrDispose {
            job.cancel()
            state = Operation()
        }
    }
    return state
}

@Composable
internal fun OperationNotice(issue: Int?, settings: () -> Unit, retry: () -> Unit) {
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    when (issue) {
        null -> Banner(BannerSeverity.Progress, label(S.home_loading), live)
        S.ops_pair, S.room_revoked -> Banner(BannerSeverity.Info, label(issue), live, Icons.Rounded.Lock,
            label(S.today_settings), settings)
        else -> Banner(BannerSeverity.Warning, label(issue), live, actionLabel = label(S.home_retry), onAction = retry)
    }
}

@Composable
internal fun SystemHealthPage(data: Dashboard, open: (Destination) -> Unit, settings: () -> Unit) {
    var revision by remember { mutableIntStateOf(0) }
    val provider = operation(data.url, revision) { provider() }
    val source = data.health
    val services = data.services
    CheckServices(*services.values.toTypedArray())
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = Space.lg)) {
        SourceHeader(source, S.home_system) {
            revision++
            source.refresh()
            services.values.forEach { it.refresh() }
        }
        source.value?.let { health ->
            val healthy = label(S.home_online)
            val unavailable = label(S.home_failed)
            Fact(label(S.home_agent, health.agent.name), if (health.agent.healthy) healthy else unavailable)
            health.agent.sessions?.takeIf { it.max_size > 0 }?.let {
                Fact(label(S.ops_sessions), label(S.ops_capacity, it.active_sessions, it.max_size))
            }
            Fact(label(S.home_database), label(if (health.database.connected) S.home_connected else S.home_disconnected))
            val probe = health.llm
            Fact(label(S.ops_probe), if (probe?.healthy == true)
                (listOf(healthy) + probe.models?.data.orEmpty().map { it.id }).joinToString("\n")
                else label(when (probe?.reason) {
                    "connection" -> S.ops_connection
                    "timeout" -> S.ops_timeout
                    "rejected" -> S.ops_rejected
                    else -> S.home_failed
                }))
        }
        val active = provider.result
        if (active == null) {
            Spacer(Modifier.height(Space.sm))
            OperationNotice(provider.issue, settings) { revision++ }
        } else {
            Fact(label(S.ops_provider), listOfNotNull(active.provider, active.model).joinToString("\n"))
            active.since?.let { Fact(label(S.ops_since), localTime(it.asInstant())) }
        }
        DestinationLink(Destination.Metrics, open, label(S.ops_preview))
        source.value?.let { health ->
            SectionTitle(S.home_mcp, Modifier.padding(top = Space.md))
            val mcp = health.mcp
            if (mcp?.connected == null) Text(label(S.home_failed)) else {
                Text(label(S.home_servers, mcp.connected.size, mcp.unavailable.size),
                    style = MaterialTheme.typography.bodyMedium)
                mcp.unavailable.sorted().forEach { Fact(it, serverState(mcp, it)) }
                mcp.connected.sorted().forEach { name ->
                    Fact(name, listOfNotNull(label(S.home_connected), mcp.counts[name]?.let { toolCount(it) })
                        .joinToString("\n"))
                }
            }
        }
        DestinationLink(Destination.Tools, open)
        SectionTitle(S.ops_services, Modifier.padding(top = Space.md))
        services.forEach { (destination, source) ->
            DestinationLink(destination, open, label(when {
                source.refreshing -> S.studio_checking
                source.failed || source.value?.status !in listOf("healthy", "ok") -> S.home_failed
                destination == Destination.Image && source.value?.job_grants != true -> S.ops_legacy
                else -> S.home_online
            }))
        }
    }
}

@Composable
internal fun serverState(mcp: SystemHealth.Servers, name: String) = label(when {
    name in mcp.reconnecting -> S.ops_reconnecting
    mcp.failedToStart(name) -> S.ops_start_failed
    else -> S.home_disconnected
})
