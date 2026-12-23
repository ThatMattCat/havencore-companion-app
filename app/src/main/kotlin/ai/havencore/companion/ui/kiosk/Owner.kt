package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.AppContainer
import ai.havencore.companion.audio.ClipPlayer
import ai.havencore.companion.audio.LocalClip
import ai.havencore.companion.HavenCoreApp
import ai.havencore.companion.R.string as S
import ai.havencore.companion.data.SettingsRepository
import ai.havencore.companion.pairing.AlertKind
import ai.havencore.companion.pairing.Dashboard
import ai.havencore.companion.pairing.DisplayPreferences
import ai.havencore.companion.pairing.DisplayStore
import ai.havencore.companion.pairing.doorbellSource
import ai.havencore.companion.pairing.httpsOrigin
import ai.havencore.companion.pairing.motionSource
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.settings.SettingsCard
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import ai.havencore.companion.wakeword.WakeWordAutostart
import android.Manifest
import android.content.Context
import android.view.Window
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val action = Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)

@Composable
internal fun WallReview(container: AppContainer) {
    val scope = rememberCoroutineScope()
    CompanionScreen(label(S.display_legacy), null) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(Space.lg),
            verticalArrangement = Arrangement.spacedBy(Space.lg)) {
            Text(label(S.display_legacy_body))
            DisplaySetupCard()
            HavenOutlinedButton({
                scope.launch {
                    container.settings.setWallDisplayEnabled(true)
                    WakeWordAutostart.maybeStart(container.appContext)
                }
            }, action) { Text(label(S.display_resume)) }
        }
    }
}

@Composable
internal fun DisplaySetupCard() {
    val app = LocalContext.current.applicationContext as? HavenCoreApp ?: return
    var setup by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { setup = false }
    SettingsCard(Icons.Rounded.TabletAndroid, label(S.display_name), label(S.display_summary)) {
        HavenButton({ setup = true }, action) { Text(label(S.display_start)) }
    }
    if (setup) {
        val scope = rememberCoroutineScope()
        var pin by remember { mutableStateOf("") }
        var repeat by remember { mutableStateOf("") }
        var error by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!busy) setup = false },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            title = { Text(label(S.display_create)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.md)) {
                    Text(label(S.display_protect))
                    Pin(pin) { pin = it }
                    Pin(repeat, S.display_repeat) { repeat = it }
                    if (repeat.length == 6 && pin != repeat) Banner(BannerSeverity.Error, label(S.display_match))
                    if (error) Banner(BannerSeverity.Error, label(S.display_storage))
                }
            },
            confirmButton = {
                HavenButton({
                    busy = true
                    scope.launch {
                        error = withContext(Dispatchers.IO) { runCatching { app.container.display.create(pin) }.isFailure }
                        busy = false
                    }
                }, enabled = !busy && pin.length == 6 && pin == repeat) { Text(label(S.display_lock)) }
            },
            dismissButton = { TextButton({ setup = false }, enabled = !busy) { Text(label(S.pair_cancel)) } },
        )
    }
}

@Composable
private fun Pin(value: String, title: Int = S.display_pin, change: (String) -> Unit) {
    OutlinedTextField(value, { change(it.filter { c -> c in '0'..'9' }.take(6)) }, Modifier.fillMaxWidth(),
        singleLine = true, label = { Text(label(title)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        visualTransformation = PasswordVisualTransformation())
}

private enum class Panel { Dashboard, Pin, Settings, Exit }

@Composable
internal fun KioskScreen(
    controller: DisplayController,
    settings: SettingsRepository,
    window: Window,
    turnActive: Boolean = false,
    speech: ((String, Boolean) -> RoomSpeech)? = null,
    player: (Context) -> ClipPlayer = ::LocalClip,
    listen: suspend (Context) -> Unit = ::awaitSelene,
) {
    val display = remember(window) { KioskWindow(window) }
    var panel by remember { mutableStateOf(Panel.Dashboard) }
    val state = controller.state
    val options = state.preferences
    val now = display.now
    var idleAssignment by remember { mutableStateOf<String?>(null) }
    LifecycleResumeEffect(controller, display) {
        display.resume()
        controller.resume(display)
        onPauseOrDispose {
            display.pause()
            panel = Panel.Dashboard
            idleAssignment = null
            controller.pause(display)
        }
    }

    // Suspend the deadline through a gesture or interaction. A poll or clock tick
    // never extends it. Owner panels always relock, even with automatic idle off.
    var held by remember { mutableStateOf(false) }
    var input by remember { mutableIntStateOf(0) }
    val room = state.room
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    val dashboard = display.resumed && room != null && panel == Panel.Dashboard && !turnActive
    val voice = if (dashboard && options.voice && state.origin != null) {
        remember(room?.pairing_id, room?.assignment, room?.revision, room?.voice_chat, state.order,
            state.origin, options.avatar, options.handsFree, options.followUp, options.keepListening, options.onlineAnswers) {
            RoomVoice(context, scope, { controller.state }, controller::converse) {
                speech?.invoke(state.origin, options.avatar) ?: AndroidRoomSpeech(context, state.origin, options.avatar)
            }
        }.also { session ->
            LifecycleResumeEffect(session) { onPauseOrDispose { session.stop() } }
        }
    } else null
    val turn = voice?.turn
    // A spoken answer can finish alongside the doorbell. Stop the clip receiver first.
    val alerts = if (dashboard && !editing) rememberRoomAlerts(controller, now) else null
    val first = alerts?.events?.firstOrNull()
    val urgent = first != null && first.kind != AlertKind.Reminder
    val session = controller.session
    val receiver = if (room != null && dashboard && turn == null && !urgent) key(session) {
        rememberRoomReceiver(room.pairing_id, room.assignment, options.audio, player) {
            check(controller.session === session)
            controller.receiver(room.pairing_id, room.assignment)
        }
    } else null
    val busy = turn != null || editing || receiver?.active == true || turnActive || state.pending != null || controller.claiming
    val canSleep = display.resumed && state.layoutId != null && !busy
    val alert = first?.takeIf { urgent || !busy }
    if (urgent && turn != null) {
        SideEffect { voice.interruptForAlert(first.kind == AlertKind.Doorbell) }
    }
    val idle = alert == null && canSleep && idleAssignment == state.layoutId && panel == Panel.Dashboard
    fun lock() { panel = Panel.Dashboard }
    LaunchedEffect(state.connection) {
        if (state.connection == Connection.Revoked || state.connection == Connection.Locked) lock()
    }
    fun wake() { idleAssignment = null }
    fun ask() {
        if (panel != Panel.Dashboard || !display.resumed || alert != null || editing || voice == null) return
        wake()
        controller.cameraAudio.audible?.let(controller.cameraAudio::mute)
        receiver?.stop()
        voice.start()
    }
    val handsFree = voice != null && options.handsFree
    // ON_RESUME can reach the old listener before Compose disposes it.
    // Only a room loaded in this foreground session may open the mic.
    val failed = key(session, room?.pairing_id, room?.assignment, room?.revision, handsFree) {
        // A camera speaker can play the wake phrase. Also reject a detection
        // that was already in flight when the user unmuted the view.
        val canListen = dashboard && alert == null && !busy && controller.cameraAudio.audible == null
        wakeFailed(canListen && (handsFree || idle && options.wakeWord), {
            if (controller.session !== session || controller.state.room?.assignment != room?.assignment ||
                controller.state.room?.revision != room?.revision) {
                throw kotlinx.coroutines.CancellationException("Waiting for room access")
            }
            listen(it)
        }) {
            if (panel == Panel.Dashboard && receiver?.active != true && !editing &&
                voice?.turn == null && controller.cameraAudio.audible == null) {
                if (handsFree) ask() else wake()
            }
        }
    }
    val lastInput = input
    LaunchedEffect(display.resumed, state.layoutId, panel, options.idleMinutes, busy, idle, lastInput, held, alert) {
        // The alert temporarily borrows the screen. Retain the clock underneath.
        if (alert != null) return@LaunchedEffect
        if (!canSleep || idleAssignment != state.layoutId) wake()
        if (display.resumed && !busy && !idle && !held) {
            val minutes = if (panel == Panel.Dashboard) options.idleMinutes else 5
            if (minutes > 0 && (canSleep || panel != Panel.Dashboard)) {
                delay(minutes * 60_000L)
                // A touch can arrive in the same frame as the timeout.
                if (input == lastInput && !held) {
                    lock()
                    if (canSleep && options.idleMinutes > 0) idleAssignment = state.layoutId
                }
            }
        }
    }
    SideEffect {
        display.applyBrightness(if (state.layoutId == null) null else options.brightness(now.hour, idle))
    }
    BackHandler {
        when {
            alert != null -> alerts.dismiss(alert)
            turn != null -> voice.stop()
            idle -> wake()
            panel == Panel.Dashboard -> panel = Panel.Pin
            else -> lock()
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val positions = key(room?.assignment, room?.revision) { rememberSaveableStateHolder() }
    if (idle) {
        Screensaver(state, now, failed, ::wake)
        return
    }
    Box(Modifier.fillMaxSize().onPreviewKeyEvent {
        input++
        false
    }.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            held = true
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                } while (event.changes.any { it.pressed })
            } finally {
                held = false
                input++
            }
        }
    }) {
        if (alert != null) key(alerts, alert) {
            val speaking = turn?.takeIf { it.step == VoiceStep.Speaking && alert.kind == AlertKind.Doorbell }
            AlertPanel(checkNotNull(room).room, alert, alerts.events.size - 1,
                camera = alert.camera && if (alert.kind == AlertKind.Camera) room.camera_previews && options.publicPreviews
                    else room.alert_camera && options.alertCamera,
                hills = options.hills,
                caption = speaking?.answer?.caption, stop = { voice?.stop() },
                fetch = { alerts.frame(alert) }, dismiss = { alerts.dismiss(alert) })
        } else if (turn != null) {
            VoicePanel(state, voice, turn, controller::changeAll)
        } else if (panel == Panel.Dashboard) {
            positions.SaveableStateProvider("dashboard") {
                RoomDashboard(state, controller::refresh, { panel = Panel.Pin }, controller::change, now,
                    receiver = receiver, requests = controller::changeAll, sleep = if (canSleep) ({ idleAssignment = state.layoutId }) else null,
                    ask = if (voice != null) ::ask else null, wakeFailed = failed, editing = { editing = it },
                    alertsOffline = alerts?.offline == true, cameras = controller.takeIf { dashboard })
            }
        } else {
            OwnerPanel(controller, settings, panel, navigate = {
                if (display.resumed && panel != Panel.Dashboard) panel = it
            }) { preferences, lockAfter ->
                if (lockAfter) lock()
                if ((preferences.voice || preferences.wakeWord) && !window.context.hasMicAccess()) {
                    permission.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }
    }
}

@Composable
private fun OwnerPanel(
    controller: DisplayController,
    settings: SettingsRepository,
    panel: Panel,
    navigate: (Panel) -> Unit,
    saved: (DisplayPreferences, Boolean) -> Unit,
) {
    fun lock() = navigate(Panel.Dashboard)
    if (panel == Panel.Settings) {
        DisposableEffect(controller, controller.session) {
            controller.beginEditing()
            onDispose { controller.endEditing() }
        }
    }
    var editor by remember(panel) { mutableStateOf(false) }
    var dashboardSaved by remember(panel) { mutableStateOf(false) }
    if (editor) {
        DashboardEditor(controller, ::lock) {
            dashboardSaved = true
            editor = false
        }
        return
    }
    CompanionScreen(label(S.display_owner), ::lock, label(S.pair_cancel), close = true) {
        key(panel) {
            Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(Space.lg),
                verticalArrangement = Arrangement.spacedBy(Space.lg)) {
                when (panel) {
                    Panel.Pin -> Unlock(controller.store) { navigate(Panel.Settings) }
                    Panel.Settings -> {
                        if (dashboardSaved) Banner(BannerSeverity.Info, label(S.editor_saved), icon = Icons.Rounded.Check)
                        OwnerSettings(controller, saved) {
                            dashboardSaved = false
                            editor = true
                        }
                        HorizontalDivider()
                        HavenOutlinedButton({ navigate(Panel.Exit) }, action, enabled = !controller.claiming) {
                            Text(label(S.display_exit))
                        }
                    }
                    Panel.Exit -> {
                        val scope = rememberCoroutineScope()
                        var error by remember { mutableStateOf(false) }
                        var busy by remember { mutableStateOf(false) }
                        Text(label(S.display_exit_body))
                        if (error) Banner(BannerSeverity.Error, label(S.display_storage))
                        HavenButton({
                            busy = true
                            scope.launch {
                                error = withContext(Dispatchers.IO) {
                                    runCatching {
                                        settings.setWallDisplayEnabled(false)
                                        controller.store.exit()
                                    }.isFailure
                                }
                                busy = false
                            }
                        }, action, enabled = !busy) { Text(label(S.display_exit)) }
                    }
                    Panel.Dashboard -> Unit
                }
                TextButton(::lock, action) { Text(label(S.pair_cancel)) }
            }
        }
    }
}

@Composable
private fun Unlock(store: DisplayStore, granted: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Pin(pin) { pin = it }
    error?.let { Banner(BannerSeverity.Error, label(it)) }
    HavenButton({
        busy = true
        val code = pin
        pin = ""
        scope.launch {
            val access = withContext(Dispatchers.IO) { runCatching { store.unlock(code) }.getOrNull() }
            busy = false
            when (access) {
                DisplayStore.Access.Granted -> granted()
                DisplayStore.Access.Incorrect -> error = S.display_incorrect
                DisplayStore.Access.Wait -> error = S.display_limit
                null -> error = S.display_storage
            }
        }
    }, action, enabled = pin.length == 6 && !busy) { Text(label(S.display_unlock)) }
}

@Composable
private fun OwnerSettings(controller: DisplayController, saved: (DisplayPreferences, Boolean) -> Unit, edit: () -> Unit) {
    val state = controller.state
    if (controller.claiming || state.connection == Connection.Checking) {
        Banner(BannerSeverity.Progress, label(S.display_checking))
    } else if (state.pairingId == null) {
        var address by remember { mutableStateOf("") }
        var name by remember { mutableStateOf("") }
        var token by remember { mutableStateOf("") }
        Text(label(S.display_pair), style = MaterialTheme.typography.headlineSmall)
        Text(label(S.display_scope))
        OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(),
            label = { Text(label(S.pair_origin)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        val origin = httpsOrigin(address)
        if (origin == null && address.isNotBlank()) Text(label(S.pair_hint))
        OutlinedTextField(name, { name = it.take(120) }, Modifier.fillMaxWidth(),
            label = { Text(label(S.pair_label)) }, singleLine = true)
        OutlinedTextField(token, { token = it.trim() }, Modifier.fillMaxWidth(),
            label = { Text(label(S.pair_code)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation())
        controller.claimError?.let { Banner(BannerSeverity.Error, label(it)) }
        HavenButton({ controller.enroll(checkNotNull(origin), name.trim(), token) }, action,
            enabled = origin != null && name.isNotBlank() && token.isNotBlank()) {
            Text(if (origin == null) label(S.display_pair) else label(S.pair_destination, origin))
        }
    } else {
        Text(state.room?.room ?: label(S.display_wait), style = MaterialTheme.typography.headlineMedium)
        Text(state.origin.orEmpty())
        Text(label(S.pair_id, state.pairingId))
        val room = state.room
        if (room == null) {
            Text(label(if (state.connection == Connection.Offline) S.display_offline_body else S.display_assign))
            if (controller.draft != null) HavenButton(edit, action) { Text(label(S.editor_choose)) }
            HavenOutlinedButton(controller::refresh, action) { Text(label(S.pair_check)) }
        } else key(room.assignment, room.management, room.revision) {
            if (state.syncFailed) Banner(BannerSeverity.Warning, label(S.remote_sync_failed))
            Arrange(controller, room, saved, edit)
        }
    }
}

@Composable
private fun Arrange(controller: DisplayController, room: Dashboard, saved: (DisplayPreferences, Boolean) -> Unit, edit: () -> Unit) {
    val scope = rememberCoroutineScope()
    var options by remember { mutableStateOf(controller.state.preferences) }
    // Keep a local draft, including revocation, if the phone edits the screen.
    val live = controller.state.preferences
    var previous by remember { mutableStateOf(live) }
    LaunchedEffect(live) {
        if (options == previous) options = live
        previous = live
    }
    var expanded by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var order by remember { mutableStateOf(controller.state.order) }
    var failed by remember { mutableStateOf(false) }
    val rows = room.entities.associateBy { it.entity_id }
    val selected = order.filter { it in rows }
    fun move(index: Int, delta: Int) {
        order = selected.toMutableList().apply { add(index + delta, removeAt(index)) }
    }
    val disclosure = label(if (expanded) S.expanded else S.collapsed)
    val clean = options == live && selected == controller.state.order
    var justSaved by remember { mutableStateOf(false) }
    if (!expanded) {
        HavenTonalButton(edit, action, enabled = clean && !saving && controller.draft != null) {
            Icon(Icons.Rounded.DashboardCustomize, null)
            Spacer(Modifier.width(Space.sm))
            Text(label(if (room.dashboard == null) S.editor_choose else S.editor_edit))
        }
        if (!clean) Text(label(S.editor_local), style = MaterialTheme.typography.bodyMedium)
    }
    HavenOutlinedButton({ expanded = !expanded }, action.semantics { stateDescription = disclosure }) {
        Icon(Icons.Rounded.BrightnessMedium, null)
        Spacer(Modifier.width(Space.sm))
        Text(label(S.display_options), Modifier.weight(1f))
        Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
    }
    if (expanded) {
        DisplayOptions(room, options) { options = it }
    } else {
        if (!options.valid()) Banner(BannerSeverity.Error, label(S.display_overlap))
        if (room.dashboard != null) {
            CameraConsent(room, options) { options = it }
            var preview by remember { mutableStateOf(false) }
            val draft = controller.draft
            HavenOutlinedButton({ preview = true }, action, enabled = draft != null && !saving) {
                Icon(Icons.Rounded.Dashboard, null)
                Spacer(Modifier.width(Space.sm))
                Text(label(S.grid_preview))
            }
            if (preview && draft != null) {
                Dialog({ preview = false }, properties = DialogProperties(usePlatformDefaultWidth = false,
                    securePolicy = SecureFlagPolicy.SecureOn)) {
                    DeviceDashboard(draft.document, room.entities, options, java.time.ZonedDateTime.now(),
                        owner = { preview = false })
                }
            }
        } else {
            Text(label(S.display_edit), style = MaterialTheme.typography.titleLarge)
            Text(label(if (rows.isEmpty()) S.display_no_grants else S.display_edit_hint))
            (selected + (rows.keys - selected.toSet())).forEachIndexed { index, id ->
                val name = rows.getValue(id).name
                val chosen = id in selected
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ order = if (chosen) selected - id else selected + id }, Modifier.size(Layout.TouchTarget)) {
                        Icon(if (chosen) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            label(if (chosen) S.room_remove else S.room_add, name),
                            tint = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
                    }
                    Text(name, Modifier.weight(1f))
                    if (chosen) {
                        IconButton({ move(index, -1) }, Modifier.size(Layout.TouchTarget), enabled = index > 0) {
                            Icon(Icons.Rounded.ArrowUpward, label(S.display_up, name))
                        }
                        IconButton({ move(index, 1) }, Modifier.size(Layout.TouchTarget), enabled = index < selected.lastIndex) {
                            Icon(Icons.Rounded.ArrowDownward, label(S.display_down, name))
                        }
                    }
                }
            }
        }
    }
    if (failed) Banner(BannerSeverity.Error, label(S.display_save_failed))
    fun save(lockAfter: Boolean) {
        if (saving) return
        val choices = options.copy(
            managementGrant = options.managementGrant?.takeIf { it == room.management },
            motion = options.motion?.takeIf { it == live.motion || rows[it]?.motionSource == true },
            doorbell = options.doorbell?.takeIf { it == live.doorbell || rows[it]?.doorbellSource == true },
        )
        saving = true
        failed = false
        justSaved = false
        scope.launch {
            if (controller.save(room, selected, choices)) {
                justSaved = true
                saved(choices, lockAfter)
            } else failed = true
            saving = false
        }
    }
    val canSave = controller.state.pending == null && options.valid() && !saving
    if (justSaved && clean) Banner(BannerSeverity.Info, label(S.display_saved), icon = Icons.Rounded.Check)
    if (!clean) HavenOutlinedButton({ save(false) }, action, enabled = canSave) { Text(label(S.editor_save)) }
    HavenButton({ save(true) }, action, enabled = canSave) { Text(label(S.display_save)) }
}
