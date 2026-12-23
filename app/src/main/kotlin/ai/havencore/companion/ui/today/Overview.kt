package ai.havencore.companion.ui.today

import ai.havencore.companion.R
import ai.havencore.companion.R.string as S
import ai.havencore.companion.net.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.*
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.LineBreak
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Overview(
    data: Dashboard,
    pins: List<Destination>,
    editPin: (Destination, Boolean) -> Unit,
    open: (Destination) -> Unit,
    resume: (String) -> Unit,
) {
    val today = data.today
    val feed = today.value
    val chats = data.conversations
    val refreshing = today.refreshing
    fun refresh() = data.sources.forEach { it.refresh() }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    if (data.access != null && selected != null) {
        PairedRoutines(data, data.access, selected) { selected = null }
    } else if (feed != null) {
        (feed.pending + feed.recent).find { it.id == selected }?.let {
            TodaySheet(TodayDetail.Run(it), feed, today.failed) { selected = null }
        }
        if (selected == "memories" && feed.proposals.isNotEmpty()) {
            TodaySheet(TodayDetail.Memories, feed, today.failed) { selected = null }
        }
    }

    PullToRefreshBox(refreshing && feed != null, ::refresh, Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = Space.sm)) {
                    SectionTitle(S.today_title)
                    today.updated?.let {
                        Text(label(S.today_updated, shortTime(it)), color = MaterialTheme.colorScheme.secondary,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                RefreshButton(refreshing, ::refresh)
                TextButton(onClick = { open(Destination.History) }) { Text(label(S.today_history)) }
            }
            val latest = chats.value?.firstOrNull()
            val quiet = feed != null && !today.failed && feed.pending.isEmpty() &&
                feed.upcoming.isEmpty() && feed.snapshot.items != null && feed.snapshot.awaiting != null &&
                (feed.snapshot.proposals != null || feed.snapshot.pendingCount != null) && feed.suggestionCount == 0 &&
                feed.snapshot.status != null && feed.snapshot.recent != null
            val featuredChat = latest?.takeIf { quiet && !chats.failed }
            when {
                feed != null -> {
                    FeedWarning(feed, today.failed) { today.refresh() }
                    val decision = feed.pending.firstOrNull()
                    val next = feed.upcoming.firstOrNull()
                    when {
                        decision != null -> Decision(feed, decision, today.failed) { selected = decision.id }
                        next != null -> Spotlight(
                            label(if (today.failed) S.home_saved else S.home_due),
                            next.title(), localTime(next.due), S.home_routines,
                        ) { open(Destination.Routines) }
                        featuredChat != null -> Spotlight(
                            label(S.home_quiet), featuredChat.title(), featuredChat.caption(), S.home_resume,
                        ) { resume(featuredChat.session_id) }
                        quiet -> Spotlight(label(S.home_quiet), label(S.today_clear),
                            label(S.today_clear_body), S.today_chat) { open(Destination.NewChat) }
                    }
                    feed.pending.drop(1).forEach { run -> RunLink(run) { selected = run.id } }
                }
                today.failed -> ErrorState(label(S.today_unavailable), label(S.today_connection),
                    ::refresh, retryLabel = label(S.home_retry))
                else -> Banner(BannerSeverity.Progress, label(S.home_loading))
            }

            OverviewTiles(data, open) { selected = "memories" }
            if (feed != null) {
                val more = feed.upcoming.drop(if (feed.pending.isEmpty()) 1 else 0)
                if (more.isNotEmpty() || (feed.upcoming.isEmpty() && feed.snapshot.items != null && !today.failed)) {
                    Panel {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionTitle(S.today_upcoming, Modifier.weight(1f))
                            TextButton(onClick = { open(Destination.Routines) }) { Text(label(S.home_routines)) }
                        }
                        if (more.isEmpty()) {
                            Text(label(S.home_no_agenda), color = MaterialTheme.colorScheme.secondary)
                        }
                        more.take(2).forEach { Event(it) }
                    }
                }
            }
            Spacer(Modifier.height(Space.md))
            if (pins.isNotEmpty()) {
                SectionTitle(S.home_pinned)
                pins.forEachIndexed { index, item ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { DestinationLink(item, open) }
                        if (index > 0) IconButton(onClick = { editPin(item, true) }) {
                            Icon(Icons.Rounded.VerticalAlignTop, label(S.home_first, label(item.title)))
                        }
                        IconButton(onClick = { editPin(item, false) }) {
                            Icon(Icons.Rounded.PushPin, label(S.home_unpin, label(item.title)))
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = Space.lg))
            }
            if (featuredChat == null || chats.value.orEmpty().size > 1) {
                Panel {
                    SectionTitle(S.home_recent)
                    SourceWarning(chats, S.home_recent)
                    val rows = chats.value.orEmpty()
                    if (chats.value != null && rows.isEmpty() && !chats.failed) Text(label(S.home_no_chats))
                    rows.filterNot { it == featuredChat }.forEach { chat ->
                        Link(chat.title(), DashboardIcons.MessagesSquare, chat.caption()) { resume(chat.session_id) }
                    }
                }
            }
            ServiceLink(data.health) { open(Destination.System) }
            if (feed != null && feed.recent.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = Space.lg))
                SectionTitle(S.today_recent)
                if (today.failed) Text(label(S.home_stale, label(S.today_recent), localTime(today.updated)))
                feed.recent.forEach { run -> RunLink(run) { selected = run.id } }
            }
        }
    }
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        border = BorderStroke(HavenTokens.Layout.Border, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(horizontal = Space.lg, vertical = Space.md), content = content)
    }
}

@Composable
private fun ServiceLink(source: HomeSource<SystemHealth>, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tone = when {
        source.failed || source.value == null -> colors.secondary
        source.value?.healthy == true -> colors.mint
        else -> colors.tertiary
    }
    Surface(open, Modifier.fillMaxWidth().padding(top = Space.md), shape = MaterialTheme.shapes.medium,
        border = BorderStroke(HavenTokens.Layout.Border, colors.outlineVariant)) {
        Row(Modifier.padding(Space.md), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            Icon(DashboardIcons.ShieldCheck, null, tint = colors.primary)
            Text(label(S.home_system), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            StatusPill(source.summary { label(if (it.healthy) S.home_online else S.home_degraded) },
                tone.copy(alpha = .09f), tone)
        }
    }
}

private data class SummaryTile(
    val destination: Destination,
    val tone: Color,
    val count: Int?,
    val detail: String,
    val title: Int = destination.title,
)

// Each tile uses the same independent result as the corresponding destination.
// A missing count (including a withheld private count) must never look like zero.
@Composable
private fun OverviewTiles(data: Dashboard, open: (Destination) -> Unit, review: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val today = data.today
    val feed = today.value?.takeUnless { today.failed }
    val suggestions = feed?.snapshot?.pendingCount ?: feed?.snapshot?.proposals?.let { feed.suggestionCount }
    val devices = data.devices.value?.takeUnless { data.devices.failed }
    val tools = data.tools.value?.takeUnless { data.tools.failed }
    val pending = suggestions != null && suggestions > 0
    val tiles = listOf(
        SummaryTile(Destination.Devices, colors.blue, devices?.sumOf { it.total },
            data.devices.summary { domains ->
                val active = domains.sumOf { it.active }
                pluralStringResource(R.plurals.home_currently_active, active, active)
            }),
        SummaryTile(Destination.Memory, colors.primary, suggestions, today.summary {
            when {
                suggestions != null -> label(S.home_to_review)
                it.snapshot.scoped -> label(S.memory_browse)
                else -> label(S.home_failed)
            }
        }, if (pending) S.today_review else S.home_memory),
        SummaryTile(Destination.Routines, colors.tertiary, feed?.snapshot?.items?.size,
            today.summary { if (it.snapshot.items == null) label(S.home_failed) else automationStatus(it.snapshot.status) },
            S.home_agenda),
        SummaryTile(Destination.Tools, colors.mint, tools?.total, data.tools.summary {
            pluralStringResource(R.plurals.home_server_count, it.servers.size, it.servers.size)
        }),
    )
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = Space.md)) {
        val columns = if (maxWidth / LocalDensity.current.fontScale < HavenTokens.Layout.StatPairMin) 1 else 2
        Column(verticalArrangement = Arrangement.spacedBy(Space.md)) {
            for (pair in tiles.chunked(columns)) {
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                    for (tile in pair) Stat(tile) {
                        if (tile.destination == Destination.Memory && pending && feed?.snapshot?.scoped == false)
                            review()
                        else open(tile.destination)
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.Stat(tile: SummaryTile, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick, Modifier.weight(1f).fillMaxHeight(), shape = MaterialTheme.shapes.medium,
        border = BorderStroke(HavenTokens.Layout.Border, colors.outlineVariant)) {
        Column(Modifier.padding(Space.md), verticalArrangement = Arrangement.spacedBy(Space.sm, Alignment.Bottom)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                AccentDisc(tile.destination.icon, tile.tone.copy(alpha = .13f), tile.tone)
                Text(label(tile.title), style = MaterialTheme.typography.labelLarge)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                if (tile.count != null) Text(tile.count.toString(), style = MaterialTheme.typography.headlineSmall)
                Text(tile.detail, style = MaterialTheme.typography.bodySmall, color = colors.secondary)
            }
        }
    }
}

@Composable
private fun <T : Any> HomeSource<T>.summary(describe: @Composable (T) -> String): String {
    val current = value
    return when {
        failed -> label(S.home_failed)
        current != null -> describe(current)
        else -> label(S.home_loading)
    }
}

@Composable
internal fun shortTime(instant: Instant): String {
    val date = instant.atZone(ZoneId.systemDefault())
    return if (date.toLocalDate() == LocalDate.now())
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(date) else localTime(instant)
}

private fun ConversationSummary.title() = rollingSummaryPreview()?.lineSequence()?.firstOrNull()
    ?.take(96)?.takeIf(String::isNotBlank) ?: deviceName() ?: agent_name.ifBlank { session_id.takeLast(8) }

@Composable
private fun ConversationSummary.caption() = label(S.today_run_metadata, localTime(created_at.asInstant()),
    pluralStringResource(R.plurals.home_messages, message_count, message_count))

@Composable
private fun Upcoming.title() = item.name?.takeIf(String::isNotBlank) ?: label(kindLabel(item.kind))

@Composable
internal fun Event(event: Upcoming) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        AccentDisc(if (event.item.kind == "reminder") Icons.Rounded.NotificationsNone else Icons.Rounded.Schedule,
            colors.secondaryContainer, colors.onSecondaryContainer)
        Column {
            Text(event.title(), style = MaterialTheme.typography.bodyLarge)
            Text(shortTime(event.due), style = MaterialTheme.typography.labelLarge, color = colors.secondary)
        }
    }
}

@Composable
private fun AutonomyRun.title() = summary?.takeIf(String::isNotBlank) ?: label(kindLabel(kind))

@Composable
internal fun RunLink(run: AutonomyRun, review: () -> Unit) {
    Link(run.title(), Icons.Rounded.History, label(S.today_run_metadata,
        label(statusLabel(run.status)), localTime(run.triggeredAt.asInstant())), onClick = review)
}

@Composable
private fun Decision(feed: TodayFeed, run: AutonomyRun, stale: Boolean, review: () -> Unit) {
    val deadline = feed.deadline(run)
    val timing = when {
        stale || deadline == null -> label(S.home_requested, run.triggeredAt.asInstant()?.let { shortTime(it) } ?: label(S.today_time_unknown))
        deadline <= Instant.now() -> label(S.home_lapsed)
        else -> label(S.home_due_at, shortTime(deadline))
    }
    val evidence = run.steps?.firstOrNull { !it.rationale.isNullOrBlank() }?.rationale
    Spotlight(label(if (stale) S.home_saved else S.today_attention), run.title(),
        evidence, S.home_review, urgent = !stale, timing = timing, action = review)
}

@Composable
private fun Spotlight(
    badge: String,
    title: String,
    context: String?,
    button: Int,
    urgent: Boolean = false,
    timing: String? = null,
    action: () -> Unit,
) {
    // Text sits over the same twilight illustration in both appearance modes.
    val ink = HavenDarkColors
    val type = MaterialTheme.typography
    Surface(shape = MaterialTheme.shapes.large, color = ink.background, contentColor = ink.onBackground,
        border = BorderStroke(HavenTokens.Layout.Border, ink.primary.copy(alpha = .22f))) {
        Box(Modifier.fillMaxWidth()) {
            Image(painterResource(R.drawable.haven), contentDescription = null, modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop, alignment = BiasAlignment(.24f, 0f))
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                0f to ink.background.copy(.88f), .6f to ink.background.copy(.62f), 1f to ink.background.copy(.08f))))
            Column(Modifier.padding(Space.lg), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    StatusPill(badge, if (urgent) ink.tertiaryContainer else ink.primaryContainer,
                        if (urgent) ink.onTertiaryContainer else ink.onPrimaryContainer)
                    if (urgent && timing != null) Text(timing, Modifier.weight(1f), style = type.labelMedium)
                }
                val headline = if (LocalDensity.current.fontScale > 1.15f) type.headlineSmall else type.headlineMedium
                Text(title, Modifier.fillMaxWidth(.8f), style = headline.copy(lineBreak = LineBreak.Heading),
                    fontWeight = FontWeight.SemiBold, maxLines = 5, overflow = TextOverflow.Ellipsis)
                if (context != null) Text(context, Modifier.fillMaxWidth(.78f), style = type.bodyMedium,
                    maxLines = 4, overflow = TextOverflow.Ellipsis)
                if (!urgent && timing != null) Text(timing, style = type.labelMedium)
                HavenButton(onClick = action, colors = ButtonDefaults.buttonColors(ink.primary, ink.onPrimary)) {
                    Text(label(button), Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(Space.sm))
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(ButtonDefaults.IconSize))
                }
            }
        }
    }
}
