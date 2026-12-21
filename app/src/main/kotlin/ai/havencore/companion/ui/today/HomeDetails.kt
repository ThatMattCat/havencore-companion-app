package ai.havencore.companion.ui.today

import ai.havencore.companion.R
import ai.havencore.companion.R.string as S
import ai.havencore.companion.net.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*

@Composable
internal fun proposalCount(feed: TodayFeed): String {
    val count = feed.suggestionCount
    return pluralStringResource(R.plurals.today_proposal_count, count, count)
}

@Composable
internal fun active(active: Int, total: Int) =
    label(if (total == 0) S.home_no_devices else S.home_active, active, total)

@Composable
internal fun toolCount(count: Int) = pluralStringResource(R.plurals.home_tool_count, count, count)

@Composable
internal fun automationStatus(status: AutonomyStatus?) = label(when {
    status == null -> S.home_failed
    status.paused -> S.today_paused
    status.running -> S.today_active
    else -> S.today_stopped
})

@Composable
internal fun FeedWarning(feed: TodayFeed, failed: Boolean, retry: () -> Unit) {
    if (feed.issue != null) {
        Warning(label(feed.issue), retry)
        Spacer(Modifier.height(Space.md))
        return
    }
    val snapshot = feed.snapshot
    val missing = listOfNotNull(
        if (snapshot.status == null) label(S.today_status) else null,
        if (snapshot.awaiting == null) label(S.today_reviews) else null,
        if (!snapshot.scoped && snapshot.proposals == null) label(S.today_memories) else null,
        if (snapshot.items == null) label(S.today_agenda) else null,
        if (snapshot.recent == null) label(S.today_activity) else null,
    )
    if (failed || missing.isNotEmpty()) {
        Warning(if (failed) label(S.today_stale) else label(S.today_partial, missing.joinToString()), retry)
        Spacer(Modifier.height(Space.md))
    }
}

@Composable
internal fun SourceWarning(source: HomeSource<*>, @StringRes title: Int) {
    when {
        source.failed -> Warning(if (source.updated == null) label(S.home_failure, label(title))
            else label(S.home_stale, label(title), localTime(source.updated))) { source.refresh() }
        source.refreshing || source.value == null -> Banner(BannerSeverity.Progress, label(S.home_loading))
    }
}

@Composable
internal fun SourceHeader(source: HomeSource<*>, @StringRes title: Int, onRefresh: () -> Unit = source::refresh) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(source.updated?.let { label(S.today_updated, localTime(it)) }.orEmpty(),
            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        RefreshButton(source.refreshing, onRefresh)
    }
    val feed = source.value
    if (feed is TodayFeed) {
        FeedWarning(feed, source.failed) { source.refresh() }
    } else {
        SourceWarning(source, title)
        if (source.failed || source.refreshing) Spacer(Modifier.height(Space.md))
    }
}

@Composable
internal fun Disclosure(title: String, expanded: Boolean, toggle: () -> Unit, subtitle: String? = null) {
    val state = label(if (expanded) S.ops_expanded else S.ops_collapsed)
    val action = label(if (expanded) S.ops_hide else S.ops_show)
    Row(Modifier.fillMaxWidth().semantics { stateDescription = state }
        .clickable(onClickLabel = action, role = Role.Button, onClick = toggle)
        .heightIn(min = HavenTokens.Layout.TouchTarget).padding(vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.secondary)
        }
        Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
    }
}

@Composable
internal fun Fact(title: String, value: String) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = Space.md), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
internal fun DeviceSummary(source: HomeSource<List<Domain>>, open: (Destination) -> Unit,
                           notice: @Composable () -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        SourceHeader(source, S.home_devices)
        notice()
        Spacer(Modifier.height(Space.lg))
        source.value?.let { rows ->
            SectionTitle(S.home_ha)
            if (rows.isEmpty()) EmptyState(Icons.Rounded.Devices, label(S.home_no_devices))
            rows.sortedByDescending { it.active }.forEach { Fact(it.domain, active(it.active, it.total)) }
        }
        DestinationLink(Destination.DeviceDashboard, open)
        DestinationLink(Destination.Cameras, open)
    }
}

@Composable
internal fun Tools(source: HomeSource<ToolCatalog>, health: HomeSource<SystemHealth>) {
    var query by rememberSaveable { mutableStateOf("") }
    val catalog = source.value
    val mcp = health.value?.mcp.takeUnless { health.failed }
    val missing = if (catalog == null) emptySet() else mcp?.unavailable.orEmpty() - catalog.servers.keys
    val matches = missing.filter { it.contains(query.trim(), true) }.sorted()
    val groups = remember(catalog, query) {
        val term = query.trim()
        catalog?.servers.orEmpty().toSortedMap().mapValues { (server, entries) ->
            entries.filter { server.contains(term, true) || it.name.contains(term, true) ||
                it.description?.contains(term, true) == true }
        }.filterValues { it.isNotEmpty() }
    }
    LazyColumn {
        item {
            SourceHeader(source, S.home_tools) {
                source.refresh()
                health.refresh()
            }
            if (health.failed || !health.refreshing && mcp?.connected == null) {
                Warning(label(S.ops_status_missing), health::refresh)
            }
            if (catalog != null && catalog.total > 0) {
                Text(toolCount(catalog.total), style = MaterialTheme.typography.titleMedium)
                Search(query, S.home_find_tool) { query = it }
            }
        }
        if (mcp != null && matches.isNotEmpty()) item {
            Text(label(S.ops_missing), style = MaterialTheme.typography.titleSmall)
            matches.forEach { Fact(it, serverState(mcp, it)) }
        }
        if (catalog != null && groups.isEmpty() && (matches.isEmpty() || catalog.total == 0)) item {
            EmptyState(Icons.Rounded.Build, label(if (catalog.total == 0) S.home_no_tools else S.home_none))
        }
        groups.forEach { (server, tools) ->
            item {
                Text(label(S.today_run_metadata, server, toolCount(tools.size)),
                    Modifier.padding(vertical = Space.md).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary)
                if (mcp != null && server in mcp.unavailable) {
                    Banner(BannerSeverity.Warning, serverState(mcp, server), Modifier.padding(bottom = Space.sm))
                }
            }
            items(tools) { tool ->
                Text(tool.name, style = MaterialTheme.typography.titleMedium)
                tool.description?.takeIf(String::isNotBlank)?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
                }
                val inputs = remember(tool) { tool.inputs }
                if (inputs.isNotEmpty()) {
                    var expanded by remember(tool) { mutableStateOf(false) }
                    Disclosure(label(S.ops_inputs, tool.name), expanded, { expanded = !expanded })
                    if (expanded) inputs.forEach { (name, required) ->
                        Fact(name, label(if (required) S.ops_required else S.ops_optional))
                    } else HorizontalDivider()
                    Spacer(Modifier.height(Space.md))
                } else HorizontalDivider(Modifier.padding(vertical = Space.md))
            }
        }
    }
}

@Composable
internal fun LegacyMemories(data: Dashboard, settings: () -> Unit, mismatch: Boolean) {
    val browser = dashboardLink(data.url)
    Column(Modifier.verticalScroll(rememberScrollState())) {
        SourceHeader(data.today, S.home_memory)
        data.today.value?.let { feed ->
            if (feed.snapshot.proposals != null) {
                if (feed.proposals.isEmpty()) {
                    EmptyState(Icons.Rounded.Layers, label(S.home_no_memories))
                } else {
                    SectionTitle(S.today_review)
                    Text(proposalCount(feed), color = MaterialTheme.colorScheme.secondary)
                    Text(label(S.today_review_body), Modifier.padding(vertical = Space.md))
                    feed.proposals.forEach { memory ->
                        Text(memory.text, style = MaterialTheme.typography.titleMedium)
                        memory.rationale?.takeIf(String::isNotBlank)?.let { Text(it) }
                        memory.proposedAt.asInstant()?.let { Text(localTime(it), style = MaterialTheme.typography.bodySmall) }
                        HorizontalDivider(Modifier.padding(vertical = Space.md))
                    }
                }
            }
        }
        Banner(BannerSeverity.Info, label(if (mismatch) S.memory_origin else S.memory_pair),
            actionLabel = label(S.today_settings), onAction = settings)
        Link(label(S.today_dashboard), Icons.Rounded.Layers, label(S.home_dashboard), true) { browser("memory") }
    }
}

@Composable
internal fun LegacyRoutines(data: Dashboard) {
    val browser = dashboardLink(data.url)
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val today = data.today
    val feed = today.value
    if (feed != null) {
        (feed.pending + feed.recent).find { it.id == selected }?.let {
            TodaySheet(TodayDetail.Run(it), feed, today.failed) { selected = null }
        }
    }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        SourceHeader(today, S.home_routines) {
            today.refresh()
            data.events.refresh()
        }
        feed?.snapshot?.status?.let { status ->
            Text(automationStatus(status), style = MaterialTheme.typography.titleMedium)
            status.timezone?.let { Fact(label(S.home_timezone), it) }
            status.mqttConnected?.let { Fact(label(S.home_mqtt), label(if (it) S.home_connected else S.home_disconnected)) }
            status.runsLastHour?.let { Fact(label(S.home_last_hour), it.toString()) }
            status.deferred?.let { Fact(label(S.home_deferred), it.toString()) }
        }
        if (feed != null) {
            if (feed.pending.isNotEmpty()) SectionTitle(S.today_attention, Modifier.padding(top = Space.md))
            feed.pending.forEach { run -> RunLink(run) { selected = run.id } }
            feed.snapshot.items?.filterNot { it.kind == "warmup" }?.let { items ->
                SectionTitle(S.today_upcoming, Modifier.padding(top = Space.md))
                Text(label(S.home_schedule_count, items.count { it.enabled }, items.size))
                if (feed.upcoming.isEmpty()) Text(label(S.home_no_agenda))
                feed.upcoming.forEach { Event(it) }
            }
        }
        SectionTitle(S.home_sources, Modifier.padding(top = Space.md))
        SourceWarning(data.events, S.home_sources)
        data.events.value?.let { counts ->
            if (counts.isEmpty()) Text(label(S.home_no_events))
            counts.forEach { (source, count) -> Fact(source, count.toString()) }
        }
        if (feed != null && feed.recent.isNotEmpty()) {
            SectionTitle(S.today_recent, Modifier.padding(top = Space.md))
            feed.recent.forEach { run -> RunLink(run) { selected = run.id } }
        }
        Link(label(S.today_dashboard), Icons.Rounded.Schedule, label(S.home_dashboard), true) { browser("autonomy") }
    }
}
