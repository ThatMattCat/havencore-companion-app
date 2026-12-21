package ai.havencore.companion.ui.today

import ai.havencore.companion.R
import ai.havencore.companion.R.string as S
import ai.havencore.companion.net.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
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
                Text(label(S.today_title), style = MaterialTheme.typography.titleMedium)
                Text(today.updated?.let { label(S.today_updated, shortTime(it)) }.orEmpty(),
                    Modifier.weight(1f).padding(start = Space.sm), color = MaterialTheme.colorScheme.secondary,
                    style = MaterialTheme.typography.bodySmall)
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
                    if (feed.suggestionCount > 0) {
                        Link(label(S.today_review), Icons.Rounded.Lightbulb, proposalCount(feed)) {
                            if (feed.snapshot.scoped) open(Destination.Memory) else selected = "memories"
                        }
                    }
                    val more = feed.upcoming.drop(if (decision == null) 1 else 0)
                    if (more.isNotEmpty() || (next == null && feed.snapshot.items != null && !today.failed)) {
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
                today.failed -> ErrorState(label(S.today_unavailable), label(S.today_connection),
                    ::refresh, retryLabel = label(S.home_retry))
                else -> Banner(BannerSeverity.Progress, label(S.home_loading))
            }

            HorizontalDivider(Modifier.padding(vertical = Space.lg))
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
                SectionTitle(S.home_recent)
                SourceWarning(chats, S.home_recent)
                val rows = chats.value.orEmpty()
                if (chats.value != null && rows.isEmpty() && !chats.failed) Text(label(S.home_no_chats))
                rows.filterNot { it == featuredChat }.forEach { chat ->
                    Link(chat.title(), Icons.Rounded.ChatBubbleOutline, chat.caption()) { resume(chat.session_id) }
                }
                HorizontalDivider(Modifier.padding(vertical = Space.lg))
            }
            SectionTitle(S.home_explore)
            DestinationLink(Destination.Devices, open, data.devices.summary { domains ->
                active(domains.sumOf { it.active }, domains.sumOf { it.total })
            })
            DestinationLink(Destination.Memory, open, today.summary {
                when {
                    it.snapshot.scoped && it.snapshot.pendingCount == null -> label(S.memory_browse)
                    it.snapshot.scoped || it.snapshot.proposals != null -> proposalCount(it)
                    else -> label(S.home_failed)
                }
            })
            DestinationLink(Destination.Routines, open, today.summary { automationStatus(it.snapshot.status) })
            DestinationLink(Destination.System, open, data.health.summary {
                label(if (it.healthy) S.home_online else S.home_degraded)
            })
            DestinationLink(Destination.Tools, open, data.tools.summary { toolCount(it.total) })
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
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.extraLarge, color = colors.primaryContainer.copy(alpha = .5f),
        contentColor = colors.onBackground) {
        Box(Modifier.fillMaxWidth()) {
            Canvas(Modifier.size(HavenTokens.Hero.Disc).align(Alignment.TopEnd)) {
                val point = Offset(size.width * .64f, size.height * .36f)
                val radius = size.minDimension
                drawCircle(Brush.radialGradient(listOf(colors.primary.copy(alpha = .24f),
                    colors.primary.copy(alpha = 0f)), point, radius * .8f), radius, point)
                repeat(6) { i ->
                    drawCircle(colors.primary.copy(alpha = .42f - i * .065f),
                        radius * (.12f + i * .098f), point, style = Stroke(radius * .01f))
                }
                drawCircle(if (urgent) colors.tertiary else colors.primary, radius * .067f, point)
            }
            Column(Modifier.padding(Space.xl), verticalArrangement = Arrangement.spacedBy(Space.md)) {
                Row(Modifier.fillMaxWidth(.78f), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    StatusPill(badge, if (urgent) colors.tertiaryContainer else colors.secondaryContainer,
                        if (urgent) colors.onTertiaryContainer else colors.onSecondaryContainer)
                    if (urgent && timing != null) Text(timing, Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium)
                }
                val headline = if (LocalDensity.current.fontScale > 1.15f)
                    MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineLarge
                Text(title, Modifier.fillMaxWidth(.87f), style = headline.copy(lineBreak = LineBreak.Heading),
                    fontWeight = FontWeight.SemiBold, maxLines = 5, overflow = TextOverflow.Ellipsis)
                if (context != null) Text(context, style = MaterialTheme.typography.bodyLarge,
                    maxLines = 4, overflow = TextOverflow.Ellipsis)
                if (!urgent && timing != null) Text(timing, style = MaterialTheme.typography.labelMedium)
                Button(onClick = action) {
                    Text(label(button), Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(Space.sm))
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(ButtonDefaults.IconSize))
                }
            }
        }
    }
}
