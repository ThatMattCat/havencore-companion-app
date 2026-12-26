package ai.havencore.companion.ui.settings

import ai.havencore.companion.R
import ai.havencore.companion.data.SettingsRepository
import ai.havencore.companion.data.ThemeMode
import ai.havencore.companion.pairing.PairingController
import ai.havencore.companion.push.CameraNoticeInbox
import ai.havencore.companion.push.PushUi
import ai.havencore.companion.ui.components.AccentDisc
import ai.havencore.companion.ui.components.AnimatedSwap
import ai.havencore.companion.ui.components.Banner
import ai.havencore.companion.ui.components.BannerSeverity
import ai.havencore.companion.ui.components.CompanionScreen
import ai.havencore.companion.ui.components.HavenButton
import ai.havencore.companion.ui.components.HavenOutlinedButton
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import ai.havencore.companion.voice.DefaultAssistantHelper
import ai.havencore.companion.voice.avatar.OverlayPermHelper
import ai.havencore.companion.wakeword.BatteryOptHelper
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScreen(
    vm: SettingsViewModel, pairing: PairingController?, initialSetup: Boolean, onBack: () -> Unit,
    notices: CameraNoticeInbox? = null,
) {
    val config by vm.config.collectAsState()
    val ping by vm.ping.collectAsState()
    val isAssistantHeld by vm.isAssistantHeld.collectAsState()
    val pushUi by vm.pushUi.collectAsState()
    val silenceTimeoutMs by vm.silenceTimeoutMs.collectAsState()
    val dynamicColor by vm.dynamicColor.collectAsState()
    val themeMode by vm.themeMode.collectAsState()
    val cameraTakePhotoEnabled by vm.companionCameraTakePhotoEnabled.collectAsState()
    val cameraIdentifyEnabled by vm.companionCameraIdentifyEnabled.collectAsState()
    val cameraReadTextEnabled by vm.companionCameraReadTextEnabled.collectAsState()
    val cameraWhoIsInViewEnabled by vm.companionCameraWhoIsInViewEnabled.collectAsState()
    val wallDisplayEnabled by vm.wallDisplayEnabled.collectAsState()
    val wakeWordThreshold by vm.wakeWordThreshold.collectAsState()
    val batteryOptIgnored by vm.isBatteryOptIgnored.collectAsState()
    val avatarOverlayEnabled by vm.avatarOverlayEnabled.collectAsState()
    val avatarIdleTimeoutMs by vm.avatarIdleTimeoutMs.collectAsState()
    val overlayPermGranted by vm.isOverlayPermGranted.collectAsState()

    val ctx = LocalContext.current

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        vm.onResume()
    }

    var baseUrl by rememberSaveable(config.baseUrl) { mutableStateOf(config.baseUrl) }
    var deviceName by rememberSaveable(config.deviceName) { mutableStateOf(config.deviceName) }

    CompanionScreen(
        stringResource(if (initialSetup) R.string.settings_first else R.string.today_settings),
        onBack = if (initialSetup) null else onBack,
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.lg),
            verticalArrangement = Arrangement.spacedBy(Space.md),
        ) {
            if (initialSetup) {
                Text(stringResource(R.string.settings_first_body), style = MaterialTheme.typography.bodyLarge)
            }
            val changed = baseUrl.trim().trimEnd('/') != config.baseUrl || deviceName.trim() != config.deviceName
            ConnectionCard(
                baseUrl = baseUrl,
                onBaseUrlChange = { baseUrl = it },
                deviceName = deviceName,
                onDeviceNameChange = { deviceName = it },
                ping = if (changed) PingState.Untested else ping,
                changed = changed,
                onSave = { vm.save(baseUrl, deviceName) },
                onTest = vm::testConnection,
            )

            if (initialSetup && config.baseUrl.isNotBlank()) {
                HavenButton(onClick = onBack, enabled = !changed, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.settings_continue))
                }
            }
            ai.havencore.companion.ui.kiosk.DisplaySetupCard()
            if (pairing != null) PairingCard(pairing, config)

            Text(stringResource(R.string.settings_preferences),
                Modifier.padding(top = Space.md).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            AppearanceCard(
                themeMode = themeMode,
                onThemeModeChange = vm::setThemeMode,
                dynamicColor = dynamicColor,
                onDynamicColorChange = vm::setDynamicColor,
            )

            DefaultAssistantCard(isAssistantHeld) { ctx.startActivity(DefaultAssistantHelper.pickerIntent()) }
            VoiceCard(
                silenceTimeoutMs = silenceTimeoutMs,
                onChange = vm::setSilenceTimeoutMs,
            )

            CompanionCameraCard(
                takePhotoEnabled = cameraTakePhotoEnabled,
                onTakePhotoEnabledChange = vm::setCompanionCameraTakePhotoEnabled,
                identifyEnabled = cameraIdentifyEnabled,
                onIdentifyEnabledChange = vm::setCompanionCameraIdentifyEnabled,
                readTextEnabled = cameraReadTextEnabled,
                onReadTextEnabledChange = vm::setCompanionCameraReadTextEnabled,
                whoIsInViewEnabled = cameraWhoIsInViewEnabled,
                onWhoIsInViewEnabledChange = vm::setCompanionCameraWhoIsInViewEnabled,
            )

            WallDisplayCard(
                enabled = wallDisplayEnabled,
                onEnabledChange = vm::setWallDisplayEnabled,
                threshold = wakeWordThreshold,
                onThresholdChange = vm::setWakeWordThreshold,
                batteryOptIgnored = batteryOptIgnored,
                onRequestBatteryOpt = {
                    runCatching { ctx.startActivity(BatteryOptHelper.requestIntent(ctx)) }
                },
                avatarOverlayEnabled = avatarOverlayEnabled,
                onAvatarOverlayEnabledChange = vm::setAvatarOverlayEnabled,
                avatarIdleTimeoutMs = avatarIdleTimeoutMs,
                onAvatarIdleTimeoutMsChange = vm::setAvatarIdleTimeoutMs,
                overlayPermGranted = overlayPermGranted,
                onRequestOverlayPerm = {
                    runCatching { ctx.startActivity(OverlayPermHelper.requestIntent(ctx)) }
                },
            )

            if (pairing != null && notices != null) CameraNotificationsCard(vm, pairing, notices, pushUi)

            NotificationsCard(
                state = pushUi,
                onToggle = vm::togglePush,
                onRetry = vm::retryRegistration,
            )
        }
    }
}

@Composable
internal fun SettingsCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String? = null,
    expandable: Boolean = true,
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(!expandable) }
    val status = stringResource(if (expanded) R.string.expanded else R.string.collapsed)
    val colors = MaterialTheme.colorScheme
    val header = if (expandable) Modifier.clickable(role = Role.Button) { expanded = !expanded }
        .semantics { stateDescription = status } else Modifier
    Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        border = BorderStroke(HavenTokens.Layout.Border, colors.outlineVariant),
        color = if (expandable) colors.surface else colors.primaryContainer.copy(alpha = 0.5f),
        contentColor = colors.onSurface) {
        Column(Modifier.animateContentSize(tween(HavenTokens.Motion.Slow))) {
            Row(header.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.md),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                AccentDisc(icon, colors.primaryContainer, colors.onPrimaryContainer)
                Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                if (expandable) Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
            }
            if (expanded) {
                Column(Modifier.fillMaxWidth().padding(start = Space.lg, end = Space.lg, bottom = Space.lg),
                    verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    if (description != null) {
                        Text(description, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                    content()
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectionCard(
    baseUrl: String,
    onBaseUrlChange: (String) -> Unit,
    deviceName: String,
    onDeviceNameChange: (String) -> Unit,
    ping: PingState,
    changed: Boolean,
    onSave: () -> Unit,
    onTest: () -> Unit,
) {
    val valid = baseUrl.trim().toHttpUrlOrNull()?.let {
        it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null
    } == true
    SettingsCard(
        icon = Icons.Rounded.Cloud,
        expandable = false,
        title = stringResource(R.string.settings_connection),
    ) {
        OutlinedTextField(
            value = baseUrl,
            isError = baseUrl.isNotBlank() && !valid,
            onValueChange = onBaseUrlChange,
            label = { Text(stringResource(R.string.settings_url)) },
            placeholder = { Text(stringResource(R.string.settings_example)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = deviceName,
            onValueChange = onDeviceNameChange,
            label = { Text(stringResource(R.string.settings_device)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            HavenButton(onClick = onSave, enabled = valid && changed) { Text(stringResource(R.string.settings_save)) }
            HavenOutlinedButton(
                onClick = onTest,
                enabled = valid && !changed && ping !is PingState.InFlight,
            ) {
                Text(stringResource(R.string.settings_test))
            }
        }
        AnimatedSwap(
            targetState = ping,
            contentKey = { it::class },
            label = "ping",
        ) { state ->
            when (state) {
                PingState.Untested -> Text(
                    text = stringResource(when {
                        !valid -> R.string.settings_invalid
                        changed -> R.string.settings_unsaved
                        else -> R.string.settings_saved
                    }),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PingState.InFlight -> Banner(
                    severity = BannerSeverity.Progress,
                    text = stringResource(R.string.settings_testing),
                )
                is PingState.Ok -> Banner(
                    severity = BannerSeverity.Info,
                    text = stringResource(R.string.settings_ok),
                )
                is PingState.Err -> Banner(
                    severity = BannerSeverity.Error,
                    text = stringResource(R.string.settings_failed, state.message),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppearanceCard(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
) {
    SettingsCard(
        icon = Icons.Rounded.Palette,
        title = stringResource(R.string.settings_appearance),
    ) {
        Text(
            text = stringResource(R.string.settings_theme),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val options = ThemeMode.entries
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, mode ->
                SegmentedButton(
                    selected = mode == themeMode,
                    onClick = { onThemeModeChange(mode) },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = options.size,
                    ),
                ) {
                    Text(mode.label())
                }
            }
        }
        SettingSwitch(stringResource(R.string.settings_wallpaper), dynamicColor, onDynamicColorChange)
        Text(stringResource(R.string.settings_palette), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary)
    }
}

@Composable
private fun ThemeMode.label(): String = when (this) {
    ThemeMode.System -> stringResource(R.string.settings_system)
    ThemeMode.Light -> stringResource(R.string.settings_light)
    ThemeMode.Dark -> stringResource(R.string.settings_dark)
}

@Composable
private fun VoiceCard(
    silenceTimeoutMs: Long,
    onChange: (Long) -> Unit,
) {
    val minMs = SettingsRepository.MIN_SILENCE_TIMEOUT_MS
    val maxMs = SettingsRepository.MAX_SILENCE_TIMEOUT_MS
    val stepMs = SettingsRepository.SILENCE_TIMEOUT_STEP_MS
    val steps = ((maxMs - minMs) / stepMs).toInt() - 1
    val seconds = silenceTimeoutMs / 1000f

    SettingsCard(
        icon = Icons.Rounded.Mic,
        title = stringResource(R.string.settings_voice),
        description = stringResource(R.string.settings_silence),
    ) {
        val sliderLabel = stringResource(R.string.settings_timeout, seconds)
        Text(
            text = sliderLabel,
            style = MaterialTheme.typography.bodyLarge,
        )
        Slider(
            modifier = Modifier.semantics { contentDescription = sliderLabel },
            value = seconds,
            onValueChange = { v ->
                val ms = (Math.round(v * 1000f / stepMs) * stepMs).toLong()
                    .coerceIn(minMs, maxMs)
                onChange(ms)
            },
            valueRange = (minMs / 1000f)..(maxMs / 1000f),
            steps = steps,
        )
    }
}

@Composable
private fun CompanionCameraCard(
    takePhotoEnabled: Boolean,
    onTakePhotoEnabledChange: (Boolean) -> Unit,
    identifyEnabled: Boolean,
    onIdentifyEnabledChange: (Boolean) -> Unit,
    readTextEnabled: Boolean,
    onReadTextEnabledChange: (Boolean) -> Unit,
    whoIsInViewEnabled: Boolean,
    onWhoIsInViewEnabledChange: (Boolean) -> Unit,
) {
    val ctx = LocalContext.current
    var denied by remember { mutableStateOf(false) }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (granted) onTakePhotoEnabledChange(true)
    }
    SettingsCard(Icons.Rounded.CameraAlt, stringResource(R.string.settings_camera),
        stringResource(R.string.settings_photo_body)) {
        SettingSwitch(stringResource(R.string.settings_capture), takePhotoEnabled, { wantOn ->
            denied = false
            if (wantOn && ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) cameraPermission.launch(Manifest.permission.CAMERA)
            else onTakePhotoEnabledChange(wantOn)
        })
        if (denied) Banner(BannerSeverity.Warning, stringResource(R.string.settings_camera_denied))
        SettingSwitch(stringResource(R.string.settings_identify), identifyEnabled, onIdentifyEnabledChange, takePhotoEnabled)
        SettingSwitch(stringResource(R.string.settings_read), readTextEnabled, onReadTextEnabledChange, takePhotoEnabled)
        SettingSwitch(stringResource(R.string.settings_recognize), whoIsInViewEnabled, onWhoIsInViewEnabledChange, takePhotoEnabled)
    }
}

@Composable
internal fun SettingSwitch(label: String, checked: Boolean, change: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(Modifier.fillMaxWidth().toggleable(checked && enabled, enabled, Role.Switch, change)
        .heightIn(min = HavenTokens.Layout.TouchTarget), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.secondary)
        Switch(checked && enabled, enabled = enabled, onCheckedChange = null)
    }
}

@Composable
private fun WallDisplayCard(
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    threshold: Float,
    onThresholdChange: (Float) -> Unit,
    batteryOptIgnored: Boolean,
    onRequestBatteryOpt: () -> Unit,
    avatarOverlayEnabled: Boolean,
    onAvatarOverlayEnabledChange: (Boolean) -> Unit,
    avatarIdleTimeoutMs: Long,
    onAvatarIdleTimeoutMsChange: (Long) -> Unit,
    overlayPermGranted: Boolean,
    onRequestOverlayPerm: () -> Unit,
) {
    SettingsCard(
        icon = Icons.Rounded.Tv,
        title = stringResource(R.string.wall_display_card_title),
        description = stringResource(R.string.wall_display_card_body),
    ) {
        SettingSwitch(stringResource(R.string.wall_display_toggle), enabled, onEnabledChange)
        Text(
            text = stringResource(R.string.wall_display_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        var sliderValue by remember(threshold) { mutableFloatStateOf(threshold) }
        val sliderLabel = stringResource(R.string.settings_threshold, sliderValue)
        Text(
            text = sliderLabel,
            style = MaterialTheme.typography.bodyLarge,
        )
        Slider(
            modifier = Modifier.semantics { contentDescription = sliderLabel },
            value = sliderValue,
            onValueChange = { sliderValue = it },
            onValueChangeFinished = { onThresholdChange(sliderValue) },
            valueRange = 0.15f..0.80f,
            steps = 12,
        )
        Text(
            text = stringResource(R.string.settings_sensitive),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PermissionRow(
            stringResource(R.string.battery_opt_row_title),
            stringResource(if (batteryOptIgnored) R.string.battery_opt_row_body_on else R.string.battery_opt_row_body_off),
            if (batteryOptIgnored) null else onRequestBatteryOpt,
        )

        SettingSwitch(stringResource(R.string.avatar_overlay_toggle), avatarOverlayEnabled, onAvatarOverlayEnabledChange)
        Text(
            text = stringResource(R.string.avatar_overlay_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        PermissionRow(
            stringResource(R.string.overlay_perm_row_title),
            stringResource(if (overlayPermGranted) R.string.overlay_perm_row_body_on else R.string.overlay_perm_row_body_off),
            if (overlayPermGranted) null else onRequestOverlayPerm,
        )

        var idleSliderMs by remember(avatarIdleTimeoutMs) {
            mutableFloatStateOf(avatarIdleTimeoutMs.toFloat())
        }
        val avatarLabel = stringResource(R.string.settings_avatar_timeout, idleSliderMs / 1000f)
        Text(
            text = avatarLabel,
            style = MaterialTheme.typography.bodyLarge,
        )
        val idleMin = SettingsRepository.MIN_AVATAR_IDLE_TIMEOUT_MS.toFloat()
        val idleMax = SettingsRepository.MAX_AVATAR_IDLE_TIMEOUT_MS.toFloat()
        val idleStep = SettingsRepository.AVATAR_IDLE_TIMEOUT_STEP_MS
        val idleSteps = (
            (SettingsRepository.MAX_AVATAR_IDLE_TIMEOUT_MS -
                SettingsRepository.MIN_AVATAR_IDLE_TIMEOUT_MS) / idleStep - 1
        ).toInt()
        Slider(
            modifier = Modifier.semantics { contentDescription = avatarLabel },
            value = idleSliderMs,
            onValueChange = { idleSliderMs = it },
            onValueChangeFinished = { onAvatarIdleTimeoutMsChange(idleSliderMs.toLong()) },
            valueRange = idleMin..idleMax,
            steps = idleSteps,
        )
    }
}

@Composable
private fun PermissionRow(title: String, explanation: String, request: (() -> Unit)?) {
    HorizontalDivider()
    Text(title, style = MaterialTheme.typography.titleSmall)
    Text(explanation, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
    if (request != null) {
        HavenOutlinedButton(onClick = request) { Text(stringResource(R.string.settings_allow)) }
    }
    HorizontalDivider()
}

@Composable
private fun NotificationsCard(
    state: PushUi,
    onToggle: (Boolean) -> Unit,
    onRetry: () -> Unit,
) {
    val ctx = LocalContext.current
    var denied by remember { mutableStateOf(false) }
    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        denied = !granted
        if (granted) onToggle(true)
    }

    var helpExpanded by rememberSaveable { mutableStateOf(false) }

    val toggleEnabled = state !is PushUi.NoDistributor
    val checked = state is PushUi.Ready ||
        state is PushUi.AwaitingEndpoint ||
        state is PushUi.Failed

    SettingsCard(
        icon = Icons.Rounded.Notifications,
        title = stringResource(R.string.push_card_title),
        description = stringResource(R.string.push_card_body),
    ) {
        SettingSwitch(stringResource(R.string.settings_notify), checked, { wantOn ->
            denied = false
            if (wantOn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else onToggle(wantOn)
        }, toggleEnabled)
        if (denied) Banner(BannerSeverity.Warning, stringResource(R.string.settings_notification_denied))

        AnimatedSwap(
            targetState = state,
            contentKey = { it::class },
            label = "push-status",
        ) { s ->
            when (s) {
                PushUi.Disabled -> Text(
                    text = stringResource(R.string.settings_off),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PushUi.NoDistributor -> Banner(
                    severity = BannerSeverity.Warning,
                    text = stringResource(R.string.settings_no_push),
                    actionLabel = stringResource(R.string.settings_install),
                    onAction = {
                        ctx.startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://f-droid.org/en/packages/io.heckel.ntfy/"),
                            ),
                        )
                    },
                )
                is PushUi.AwaitingEndpoint -> Banner(
                    severity = BannerSeverity.Progress,
                    text = stringResource(R.string.settings_register),
                )
                is PushUi.Ready -> Banner(
                    severity = BannerSeverity.Info,
                    text = stringResource(R.string.settings_registered, distributorLabel(s.distributorPkg), maskEndpoint(s.endpoint)),
                )
                is PushUi.Failed -> Banner(
                    severity = BannerSeverity.Error,
                    text = stringResource(R.string.settings_push_fail, s.reason),
                    actionLabel = stringResource(R.string.home_retry),
                    onAction = onRetry,
                )
            }
        }

        val helpStatus = stringResource(if (helpExpanded) R.string.expanded else R.string.collapsed)
        TextButton(onClick = { helpExpanded = !helpExpanded }, contentPadding = PaddingValues(Space.xs),
            modifier = Modifier.semantics { stateDescription = helpStatus }) {
            Text(stringResource(R.string.push_setup_help_title))
            Icon(if (helpExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
        }
        if (helpExpanded) {
            listOf(R.string.push_setup_help_step_1, R.string.push_setup_help_step_2,
                R.string.push_setup_help_step_3, R.string.push_setup_help_step_4,
                R.string.push_setup_help_step_5).forEach {
                Text(stringResource(it), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private fun distributorLabel(pkg: String): String =
    pkg.substringAfterLast('.').ifBlank { pkg }

private fun maskEndpoint(url: String): String {
    val tail = url.substringAfterLast('/').ifBlank { url }
    return if (tail.length <= 6) "…$tail" else "…${tail.takeLast(6)}"
}

@Composable
private fun DefaultAssistantCard(
    held: Boolean,
    onLaunchPicker: () -> Unit,
) {
    SettingsCard(Icons.Rounded.RecordVoiceOver, stringResource(R.string.settings_assist)) {
        Text(stringResource(if (held) R.string.settings_held else R.string.assist_body))
        HavenOutlinedButton(onClick = onLaunchPicker) {
            Text(stringResource(if (held) R.string.settings_manage else R.string.assist_setup))
        }
    }
}
