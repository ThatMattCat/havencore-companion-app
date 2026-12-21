package ai.havencore.companion.ui.chat.components

import ai.havencore.companion.R
import ai.havencore.companion.ui.chat.TurnEvent
import ai.havencore.companion.ui.chat.TurnItem
import ai.havencore.companion.ui.components.Banner
import ai.havencore.companion.ui.components.BannerSeverity
import ai.havencore.companion.ui.components.HavenMark
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription

@Composable
fun AssistantTurnCard(turn: TurnItem.AssistantTurn, wall: Boolean, pending: Boolean) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        if (pending) {
            val step = turn.thinkingIteration
            Banner(BannerSeverity.Progress,
                if (step != null && step > 1) label(R.string.chat_iteration, step) else label(R.string.chat_thinking))
        }
        turn.finalText?.takeIf(String::isNotBlank)?.let { reply ->
            HavenMark()
            Text(reply, style = if (wall) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge)
        }
        turn.errorText?.let { Banner(BannerSeverity.Error, it, icon = Icons.Rounded.ErrorOutline) }
        // Keep local outcomes and pending tool calls visible without expanding diagnostics.
        val (visible, details) = turn.events.partition {
            it is TurnEvent.DeviceActionItem || (pending && it is TurnEvent.ToolPair && it.result == null)
        }
        visible.forEach { event ->
            when (event) {
                is TurnEvent.DeviceActionItem -> DeviceActionRow(event)
                is TurnEvent.ToolPair -> ToolCallRow(event)
                is TurnEvent.Reasoning -> Unit
            }
        }
        if (details.isNotEmpty() || turn.metric != null) {
            var expanded by rememberSaveable { mutableStateOf(false) }
            val status = label(if (expanded) R.string.expanded else R.string.collapsed)
            val count = details.count { it is TurnEvent.ToolPair }
            val title = if (count > 0) pluralStringResource(R.plurals.home_tool_count, count, count)
                else label(R.string.chat_details)
            val time = turn.metric?.let { label(R.string.chat_time, it.total_ms) }
            Column(Modifier.animateContentSize(tween(HavenTokens.Motion.Slow))) {
                Row(Modifier.clickable(role = Role.Button) { expanded = !expanded }
                    .semantics { stateDescription = status }.heightIn(min = HavenTokens.Layout.TouchTarget),
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Tune, null, tint = MaterialTheme.colorScheme.primary)
                    Text(listOfNotNull(title, time).joinToString(" · "), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f, fill = false))
                    Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                }
                if (expanded) {
                    details.forEach { event ->
                        when (event) {
                            is TurnEvent.ToolPair -> ToolCallRow(event)
                            is TurnEvent.Reasoning -> ReasoningRow(event)
                            is TurnEvent.DeviceActionItem -> Unit
                        }
                    }
                    turn.metric?.let { MetricChips(it) }
                }
            }
        }
    }
}
