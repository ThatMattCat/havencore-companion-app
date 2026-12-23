package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.HomeEntity
import ai.havencore.companion.ui.components.Banner
import ai.havencore.companion.ui.components.BannerSeverity
import ai.havencore.companion.ui.components.HavenButton
import ai.havencore.companion.ui.components.HavenOutlinedButton
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import kotlin.math.roundToInt

@Composable
internal fun RoomFeedback(state: RoomState, retry: () -> Unit) {
    val target = state.inventory?.entities?.find { it.entity_id == state.target }
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    when {
        state.loading -> Banner(BannerSeverity.Progress, label(S.home_loading), live)
        state.pending != null && target != null ->
            Banner(BannerSeverity.Progress, label(S.room_pending, target.title), live)
        state.error != null -> Banner(BannerSeverity.Warning,
            if (state.error == S.room_offline) label(S.room_stale) else label(state.error), live,
            actionLabel = label(S.today_refresh), onAction = retry)
        state.result != null && target != null -> {
            val confirmed = state.result == S.room_confirmed
            Banner(if (confirmed) BannerSeverity.Info else BannerSeverity.Warning,
                label(state.result, target.title, reported(target)), live,
                icon = if (confirmed) Icons.Rounded.CheckCircle else null)
        }
    }
}

@Composable
internal fun DeviceDetail(entity: HomeEntity, vm: RoomViewModel, dismiss: () -> Unit) {
    val state = vm.state
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Space.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(entity.area ?: domainTitle(entity.domain),
                    style = MaterialTheme.typography.labelLarge, color = colors.primary)
                Text(entity.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                Text(entity.entity_id, style = MaterialTheme.typography.bodySmall, color = colors.secondary)
            }
            IconButton(onClick = dismiss) { Icon(Icons.Rounded.Close, label(S.home_close)) }
        }
        HorizontalDivider()
        Column {
            Text(label(S.room_reported), style = MaterialTheme.typography.labelLarge, color = colors.secondary)
            Text(reported(entity), style = MaterialTheme.typography.headlineMedium,
                color = if (entity.state == "unavailable") colors.error else colors.onSurface)
            entity.last_changed.asInstant()?.let {
                Text(label(S.room_last_changed, localTime(it)),
                    style = MaterialTheme.typography.bodySmall, color = colors.secondary)
            }
            if (entity.domain == "automation") {
                Text(if (entity.last_triggered == null) label(S.room_never)
                    else label(S.room_last_triggered, localTime(entity.last_triggered.asInstant())),
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (state.target == entity.entity_id || state.busy || state.error != null) {
            RoomFeedback(state, vm::refresh)
        }
        if (!entity.canChange) {
            Text(label(S.room_read_only), style = MaterialTheme.typography.labelLarge, color = colors.secondary)
        } else {
            val on = entity.state == "on"
            if (entity.adjustable) {
                val count = entity.speed_count?.takeIf { entity.domain == "fan" && it in 2..100 } ?: 100
                var step by rememberSaveable(entity.entity_id, entity.updated, count) {
                    val initial = entity.level?.takeIf { it in 1..100 } ?: 50
                    mutableIntStateOf((initial * count / 100f).roundToInt().coerceIn(1, count))
                }
                val level = step * 100 / count
                val title = label(if (entity.domain == "light") S.room_brightness else S.room_speed)
                val value = label(S.room_level, level)
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Text(value, color = colors.primary, style = MaterialTheme.typography.titleLarge)
                    }
                    Slider(value = step.toFloat(), onValueChange = { step = it.roundToInt() },
                        enabled = state.writable, valueRange = 1f..count.toFloat(),
                        steps = if (count <= 10) count - 2 else 0,
                        modifier = Modifier.semantics { contentDescription = title; stateDescription = value })
                }
                HavenButton(onClick = { vm.change(entity, true, level) }, modifier = Modifier.fillMaxWidth(),
                    enabled = state.writable && (!on || entity.level != level)) {
                    Text(label(if (on) S.room_set else S.room_set_on, level))
                }
            }
            if (entity.power_control) HavenOutlinedButton(onClick = { vm.change(entity, !on) }, modifier = Modifier.fillMaxWidth(),
                enabled = state.writable) {
                Icon(Icons.Rounded.PowerSettingsNew, null)
                Spacer(Modifier.width(Space.sm))
                Text(label(if (on) S.room_turn_off else S.room_turn_on))
            }
        }
    }
}
