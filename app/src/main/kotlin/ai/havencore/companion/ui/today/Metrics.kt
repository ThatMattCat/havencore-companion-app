package ai.havencore.companion.ui.today

import ai.havencore.companion.R
import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.DashboardIcons
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
private fun elapsed(ms: Int) =
    if (ms < 1000) label(S.ops_ms, ms) else label(S.ops_seconds, ms / 1000.0)

@Composable
private fun turns(count: Int) = pluralStringResource(R.plurals.ops_turns, count, count)

@Composable
private fun tokens(read: Long, written: Long): String {
    val numbers = NumberFormat.getIntegerInstance()
    return label(S.ops_cache_counts, numbers.format(read), numbers.format(written))
}

@Composable
internal fun MetricsPage(url: String, settings: () -> Unit) {
    var revision by remember { mutableIntStateOf(0) }
    val state = operation(url, revision) { metrics() }
    val report = state.result
    if (report == null) {
        val issue = state.issue
        if (issue == null) {
            Column(Modifier.fillMaxSize().semantics { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                LoadingState(Modifier.size(HavenTokens.Hero.InnerDisc))
                Text(label(S.ops_loading), style = MaterialTheme.typography.bodyMedium)
            }
            return
        }
        val setup = issue == S.ops_pair || issue == S.room_revoked
        val access = setup || issue == S.ops_locked || issue == S.ops_denied
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            EmptyState(if (access) Icons.Rounded.Lock else Icons.Rounded.Insights,
                label(if (access) S.ops_access else S.ops_report), label(issue))
            HavenButton(onClick = { if (setup) settings() else revision++ }) {
                Text(label(if (setup) S.today_settings else S.home_retry))
            }
            Spacer(Modifier.height(Space.xxl))
        }
        return
    }
    val summary = report.summary
    val tools = report.tools
    val recent = report.turns
    val devices = remember(report) {
        recent.orEmpty().groupBy { it.device_name?.takeUnless(String::isBlank) }
            .entries.sortedByDescending { it.value.size }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.xxl)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label(S.today_updated, localTime(state.updated)), Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                RefreshButton(false) { revision++ }
            }
            if (summary == null) Warning(label(S.ops_no_history)) { revision++ }
            else ActivitySummary(summary)
        }
        item {
            SectionTitle(S.ops_tool_title, Modifier.padding(vertical = Space.lg))
            when {
                tools == null -> Warning(label(S.ops_no_usage)) { revision++ }
                tools.isEmpty() -> Text(label(S.ops_no_calls))
                else -> tools.forEach { tool ->
                    val calls = pluralStringResource(R.plurals.ops_calls, tool.count, tool.count)
                    Fact(tool.name, label(S.today_run_metadata, calls, label(S.ops_mean, elapsed(tool.avg_ms))))
                }
            }
        }
        item {
            SectionTitle(S.ops_device_title, Modifier.padding(top = Space.lg, bottom = Space.sm))
            when {
                recent == null -> Warning(label(S.ops_no_devices)) { revision++ }
                recent.isEmpty() -> Text(label(S.ops_no_turns))
                else -> {
                    Text(label(S.ops_sample, turns(recent.size)), color = MaterialTheme.colorScheme.secondary)
                    devices.forEach { (device, rows) ->
                        val mean = rows.map { it.total_ms }.average().roundToInt()
                        val last = rows.maxOf { requireNotNull(it.created_at.asInstant()) }
                        Fact(device ?: label(S.ops_anonymous),
                            label(S.today_run_metadata, turns(rows.size), label(S.ops_mean, elapsed(mean))) +
                                "\n" + label(S.ops_last_seen, localTime(last)))
                    }
                    SectionTitle(S.ops_recent, Modifier.padding(top = Space.lg))
                }
            }
        }
        items(recent.orEmpty()) { turn -> TurnDetail(turn) }
    }
}

// Match ActivityChart.svelte's horizontal tangents. The paired reader validates
// 14 consecutive daily totals. Keep the full set available as text below the plot.
@Composable
private fun ActivityChart(days: List<DailyActivity>, peak: Int) {
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxWidth().padding(Space.sm).height(HavenTokens.Hero.InnerDisc)) {
        val step = size.width / days.lastIndex
        val unit = HavenTokens.Layout.Border.toPx()
        val points = days.mapIndexed { i, day ->
            Offset(i * step, size.height * (1f - day.turns.toFloat() / peak.coerceAtLeast(1)))
        }
        repeat(5) {
            val y = size.height * it / 4
            drawLine(colors.outlineVariant, Offset(0f, y), Offset(size.width, y), unit)
        }
        val curve = Path().apply {
            moveTo(0f, points.first().y)
            points.zipWithNext { a, b ->
                cubicTo(a.x + step * .42f, a.y, b.x - step * .42f, b.y, b.x, b.y)
            }
        }
        drawPath(curve, colors.primary, style = Stroke(unit * 2))
        curve.lineTo(size.width, size.height)
        curve.lineTo(0f, size.height)
        curve.close()
        drawPath(curve, Brush.verticalGradient(listOf(colors.primary.copy(.36f), colors.primary.copy(0f))))
        points.forEach { drawCircle(colors.primary, unit * 2, it) }
        drawCircle(colors.primary.copy(.22f), unit * 7, points.last())
        drawCircle(colors.primary, unit * 4, points.last())
    }
}

@Composable
private fun ActivitySummary(summary: Performance) {
    val colors = MaterialTheme.colorScheme
    val days = summary.per_day
    val peak = days.maxBy { it.turns }
    val date = remember { DateTimeFormatter.ofPattern("MMM d") }
    fun day(item: DailyActivity) = date.format(LocalDate.parse(item.day))
    var daily by remember(summary) { mutableStateOf(false) }
    Surface(shape = MaterialTheme.shapes.medium, color = colors.surface,
        border = BorderStroke(HavenTokens.Layout.Border, colors.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(Space.lg)) {
            Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                AccentDisc(DashboardIcons.Activity, colors.primaryContainer, colors.onPrimaryContainer)
                Text(label(S.ops_today), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(days.last().turns.toString(), style = MaterialTheme.typography.headlineLarge, color = colors.primary)
            }
            Text(label(S.ops_history), Modifier.padding(top = Space.md).semantics { heading() },
                style = MaterialTheme.typography.titleSmall)
            if (peak.turns > 0) {
                Text(label(S.ops_peak, turns(peak.turns), day(peak)), style = MaterialTheme.typography.bodySmall,
                    color = colors.secondary)
            }
            ActivityChart(days, peak.turns)
            HorizontalDivider()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(day(days.first()), style = MaterialTheme.typography.labelMedium)
                Text(day(days.last()), style = MaterialTheme.typography.labelMedium)
            }
            Disclosure(label(S.ops_dates), daily, { daily = !daily })
            if (daily) days.asReversed().forEach { Fact(it.day, turns(it.turns)) }
        }
    }
    SectionTitle(S.ops_speed, Modifier.padding(top = Space.lg, bottom = Space.xs))
    if (summary.turns == 0) {
        Text(label(S.ops_no_week))
        return
    }
    Text(turns(summary.turns), color = colors.secondary, style = MaterialTheme.typography.bodyMedium)
    Fact(label(S.ops_average), elapsed(summary.avg_total_ms))
    Fact(label(S.ops_model_time), elapsed(summary.avg_llm_ms))
    Fact(label(S.ops_p95), elapsed(summary.p95_total_ms))
    val rate = summary.cache_hit_rate
    Fact(label(S.ops_cache), if (rate == null) label(S.ops_no_cache)
        else NumberFormat.getPercentInstance().apply { minimumFractionDigits = 1 }.format(rate))
    if (rate != null) Fact(label(S.ops_tokens),
        tokens(summary.cache_read_total, summary.cache_create_total))
}

@Composable
private fun TurnDetail(turn: TurnTime) {
    var expanded by remember(turn) { mutableStateOf(false) }
    Disclosure(turn.device_name?.takeUnless(String::isBlank) ?: label(S.ops_anonymous), expanded,
        { expanded = !expanded }, label(S.today_run_metadata, localTime(turn.created_at.asInstant()), elapsed(turn.total_ms)))
    if (expanded) {
        Fact(label(S.ops_model), elapsed(turn.llm_ms))
        Fact(label(S.ops_tool_time), elapsed(turn.tool_ms_total))
        Fact(label(S.ops_iterations), turn.iterations.toString())
        turn.tool_calls.forEach { Fact(it.name, elapsed(it.ms)) }
        Fact(label(S.ops_tokens), tokens(turn.cache_read_tokens, turn.cache_creation_tokens))
    } else HorizontalDivider()
}
