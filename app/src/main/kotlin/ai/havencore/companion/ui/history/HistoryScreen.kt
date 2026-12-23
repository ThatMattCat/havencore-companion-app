package ai.havencore.companion.ui.history

import ai.havencore.companion.R
import ai.havencore.companion.net.ConversationSummary
import ai.havencore.companion.net.deviceName
import ai.havencore.companion.net.rollingSummaryPreview
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.DashboardIcons
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.text.style.TextOverflow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    vm: HistoryViewModel,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val state by vm.state.collectAsState()
    val wall = onBack == null
    CompanionScreen(label(R.string.history_title), onBack, label(R.string.today_back), actions = {
        IconButton(onClick = vm::refresh, enabled = state !is HistoryListState.Loading) {
            Icon(DashboardIcons.RefreshCw, label(R.string.today_refresh))
        }
        IconButton(onClick = onOpenSettings) {
            Icon(DashboardIcons.Settings2, label(R.string.today_settings))
        }
    }) {
        if (wall) {
            Row(Modifier.padding(Space.lg), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                AccentDisc(Icons.Rounded.Tv, MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.onPrimaryContainer)
                Text(label(R.string.history_wall), style = MaterialTheme.typography.titleLarge)
            }
        }
        AnimatedSwap(state, Modifier.weight(1f).fillMaxWidth(), contentKey = { it::class },
            label = "history-state") { page ->
            when (page) {
                HistoryListState.Loading -> LoadingState()
                HistoryListState.Empty -> EmptyState(DashboardIcons.MessagesSquare,
                    label(R.string.history_empty), label(R.string.history_start))
                is HistoryListState.Failed -> ErrorState(label(R.string.history_error),
                    page.message, onRetry = vm::refresh)
                is HistoryListState.Loaded -> PullToRefreshBox(false, vm::refresh, Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = Space.lg)) {
                        items(page.rows, key = { it.id }) { row ->
                            HistoryRow(row, wall) { onOpen(row.session_id) }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
        HavenButton(onClick = {
            vm.clearLastSessionForNewChat()
            onNew()
        }, modifier = Modifier.padding(Space.lg).fillMaxWidth().heightIn(min = HavenTokens.Layout.TouchTarget)) {
            Icon(Icons.Rounded.Add, null)
            Spacer(Modifier.width(Space.sm))
            Text(label(R.string.today_chat))
        }
    }
}

@Composable
private fun HistoryRow(row: ConversationSummary, wall: Boolean, onClick: () -> Unit) {
    val title = row.rollingSummaryPreview()?.lineSequence()?.firstOrNull()?.takeIf { it.isNotBlank() }
    val device = row.deviceName()?.takeIf { it.isNotBlank() }
    val whenCreated = runCatching {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .format(Instant.parse(row.created_at).atZone(ZoneId.systemDefault()))
    }.getOrNull() ?: label(R.string.today_time_unknown)
    val count = pluralStringResource(R.plurals.home_messages, row.message_count, row.message_count)
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = Space.lg),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        AccentDisc(DashboardIcons.MessagesSquare, MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            Text(title ?: device ?: row.agent_name.ifBlank { label(R.string.app_name) },
                style = if (wall) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(whenCreated, count, device.takeIf { title != null }).joinToString(" · "),
                style = if (wall) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.secondary)
    }
}
