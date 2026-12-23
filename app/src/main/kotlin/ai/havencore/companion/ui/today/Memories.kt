package ai.havencore.companion.ui.today

import ai.havencore.companion.HavenCoreApp
import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlin.math.roundToInt

@Composable
internal fun Memories(data: Dashboard, settings: () -> Unit) {
    val activity = LocalContext.current as Activity
    val app = (activity.application as HavenCoreApp).container
    val pairing by app.pairing.state.collectAsStateWithLifecycle()
    if (pairing.busy) return LoadingState()
    val origin = httpsOrigin(data.url)
    val id = pairing.id
    if (origin == null || id == null || pairing.origin != origin) {
        return LegacyMemories(data, settings, id != null)
    }
    val model = viewModel<MemoryViewModel>(key = "memory:$origin:$id", factory = viewModelFactory {
        initializer { MemoryViewModel(origin, id, app.pairing, app.settings) }
    })
    DisposableEffect(activity, model) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val window = activity.window
        val secure = window.attributes.flags and flag != 0
        window.addFlags(flag)
        onDispose {
            if (!secure) window.clearFlags(flag)
            if (!activity.isChangingConfigurations) model.leave()
        }
    }
    var visible by remember(model) { mutableStateOf(false) }
    LifecycleResumeEffect(model) {
        model.resume()
        visible = true
        onPauseOrDispose {
            visible = false
            model.pause()
        }
    }
    if (visible) MemoryBrowser(model, settings) {
        data.today.pause()
        data.today.refresh()
    }
}

private fun Layer.shelf() = when (this) {
    Layer.L2 -> Shelf.Episodes
    Layer.L3 -> Shelf.Summaries
    Layer.L4 -> Shelf.Persistent
}

private fun Shelf.icon() = when (this) {
    Shelf.Suggestions -> Icons.Rounded.Lightbulb
    Shelf.Episodes -> Icons.Rounded.History
    Shelf.Summaries -> Icons.Rounded.Layers
    Shelf.Persistent -> Icons.Rounded.PushPin
    Shelf.Activity -> Icons.Rounded.Timeline
}

private fun Shelf.count(stats: MemoryStats?) = when (this) {
    Shelf.Suggestions -> stats?.pending_proposals
    Shelf.Episodes -> stats?.l2_count
    Shelf.Summaries -> stats?.l3_count
    Shelf.Persistent -> stats?.l4_count
    Shelf.Activity -> null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MemoryBrowser(vm: MemoryViewModel, settings: () -> Unit, changed: () -> Unit) {
    var layers by remember { mutableStateOf(false) }
    val page = vm.page
    val focus = LocalFocusManager.current
    val searching = vm.query.isNotEmpty()
    val feedback = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    val blocked = vm.error in listOf(S.room_revoked, S.memory_denied, S.memory_old)
    BackHandler(searching && !vm.saving) { vm.type("") }
    if (blocked) {
        Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            ErrorState(label(S.home_memory), label(vm.error!!), { vm.refresh() }, Icons.Rounded.Lock, label(S.home_retry))
            TextButton(settings) { Text(label(S.today_settings)) }
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        if (!vm.saving) Search(vm.query, S.memory_search, vm::type)
        key(vm.shelf, vm.pageNumber, searching) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                if (searching) item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        Layer.entries.forEach { layer ->
                            FilterChip(layer in vm.tiers, { vm.toggle(layer) },
                                leadingIcon = if (layer in vm.tiers) ({
                                    Icon(Icons.Rounded.Check, null, Modifier.size(FilterChipDefaults.IconSize))
                                }) else null,
                                label = { Text(label(layer.shelf().title)) })
                        }
                    }
                    HavenButton({ focus.clearFocus(); vm.search() },
                        Modifier.fillMaxWidth().heightIn(min = HavenTokens.Layout.TouchTarget),
                        enabled = vm.query.isNotBlank() && !vm.loading) { Text(label(S.memory_search_button)) }
                }
                vm.success?.let { item { Banner(BannerSeverity.Info, label(it), feedback, Icons.Rounded.CheckCircle) } }
                vm.error?.let { item {
                    Banner(BannerSeverity.Warning, label(it), feedback,
                        actionLabel = label(S.today_refresh), onAction = { vm.refresh() })
                } }
                if (vm.saving || vm.loading) item {
                    Banner(BannerSeverity.Progress, label(if (vm.saving) S.memory_saving else S.home_loading), feedback)
                }
                if (page != null) {
                    item { PageHeading(vm, page, searching) }
                    if (!searching && vm.shelf == Shelf.Activity) {
                        item { ActivitySummary(page, vm.origin) }
                    } else if (page.entries.isEmpty()) item {
                        val title = when {
                            searching -> S.home_none
                            vm.shelf == Shelf.Suggestions -> S.home_no_memories
                            else -> S.memory_empty
                        }
                        EmptyState(if (searching) Icons.Rounded.SearchOff else vm.shelf.icon(), label(title))
                    }
                    items(page.entries, key = { it.id }) { entry ->
                        MemoryRow(entry) { vm.inspect(entry) }
                    }
                    if (!searching && vm.shelf == Shelf.Suggestions && page.next == null) item {
                        HorizontalDivider(Modifier.padding(vertical = Space.sm))
                        SectionTitle(S.memory_library)
                        Layer.entries.forEach { layer ->
                            LibraryLink(layer.shelf(), page.stats, vm::select)
                        }
                    }
                    if (!searching && (vm.pageNumber > 1 || page.next != null)) item {
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton({ vm.move(false) }, enabled = vm.pageNumber > 1) { Text(label(S.memory_previous)) }
                            Text(label(S.memory_page, vm.pageNumber), Modifier.padding(vertical = Space.md))
                            TextButton({ vm.move(true) }, enabled = page.next != null) { Text(label(S.memory_next)) }
                        }
                    }
                }
            }
        }
        if (!vm.saving && !WindowInsets.isImeVisible) {
            Row(Modifier.fillMaxWidth().padding(vertical = Space.sm), horizontalArrangement = Arrangement.spacedBy(Space.sm),
                verticalAlignment = Alignment.CenterVertically) {
                HavenTonalButton({ layers = true }, Modifier.weight(1f).heightIn(min = HavenTokens.Layout.TouchTarget)) {
                    Icon(Icons.Rounded.Layers, null)
                    Spacer(Modifier.width(Space.sm))
                    Text(label(S.memory_switch))
                }
                RefreshButton(vm.loading || searching && page == null) { vm.refresh() }
            }
        }
    }
    if (layers) DetailSheet({ layers = false }) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            SectionTitle(S.memory_layers)
            Shelf.entries.forEach { shelf ->
                LibraryLink(shelf, page?.stats) {
                    layers = false
                    vm.select(it)
                }
            }
            if (page?.stats == null) Text(label(S.memory_stats_missing))
            TextButton({ layers = false }, Modifier.fillMaxWidth()) { Text(label(S.home_close)) }
        }
    }
    vm.review?.let { review ->
        DetailSheet(vm::dismiss) { Review(vm, review, changed) }
    }
}

@Composable
private fun LibraryLink(shelf: Shelf, stats: MemoryStats?, select: (Shelf) -> Unit) {
    val count = shelf.count(stats)
    Row(Modifier.fillMaxWidth().clickable { select(shelf) }
        .padding(vertical = Space.md), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        val colors = MaterialTheme.colorScheme
        AccentDisc(shelf.icon(), colors.secondaryContainer, colors.onSecondaryContainer)
        Column(Modifier.weight(1f)) {
            Text(label(shelf.title), style = MaterialTheme.typography.titleMedium)
            Text(label(shelf.description), style = MaterialTheme.typography.bodyMedium, color = colors.secondary)
        }
        if (count != null) Text(count.toString(), style = MaterialTheme.typography.titleMedium)
        Icon(Icons.Rounded.ChevronRight, null)
    }
}

@Composable
private fun PageHeading(vm: MemoryViewModel, page: MemoryPage, searching: Boolean) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.padding(top = Space.sm), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        Text(label(if (searching) S.memory_results else vm.shelf.title),
            Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        val count = if (searching) page.entries.size else vm.shelf.count(page.stats)
        if (count != null) StatusPill(count.toString(), colors.primaryContainer, colors.onPrimaryContainer)
    }
    if (!searching) {
        Text(label(vm.shelf.description), Modifier.padding(top = Space.xs), color = colors.secondary,
            style = MaterialTheme.typography.bodyMedium)
        if (vm.shelf == Shelf.Persistent) {
            page.stats?.l4_est_tokens?.let {
                Text(pluralStringResource(ai.havencore.companion.R.plurals.memory_budget, it, it),
                    style = MaterialTheme.typography.bodySmall)
            }
            if (page.manage) TextButton({ vm.choose(MemoryAction.Add) }) {
                Icon(Icons.Rounded.Add, null)
                Text(label(S.memory_add))
            }
        }
    }
    if (!page.manage) Text(label(S.memory_read), Modifier.padding(top = Space.sm),
        style = MaterialTheme.typography.labelLarge, color = colors.primary)
    if (page.stats == null) Text(label(S.memory_stats_missing), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun MemoryRow(entry: MemoryEntry, inspect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shelf = entry.tier.shelf()
    HorizontalDivider()
    Row(Modifier.fillMaxWidth().clickable(onClick = inspect).padding(vertical = Space.md),
        horizontalArrangement = Arrangement.spacedBy(Space.md), verticalAlignment = Alignment.CenterVertically) {
        val suggested = entry.pending
        AccentDisc(if (suggested) Shelf.Suggestions.icon() else shelf.icon(),
            if (suggested) colors.tertiaryContainer else colors.secondaryContainer,
            if (suggested) colors.onTertiaryContainer else colors.onSecondaryContainer)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            val category = if (suggested && entry.score != null)
                label(S.today_run_metadata, label(shelf.title), label(S.memory_pending))
            else label(if (suggested) S.memory_pending else shelf.title)
            val detail = entry.score?.let { label(S.memory_score, it) }
                ?: localTime((if (suggested) entry.proposed_at else entry.timestamp).asInstant())
            Text(label(S.today_run_metadata, category, detail), style = MaterialTheme.typography.labelMedium,
                color = colors.primary)
            Text(entry.text, style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (suggested && !entry.rationale.isNullOrBlank()) Text(entry.rationale, color = colors.secondary,
                style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = colors.secondary)
    }
}

@Composable
private fun ActivitySummary(page: MemoryPage, origin: String) {
    val browser = dashboardLink(origin)
    page.phase?.let {
        Text(label(when (it.phase) {
            "learning" -> S.memory_phase_learning
            "operating" -> S.memory_phase_operating
            else -> S.today_unknown
        }), style = MaterialTheme.typography.titleMedium)
        it.since?.let { since -> Text(label(S.memory_phase_since, localTime(since.asInstant()))) }
    }
    Link(label(S.today_dashboard), Icons.Rounded.Settings, label(S.home_dashboard), true) { browser("memory") }
    if (page.runs.isNullOrEmpty()) Text(label(S.memory_no_runs))
    page.runs.orEmpty().forEach {
        HorizontalDivider(Modifier.padding(vertical = Space.md))
        Text(label(S.today_run_metadata, label(statusLabel(it.status)), localTime(it.triggered_at.asInstant())),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        it.summary?.let { text -> Text(text) }
    }
}

@Composable
private fun Review(vm: MemoryViewModel, review: MemoryReview, changed: () -> Unit) {
    val action = review.action
    val entry = review.entry
    val colors = MaterialTheme.colorScheme
    val title = when {
        review.confirming -> S.memory_confirmation
        action != null -> action.title
        entry?.pending == true -> S.today_review
        else -> checkNotNull(entry).tier.shelf().title
    }
    key(action, review.confirming) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label(title), Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge)
                IconButton(vm::dismiss) { Icon(Icons.Rounded.Close, label(S.home_close)) }
            }
            if (action == null && entry != null) {
                Text(entry.text, style = MaterialTheme.typography.bodyLarge)
                Text(label(S.today_run_metadata, label(S.memory_importance, entry.importance),
                    localTime(entry.timestamp.asInstant())), style = MaterialTheme.typography.bodySmall,
                    color = colors.secondary)
                if (entry.pending && !entry.rationale.isNullOrBlank()) {
                    Text(label(S.memory_why), color = colors.primary, style = MaterialTheme.typography.titleSmall)
                    Text(entry.rationale)
                }
                if (entry.has_sources) {
                    HavenOutlinedButton(vm::sources, enabled = !review.fetching) {
                        Text(label(if (review.sources == null) S.memory_sources else S.memory_hide))
                    }
                    if (review.fetching) Banner(BannerSeverity.Progress, label(S.home_loading))
                    if (review.unavailable) Warning(label(S.memory_failed), vm::sources)
                    review.sources?.let { result ->
                        result.sources.forEach { source ->
                            HorizontalDivider()
                            val sourceName = label(if (source.archived) S.memory_archived else S.memory_live)
                            Text(label(S.today_run_metadata, sourceName, localTime(source.timestamp.asInstant())),
                                style = MaterialTheme.typography.labelLarge, color = colors.primary)
                            Text(source.text)
                        }
                        if (result.missing > 0) Text(label(S.memory_missing, result.missing))
                    }
                } else if (entry.tier == Layer.L3) Text(label(S.memory_no_sources), color = colors.secondary)
                if (vm.page?.manage == true) {
                    val choices = when {
                        entry.pending -> listOf(MemoryAction.Approve, MemoryAction.Reject)
                        entry.tier == Layer.L4 -> listOf(MemoryAction.Edit, MemoryAction.Demote)
                        else -> listOf(MemoryAction.Delete)
                    }
                    choices.forEachIndexed { index, option ->
                        val modifier = Modifier.fillMaxWidth().heightIn(min = HavenTokens.Layout.TouchTarget)
                        if (index == 0 && option != MemoryAction.Delete) {
                            HavenButton({ vm.choose(option) }, modifier) { Text(label(option.title)) }
                        } else HavenOutlinedButton({ vm.choose(option) }, modifier) {
                            Text(label(option.title), color = if (option == MemoryAction.Delete) colors.error else colors.primary)
                        }
                    }
                } else Text(label(S.memory_read), color = colors.secondary)
            } else if (action != null) {
                if (!review.confirming) {
                    OutlinedTextField(review.draft, { vm.edit(it, review.importance) }, Modifier.fillMaxWidth(),
                        minLines = 3, maxLines = 6, label = { Text(label(S.memory_text)) },
                        isError = review.draft.length > 4000,
                        supportingText = { if (review.draft.length > 4000) Text(label(S.memory_length)) })
                    val importance = label(S.memory_importance, review.importance)
                    Text(importance)
                    Slider(review.importance.toFloat(), { vm.edit(review.draft, it.roundToInt()) },
                        Modifier.semantics { contentDescription = importance }, valueRange = 1f..5f, steps = 3)
                    HavenButton(vm::preview, Modifier.fillMaxWidth().heightIn(min = HavenTokens.Layout.TouchTarget), enabled = review.valid) { Text(label(S.memory_preview)) }
                } else {
                    Text(vm.origin, color = colors.secondary, style = MaterialTheme.typography.bodySmall)
                    if (entry != null) {
                        if (action.editing) Text(label(S.memory_current), style = MaterialTheme.typography.labelLarge)
                        Text(entry.text)
                    }
                    if (action.editing) {
                        Text(label(S.today_run_metadata, label(S.memory_new), label(S.memory_importance, review.importance)),
                            style = MaterialTheme.typography.labelLarge, color = colors.primary)
                        Text(review.draft.trim())
                    }
                    val destructive = action == MemoryAction.Delete
                    val body = if (destructive && entry?.tier == Layer.L3) S.memory_delete_summary else action.explanation
                    Banner(if (destructive) BannerSeverity.Error else BannerSeverity.Info, label(body))
                    HavenButton({ vm.confirm(changed) }, Modifier.fillMaxWidth().heightIn(min = HavenTokens.Layout.TouchTarget),
                        colors = if (destructive) ButtonDefaults.buttonColors(containerColor = colors.error,
                            contentColor = colors.onError) else null) {
                        Text(label(if (action.editing) S.memory_save else action.title))
                    }
                }
                TextButton(vm::cancel, Modifier.fillMaxWidth()) { Text(label(S.pair_cancel)) }
            }
        }
    }
}
