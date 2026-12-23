package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.Banner
import ai.havencore.companion.ui.components.BannerSeverity
import ai.havencore.companion.ui.components.HavenTonalButton
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import kotlin.math.roundToInt

@Composable
internal fun DisplayOptions(room: Dashboard, options: DisplayPreferences, change: (DisplayPreferences) -> Unit) {
    val type = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    Text(label(S.display_power_hint), style = type.bodyLarge)
    room.management?.let { grant ->
        OptionSwitch(S.remote_enable, grant == options.managementGrant) { allow ->
            change(options.copy(managementGrant = grant.takeIf { allow }))
        }
        Text(label(S.remote_consent), color = colors.secondary)
    }
    ClockChoices(options, change)

    HorizontalDivider()
    Text(label(S.display_brightness), style = type.titleLarge, modifier = Modifier.semantics { heading() })
    Text(label(S.display_brightness_hint), color = colors.secondary)
    Brightness(label(S.display_day), options.dayStart, options.dayLevel,
        { change(options.copy(dayStart = it)) }, { change(options.copy(dayLevel = it)) })
    Brightness(label(S.display_after_dark), options.nightStart, options.nightLevel,
        { change(options.copy(nightStart = it)) }, { change(options.copy(nightLevel = it)) })
    if (options.dayStart == options.nightStart) Banner(BannerSeverity.Error, label(S.display_overlap))

    HorizontalDivider()
    Text(label(S.selene_title), style = type.titleLarge, modifier = Modifier.semantics { heading() })
    OptionSwitch(S.selene_avatar, options.avatar) { change(options.copy(avatar = it)) }
    Text(label(S.selene_avatar_hint), color = colors.secondary)
    OptionSwitch(S.selene_touch, options.voice) {
        change(options.copy(voice = it, handsFree = false, followUp = false, keepListening = false, onlineAnswers = false))
    }
    Text(label(if (room.voice_chat) S.selene_chat_consent else S.selene_consent), color = colors.secondary)
    if (options.voice) {
        OptionSwitch(S.selene_hands_free, options.handsFree) { change(options.copy(handsFree = it)) }
        Text(label(S.selene_hands_free_hint), color = colors.secondary)
        if (room.voice_chat) {
            val mode = when {
                options.keepListening -> S.selene_until_quiet
                options.followUp -> S.selene_follow
                else -> S.selene_wait
            }
            Choice(label(S.selene_after), mode,
                listOf(S.selene_wait, S.selene_follow, S.selene_until_quiet).associateWith { label(it) }) {
                change(options.copy(followUp = it != S.selene_wait, keepListening = it == S.selene_until_quiet))
            }
            Text(label(S.selene_after_hint), color = colors.secondary)
            OptionSwitch(S.selene_online, options.onlineAnswers) { change(options.copy(onlineAnswers = it)) }
            Text(label(S.selene_online_hint), color = colors.secondary)
        } else {
            OptionSwitch(S.selene_follow, options.followUp) { change(options.copy(followUp = it, keepListening = false)) }
            Text(label(S.selene_follow_hint), color = colors.secondary)
        }
    }
    HorizontalDivider()
    Text(label(S.display_wake), style = type.titleLarge, modifier = Modifier.semantics { heading() })
    if (!options.handsFree) {
        OptionSwitch(S.display_voice, options.wakeWord) { change(options.copy(wakeWord = it)) }
        Text(label(S.display_voice_hint), color = colors.secondary)
    }
    Text(label(S.display_sources), color = colors.secondary)
    val none = label(S.display_source_off)
    val motion = room.entities.filter { it.motionSource }
    val doorbells = room.entities.filter { it.doorbellSource }
    fun choices(rows: List<Reading>): Map<String?, String> =
        mapOf<String?, String>(null to none) + rows.associate { it.entity_id to labelOf(it) }
    if (options.motion != null || motion.isNotEmpty()) Choice(label(S.display_motion_source), options.motion, choices(motion)) {
        change(options.copy(motion = it))
    }
    if (options.doorbell != null || doorbells.isNotEmpty()) Choice(label(S.display_bell_source), options.doorbell, choices(doorbells)) {
        change(options.copy(doorbell = it))
    }
    if (motion.isEmpty() && doorbells.isEmpty()) Text(label(S.display_no_sources), style = type.titleMedium)
    HorizontalDivider()
    if (room.alerts || room.camera_alerts) {
        Text(label(S.alert_title), style = type.titleLarge, modifier = Modifier.semantics { heading() })
        if (room.alerts) {
            OptionSwitch(S.alert_enable, options.alerts) {
                change(options.copy(alerts = it, alertCamera = false))
            }
            Text(label(S.alert_hint), color = colors.secondary)
            if (options.alerts && room.alert_camera) {
                OptionSwitch(S.alert_allow_camera, options.alertCamera) { change(options.copy(alertCamera = it)) }
                Text(label(S.alert_allow_hint), color = colors.secondary)
            }
        }
        if (room.camera_alerts) {
            OptionSwitch(S.camera_alert_enable, options.cameraAlerts) {
                change(options.copy(cameraAlerts = it, publicPreviews = false))
            }
            Text(label(S.camera_alert_hint), color = colors.secondary)
            if (options.cameraAlerts && room.camera_previews) {
                OptionSwitch(S.camera_alert_preview, options.publicPreviews) { change(options.copy(publicPreviews = it)) }
                Text(label(S.camera_alert_public), color = colors.secondary)
            }
        }
        if (options.alerts || options.cameraAlerts) {
            OptionSwitch(S.alert_quiet, options.quietAlerts) { change(options.copy(quietAlerts = it)) }
            Text(label(S.alert_quiet_hint, label(S.display_hour, options.nightStart),
                label(S.display_hour, options.dayStart)), color = colors.secondary)
        }
        HorizontalDivider()
    }
    ai.havencore.companion.ui.components.ReceiverSettings(options.audio) { change(options.copy(audio = it)) }
}

@Composable
private fun OptionSwitch(title: Int, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)
        .toggleable(checked, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        Text(label(title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Switch(checked, null)
    }
}

private fun labelOf(row: Reading) = if (row.name == row.entity_id) row.name else "${row.name}\n${row.entity_id}"

@Composable
private fun Brightness(name: String, hour: Int, level: Int, start: (Int) -> Unit, set: (Int) -> Unit) {
    val percent = label(S.display_percent, level)
    Column {
        Choice(label(S.display_start_at, name, percent), hour, (0..23).associateWith { label(S.display_hour, it) }, start)
        BrightnessSlider(name, level, set)
    }
}

@Composable
private fun <T> Choice(title: String, value: T, choices: Map<T, String>, select: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val description = choices[value] ?: label(S.room_unavailable)
    Box {
        HavenTonalButton({ open = true }, shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                Text(title, style = MaterialTheme.typography.labelLarge)
                Text(description, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Start)
            }
            Icon(Icons.Rounded.ArrowDropDown, null)
        }
        DropdownMenu(open, { open = false }) {
            choices.forEach { (key, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { open = false; select(key) },
                    modifier = Modifier.heightIn(min = Layout.TouchTarget).semantics { selected = key == value })
            }
        }
    }
}

@Composable
internal fun ClockChoices(options: DisplayPreferences, change: (DisplayPreferences) -> Unit) {
    val off = label(S.display_never)
    Choice(label(S.display_timeout), options.idleMinutes, DisplayPreferences.timeouts.associateWith {
        if (it == 0) off else label(S.display_minutes, it)
    }) { change(options.copy(idleMinutes = it)) }
    Choice(label(S.display_background), options.hills, mapOf(
        true to label(S.display_hills), false to label(S.display_plain),
    )) { change(options.copy(hills = it)) }
}

@Composable
internal fun BrightnessSlider(name: String, level: Int, set: (Int) -> Unit) {
    val percent = label(S.display_percent, level)
    Slider(level.toFloat(), { set(it.roundToInt()) },
        Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget).semantics {
            contentDescription = name
            stateDescription = percent
        }, valueRange = 10f..100f, steps = 17)
}
