package ai.havencore.companion.ui.history

import ai.havencore.companion.R
import ai.havencore.companion.net.ConversationSummary
import ai.havencore.companion.net.deviceName
import ai.havencore.companion.net.rollingSummaryPreview
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.DashboardIcons
import ai.havencore.companion.ui.theme.HavenDarkColors
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
                        itemsIndexed(page.rows, key = { _, row -> row.id }) { index, row ->
                            if (index == 1 && !wall) {
                                Text(label(R.string.history_earlier),
                                    Modifier.padding(top = Space.xl).semantics { heading() },
                                    style = MaterialTheme.typography.titleLarge)
                            }
                            val latest = !wall && index == 0
                            HistoryRow(row, wall, latest) { onOpen(row.session_id) }
                            if (!latest) HorizontalDivider()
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
private fun HistoryRow(row: ConversationSummary, wall: Boolean, latest: Boolean, onClick: () -> Unit) {
    val title = row.rollingSummaryPreview()?.lineSequence()?.firstOrNull()?.takeIf { it.isNotBlank() }
    val device = row.deviceName()?.takeIf { it.isNotBlank() }
    val whenCreated = runCatching {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .format(Instant.parse(row.created_at).atZone(ZoneId.systemDefault()))
    }.getOrNull() ?: label(R.string.today_time_unknown)
    val count = pluralStringResource(R.plurals.home_messages, row.message_count, row.message_count)
    val name = title ?: device ?: row.agent_name.ifBlank { label(R.string.app_name) }
    val metadata = listOfNotNull(count, device.takeIf { title != null }).joinToString(" · ")
    if (latest) {
        LatestConversation(name, "$whenCreated\n$metadata", onClick)
        return
    }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = Space.lg),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        AccentDisc(DashboardIcons.MessagesSquare, MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            Text(name,
                style = if (wall) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("$whenCreated · $metadata",
                style = if (wall) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.secondary)
    }
}

@Composable
private fun LatestConversation(title: String, details: String, open: () -> Unit) {
    val ink = HavenDarkColors
    val type = MaterialTheme.typography
    val large = LocalDensity.current.fontScale > 1.2f
    Surface(onClick = open, modifier = Modifier.fillMaxWidth().padding(top = Space.lg),
        color = ink.background, contentColor = ink.onBackground, shape = MaterialTheme.shapes.large,
        border = BorderStroke(HavenTokens.Layout.Border, ink.tertiary.copy(.24f))) {
        Box {
            Image(painterResource(R.drawable.cabin_desk), null, Modifier.matchParentSize(),
                alignment = Alignment.CenterEnd, contentScale = ContentScale.Crop)
            val width = if (large) .8f else .66f
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                0f to ink.background.copy(.94f), width - .15f to ink.background.copy(.82f),
                width to ink.background.copy(.62f), 1f to ink.background.copy(.02f))))
            Column(Modifier.fillMaxWidth(width).padding(start = Space.lg, top = Space.lg, bottom = Space.lg),
                verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Text(label(R.string.history_latest), style = type.labelMedium, color = ink.tertiary)
                Text(title, style = if (large) type.titleLarge else type.headlineMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(details, style = type.bodySmall, color = ink.inverseSurface)
                Row(Modifier.padding(top = Space.sm), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    Text(label(R.string.history_continue), style = type.labelLarge)
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(Space.xl))
                }
            }
        }
    }
}
