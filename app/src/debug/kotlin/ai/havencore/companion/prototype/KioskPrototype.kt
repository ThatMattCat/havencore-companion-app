package ai.havencore.companion.prototype

import ai.havencore.companion.R.string as S
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenCoreTheme
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

@Preview(name = "Choose a role", widthDp = 800, heightDp = 1024)
@Composable
private fun ChooseRole() = HavenCoreTheme { KioskPrototype() }

@Preview(name = "Day", widthDp = 1120, heightDp = 700, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Night", widthDp = 1120, heightDp = 700, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RoomDisplay() = HavenCoreTheme { KioskPrototype(DeviceMode.Kiosk) }

@Preview(name = "Existing wall display", widthDp = 800, heightDp = 1024)
@Composable
private fun WallUpgrade() = HavenCoreTheme { KioskPrototype(DeviceMode.LegacyWall) }

internal enum class DeviceMode { Setup, Personal, LegacyWall, Kiosk }
internal enum class DisplayAccess { Checking, WaitingForRoom, Active, Offline, Revoked }
internal enum class Panel { Home, Pin, Settings, Exit, Idle, Listen, Think, Reply }

// Synthetic owner and pairing only. No AppContainer, system permissions, network or audio.
// Only the committed role and choices survive recreation. Never restore an unlocked
// form, a PIN, a voice turn or a personal navigation stack into a shared role.
@Composable
internal fun KioskPrototype(
    initial: DeviceMode = DeviceMode.Setup,
    access: DisplayAccess = DisplayAccess.Active,
    retry: () -> Unit = {},
    pair: () -> Unit = {},
) {
    var mode by rememberSaveable { mutableStateOf(initial) }
    var garden by rememberSaveable { mutableStateOf(false) }
    var microphone by rememberSaveable { mutableStateOf(initial == DeviceMode.Kiosk) }
    var camera by rememberSaveable { mutableStateOf(false) }
    var audio by rememberSaveable { mutableStateOf(false) }
    // Changes in access immediately dismantle the previous display, including its captions.
    var panel by remember(mode, access) { mutableStateOf(Panel.Home) }
    // A late success for a revoked display cannot revive the previous assignment.
    var needsInvite by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(mode, access) {
        if (mode == DeviceMode.Kiosk && access == DisplayAccess.Revoked) {
            needsInvite = true
            microphone = false
            camera = false
            audio = false
        }
    }
    val revoked = needsInvite || access == DisplayAccess.Revoked
    val paired = mode == DeviceMode.Kiosk && !revoked
    fun close() { panel = Panel.Home }
    fun unlock() { panel = Panel.Pin }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { close() }
    BackHandler(enabled = panel != Panel.Home || mode == DeviceMode.Kiosk || mode == DeviceMode.LegacyWall) {
        if (panel == Panel.Home) unlock() else close()
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        // No animated crossfade between roles or on loss of access.
        key(mode, access) {
            when {
                panel == Panel.Pin -> PinForm(::close) { panel = Panel.Settings }
                panel == Panel.Exit -> Form(S.kiosk_leave) {
                    Text(label(S.kiosk_confirm))
                    Action(S.kiosk_exit) {
                        microphone = false
                        camera = false
                        audio = false
                        mode = DeviceMode.Personal
                    }
                    Cancel(::close)
                }
                panel == Panel.Settings -> DisplaySetup(
                    paired, mode == DeviceMode.Kiosk || mode == DeviceMode.LegacyWall,
                    garden, microphone, camera, audio,
                    cancel = ::close, leave = { panel = Panel.Exit },
                ) { nextGarden, mic, photo, receive ->
                    garden = nextGarden
                    microphone = mic
                    camera = photo
                    audio = receive
                    if (!paired) {
                        needsInvite = false
                        pair()
                    }
                    mode = DeviceMode.Kiosk
                    close()
                }
                mode == DeviceMode.Setup -> Form(S.kiosk_choose) {
                    Destination(S.kiosk_companion, Icons.Rounded.PhoneAndroid,
                        { mode = DeviceMode.Personal }, S.kiosk_personal)
                    HorizontalDivider()
                    Destination(S.kiosk_shared, Icons.Rounded.StayCurrentLandscape,
                        { unlock() }, S.kiosk_household)
                }
                mode == DeviceMode.LegacyWall -> Form(S.kiosk_legacy) {
                    Text(label(S.kiosk_migration))
                    Action(S.kiosk_review, ::unlock)
                }
                mode == DeviceMode.Personal -> Column(Modifier.safeDrawingPadding()) {
                    TextButton(::unlock, Modifier.align(Alignment.End)) { Text(label(S.kiosk_change)) }
                    Box(Modifier.weight(1f)) { MobilePrototype() }
                }
                revoked -> Form(S.kiosk_revoked) {
                    Text(label(S.kiosk_repair))
                    Action(S.kiosk_settings, ::unlock)
                }
                access == DisplayAccess.Checking -> Form(S.kiosk_checking) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Action(S.kiosk_settings, ::unlock)
                }
                access == DisplayAccess.WaitingForRoom -> Form(S.kiosk_waiting) {
                    Text(label(S.kiosk_waiting_detail))
                    Action(S.demo_retry, retry)
                    TextButton(::unlock) { Text(label(S.kiosk_settings)) }
                }
                access == DisplayAccess.Offline -> Form(S.kiosk_offline) {
                    Text(label(S.kiosk_reconnect))
                    Action(S.demo_retry, retry)
                    TextButton(::unlock) { Text(label(S.kiosk_settings)) }
                }
                else -> RoomScreen(panel, garden, microphone, audio) { panel = it }
            }
        }
    }
}

@Composable
private fun Form(title: Int, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.safeDrawingPadding().imePadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = Layout.ReadingWidth).fillMaxWidth()
                .verticalScroll(rememberScrollState()).padding(Space.xl),
            verticalArrangement = Arrangement.spacedBy(Space.lg),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                HavenMark()
                Text(label(S.kiosk_preview), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.secondary)
            }
            Text(label(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            content()
        }
    }
}

@Composable
private fun Action(title: Int, click: () -> Unit) {
    Button(click, Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)) { Text(label(title)) }
}

@Composable
private fun Cancel(click: () -> Unit) {
    TextButton(click, Modifier.fillMaxWidth()) { Text(label(S.demo_cancel)) }
}

@Composable
private fun PinForm(cancel: () -> Unit, unlock: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    Form(S.kiosk_unlock) {
        Text(label(S.kiosk_locked))
        OutlinedTextField(pin, { digits ->
            if (digits.length <= 6 && digits.all { it in '0'..'9' }) {
                pin = digits
                failed = false
            }
        }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(label(S.kiosk_unlock)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            visualTransformation = PasswordVisualTransformation(), isError = failed)
        if (failed) Banner(BannerSeverity.Error, label(S.kiosk_wrong))
        Button({
            // Fixed fixture for the interactive preview. Never use a real PIN here.
            if (pin == "284619") unlock() else failed = true
            pin = ""
        }, Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget), enabled = pin.length == 6) {
            Text(label(S.kiosk_continue))
        }
        Cancel(cancel)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DisplaySetup(
    paired: Boolean, canExit: Boolean,
    garden: Boolean, microphone: Boolean, camera: Boolean, audio: Boolean,
    cancel: () -> Unit, leave: () -> Unit,
    save: (Boolean, Boolean, Boolean, Boolean) -> Unit,
) {
    var otherRoom by remember { mutableStateOf(garden) }
    var mic by remember { mutableStateOf(paired && microphone) }
    var photo by remember { mutableStateOf(paired && camera) }
    var receive by remember { mutableStateOf(paired && audio) }
    Form(if (paired) S.kiosk_settings else S.kiosk_set_up) {
        Text(label(S.kiosk_origin), style = MaterialTheme.typography.titleMedium)
        if (!paired) Text(label(S.kiosk_invite))
        Banner(BannerSeverity.Info, label(S.kiosk_private), icon = Icons.Rounded.Lock)
        if (paired) {
            Text(label(if (garden) S.kiosk_garden else S.kiosk_kitchen),
                style = MaterialTheme.typography.titleLarge)
        } else {
            Text(label(S.kiosk_room), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                listOf(S.kiosk_kitchen, S.kiosk_garden).forEach { room ->
                    val isGarden = room == S.kiosk_garden
                    FilterChip(selected = isGarden == otherRoom, onClick = { otherRoom = isGarden },
                        label = { Text(label(room)) },
                        leadingIcon = if (isGarden == otherRoom) ({ Icon(Icons.Rounded.Check, null) }) else null)
                }
            }
        }
        Text(label(S.kiosk_optional), style = MaterialTheme.typography.titleMedium)
        Option(S.kiosk_mic, S.kiosk_mic_detail, mic) { mic = it }
        Option(S.kiosk_camera, S.kiosk_camera_detail, photo) { photo = it }
        Option(S.kiosk_audio, S.kiosk_audio_detail, receive) { receive = it }
        Action(if (paired) S.kiosk_save else S.kiosk_claim) { save(otherRoom, mic, photo, receive) }
        if (canExit) {
            OutlinedButton(leave, Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)) {
                Text(label(S.kiosk_exit))
            }
        }
        Cancel(cancel)
    }
}

@Composable
private fun Option(name: Int, description: Int, value: Boolean, toggle: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(value, role = Role.Switch, onValueChange = toggle)
        .heightIn(min = Layout.TouchTarget),
        horizontalArrangement = Arrangement.spacedBy(Space.lg), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label(name), style = MaterialTheme.typography.titleMedium)
            Text(label(description), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.secondary)
        }
        Switch(value, null)
    }
}
