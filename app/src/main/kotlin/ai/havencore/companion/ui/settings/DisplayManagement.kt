package ai.havencore.companion.ui.settings

import ai.havencore.companion.R.string as S
import ai.havencore.companion.net.StudioHttpError
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.kiosk.BrightnessSlider
import ai.havencore.companion.ui.kiosk.ClockChoices
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val action = Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)

@Composable
internal fun DisplayManagementButton(controller: PairingController, origin: String, id: String) {
    var open by rememberSaveable(origin, id) { mutableStateOf(false) }
    HavenOutlinedButton({ open = true }, action) {
        Icon(Icons.Rounded.TabletAndroid, null)
        Spacer(Modifier.width(Space.sm))
        Text(label(S.remote_title))
    }
    if (open) Dialog({ open = false }, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false, securePolicy = SecureFlagPolicy.SecureOn,
    )) {
        DisplayManagement(controller, origin, id) { open = false }
    }
}

private val draftSaver = Saver<DisplayEdit?, String>(
    save = { edit -> edit?.let { Json.encodeToString(it) } },
    restore = { Json.decodeFromString<DisplayEdit>(it) },
)

@Composable
internal fun DisplayManagement(controller: PairingController, origin: String, id: String, close: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    // Hold only an unsent appearance draft across recreation. Never restore
    // health or enable edits until a fresh read confirms the same revision.
    var unsent by rememberSaveable(stateSaver = draftSaver) { mutableStateOf<DisplayEdit?>(null) }
    var rows by remember { mutableStateOf<List<ManagedDisplay>?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }
    var outcome by remember { mutableStateOf<Int?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var resumed by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(controller, origin, id) {
        resumed = true
        refresh++
        onPauseOrDispose {
            resumed = false
            outcome = null
            rows = null
            sending?.cancel()
        }
    }
    LaunchedEffect(resumed, refresh, sending) {
        if (!resumed || sending != null) return@LaunchedEffect
        while (isActive) {
            try {
                val latest = withContext(Dispatchers.IO) { controller.managedDisplays(origin, id) }
                ensureActive()
                if (!resumed || sending != null) return@LaunchedEffect
                val current = latest.firstOrNull { it.grant_id == selected }
                val previous = rows?.firstOrNull { it.grant_id == selected }
                val pending = previous?.pending
                if (current == null) {
                    selected = null
                    outcome = null
                } else if (pending != null && current.pending == null) {
                    outcome = if (pending == current.reported) S.remote_saved else S.remote_expired
                } else if (previous != null && current.revision != previous.revision) {
                    outcome = if (unsent != null) S.remote_conflict else null
                }
                if (current?.pending != null || current?.revision != unsent?.revision) unsent = null
                rows = latest
                error = null
            } catch (e: Exception) {
                ensureActive()
                outcome = null
                rows = null
                error = if ((e as? StudioHttpError)?.code in listOf(401, 403) || e is RoomError)
                    S.remote_access else S.remote_retry
            }
            delay(15_000)
        }
    }
    fun back() {
        if (selected == null) close() else {
            // A send may already have reached the server. Reload the list
            // instead of carrying its pending state into the next editor.
            sending?.cancel()
            selected = null
            unsent = null
            outcome = null
        }
    }
    fun reload() {
        error = null
        refresh++
    }
    BackHandler { back() }
    CompanionScreen(label(S.remote_title), ::back, subtitle = origin, actions = {
        IconButton(::reload, enabled = sending == null && rows != null) {
            Icon(Icons.Rounded.Refresh, label(S.remote_refresh))
        }
    }) {
        val list = rows
        val target = list?.firstOrNull { it.grant_id == selected }
        when {
            error != null -> ErrorState(label(S.remote_load_error), label(checkNotNull(error)), ::reload)
            list == null -> LoadingState()
            list.isEmpty() -> EmptyState(Icons.Rounded.TabletAndroid, label(S.remote_none), label(S.remote_grant))
            target == null -> DisplayList(list) { selected = it.grant_id }
            else -> key(target.grant_id) {
                val matching = unsent?.takeIf { it.grant_id == target.grant_id &&
                    it.assignment == target.assignment && it.revision == target.revision }
                DisplayEditor(target, sending != null, outcome, matching?.settings, change = { appearance ->
                    outcome = null
                    unsent = DisplayEdit(target.assignment, target.grant_id, target.revision, appearance)
                }) { settings ->
                    if (sending != null || !resumed) return@DisplayEditor
                    outcome = null
                    sending = scope.launch {
                        try {
                            withContext(Dispatchers.IO) { controller.configureDisplay(origin, id, target, settings) }
                            ensureActive()
                            unsent = null
                            rows = list.map { if (it == target) it.copy(pending = settings) else it }
                        } catch (e: Exception) {
                            ensureActive()
                            if (selected == target.grant_id) {
                                outcome = if ((e as? StudioHttpError)?.code == 409) S.remote_conflict else S.remote_failed
                            }
                        } finally {
                            sending = null
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DisplayList(displays: List<ManagedDisplay>, choose: (ManagedDisplay) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.verticalScroll(rememberScrollState()).padding(Space.lg),
        verticalArrangement = Arrangement.spacedBy(Space.md)) {
        Text(label(S.remote_scope), color = colors.secondary, style = MaterialTheme.typography.bodyMedium)
        displays.forEach { display ->
            Surface({ choose(display) }, action, shape = MaterialTheme.shapes.large) {
                Row(Modifier.padding(Space.lg), horizontalArrangement = Arrangement.spacedBy(Space.md),
                    verticalAlignment = Alignment.CenterVertically) {
                    AccentDisc(Icons.Rounded.TabletAndroid, colors.secondaryContainer, colors.onSecondaryContainer)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                        Health(display)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = colors.secondary)
                }
            }
        }
    }
}

@Composable
private fun Health(display: ManagedDisplay) {
    val type = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    Text(display.label, style = type.titleLarge, modifier = Modifier.semantics { heading() })
    Text(label(S.remote_area, display.area_id, display.pairing_id.takeLast(8)), style = type.bodyMedium,
        color = colors.secondary)
    val status = when {
        display.online -> S.remote_online
        display.reported == null -> S.remote_off
        else -> S.remote_stale
    }
    StatusPill(label(status),
        if (display.online) colors.primaryContainer else colors.secondaryContainer,
        if (display.online) colors.onPrimaryContainer else colors.onSecondaryContainer)
    display.last_contact?.let { contact ->
        val time = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT, FormatStyle.MEDIUM).withZone(ZoneId.systemDefault())
        val power = label(when (display.charging) {
            true -> if (display.battery == 100) S.remote_full else S.remote_charging
            false -> S.remote_battery
            null -> S.remote_unknown
        })
        Text(display.battery?.let { label(S.remote_level, it, power) } ?: power, style = type.bodyMedium)
        Text(label(S.remote_seen, time.format(Instant.parse(contact))), style = type.bodySmall, color = colors.secondary)
    }
}

@Composable
private fun DisplayEditor(
    display: ManagedDisplay, sending: Boolean, outcome: Int?, unsent: Appearance?,
    change: (Appearance) -> Unit, send: (Appearance) -> Unit,
) {
    val type = MaterialTheme.typography
    val reported = display.reported
    val colors = MaterialTheme.colorScheme
    Column(Modifier.verticalScroll(rememberScrollState()).padding(Space.lg),
        verticalArrangement = Arrangement.spacedBy(Space.md)) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) { Health(display) }
        when {
            reported == null -> Banner(BannerSeverity.Info, label(S.remote_setup))
            !display.online -> Banner(BannerSeverity.Warning, label(S.remote_recover))
            display.charging == false -> Banner(BannerSeverity.Info, label(S.remote_charge_hint))
        }
        if (reported == null) return@Column
        val pending = display.pending
        if (pending != null || !display.online || sending) {
            if (sending) Banner(BannerSeverity.Progress, label(S.remote_send))
            if (pending != null) {
                Banner(BannerSeverity.Info, label(S.remote_pending))
                Summary(S.remote_requested, pending)
            }
            Summary(S.remote_report, reported)
            return@Column
        }
        outcome?.let {
            Banner(if (it == S.remote_saved) BannerSeverity.Info else BannerSeverity.Warning, label(it))
        }
        val draft = unsent ?: reported
        HorizontalDivider()
        Text(label(S.remote_brightness), style = type.titleLarge, modifier = Modifier.semantics { heading() })
        Level(S.display_day, draft.day_level) { change(draft.copy(day_level = it)) }
        Level(S.display_after_dark, draft.night_level) { change(draft.copy(night_level = it)) }
        Text(label(S.remote_clock), style = type.titleLarge, modifier = Modifier.semantics { heading() })
        ClockChoices(draft.applyTo(DisplayPreferences())) { change(it.appearance()) }
        Text(label(S.remote_local), style = type.bodySmall, color = colors.secondary)
        HavenButton({ send(draft) }, action, enabled = draft != reported, shape = MaterialTheme.shapes.large) {
            Text(label(S.remote_apply, display.label), textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun Level(title: Int, level: Int, set: (Int) -> Unit) {
    Column {
        Row {
            Text(label(title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(label(S.display_percent, level), color = MaterialTheme.colorScheme.primary)
        }
        BrightnessSlider(label(title), level, set)
    }
}

@Composable
private fun Summary(title: Int, appearance: Appearance) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        Text(label(title), style = MaterialTheme.typography.titleMedium)
        val delay = if (appearance.idle_minutes == 0) label(S.display_never)
            else label(S.display_minutes, appearance.idle_minutes)
        Text(label(S.remote_summary, appearance.day_level, appearance.night_level, delay,
            label(if (appearance.hills) S.display_hills else S.display_plain)))
    }
}
