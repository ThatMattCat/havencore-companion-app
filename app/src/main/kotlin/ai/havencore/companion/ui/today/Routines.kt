package ai.havencore.companion.ui.today

import ai.havencore.companion.HavenCoreApp
import ai.havencore.companion.R.string as S
import ai.havencore.companion.net.AgendaItem
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import android.app.Activity
import android.app.KeyguardManager
import android.view.WindowManager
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.delay

internal val routineButton = Modifier.fillMaxWidth().heightIn(min = HavenTokens.Layout.TouchTarget)

@Composable
internal fun PairedRoutines(
    data: Dashboard, access: AutomationAccess, initial: String? = null, close: () -> Unit = {},
) {
    val activity = LocalContext.current as Activity
    val app = (activity.application as HavenCoreApp).container
    val lock = activity.application.getSystemService(KeyguardManager::class.java)
    val vm = viewModel<AutomationViewModel>(key = "routines:${access.origin}:${access.id}", factory = viewModelFactory {
        initializer { AutomationViewModel(access, lock) }
    })
    DisposableEffect(activity, vm) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val window = activity.window
        val secure = window.attributes.flags and flag != 0
        window.addFlags(flag)
        onDispose {
            if (!secure) window.clearFlags(flag)
            if (!activity.isChangingConfigurations) vm.leave()
        }
    }
    var visible by remember(vm) { mutableStateOf(false) }
    LifecycleResumeEffect(vm, initial) {
        visible = !lock.isDeviceLocked
        if (visible) {
            vm.resume(initial)
            if (initial == null) data.today.refresh()
        }
        onPauseOrDispose {
            visible = false
            vm.pause()
        }
    }
    if (!visible) return
    val today = data.today
    val feed = today.value
    fun reload() {
        today.pause()
        today.refresh()
    }
    fun dismiss() {
        if (!vm.saving) {
            vm.dismiss()
            close()
        }
    }
    if (initial == null) {
        val page = feed?.page
        if (page == null) {
            if (today.refreshing || feed == null) LoadingState()
            else ErrorState(label(S.home_routines), label(feed.issue ?: S.auto_offline), ::reload,
                Icons.Rounded.Lock, label(S.home_retry))
            return
        }
        RoutineList(feed, page, vm, today.refreshing) {
            reload()
            vm.reload()
        }
    }
    if (vm.dialog) DetailSheet(::dismiss) {
        key(vm.command, vm.answer, vm.draft != null, vm.review, vm.saving) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.md)) {
                when {
                    vm.saving -> Banner(BannerSeverity.Progress, label(S.auto_saving))
                    vm.runId != null -> RunDetail(vm, ::dismiss, ::reload)
                    vm.task != null -> TaskDetail(vm.task!!, ::dismiss) {
                        vm.complete(it) {
                            app.reminders.refresh()
                            reload()
                        }
                    }
                    else -> ScheduleDetail(vm, feed?.page, ::dismiss, ::reload)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoutineList(
    feed: TodayFeed, page: AutomationPage, vm: AutomationViewModel, refreshing: Boolean, refresh: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val status = page.status
    val section = vm.section
    val browser = dashboardLink(feed.baseUrl)
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(automationStatus(status), style = MaterialTheme.typography.titleMedium)
                Caption(label(S.today_updated, shortTime(feed.snapshot.fetchedAt)))
            }
            RefreshButton(refreshing || vm.loading || vm.saving, refresh)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm),
            maxItemsInEachRow = if (LocalDensity.current.fontScale > 1.15f) 2 else 4) {
            RoutineSection.entries.filter { it != RoutineSection.Tasks || page.reminders }.forEach { option ->
                FilterChip(selected = section == option, onClick = { vm.select(option) },
                    label = { Text(label(option.title)) })
            }
        }
        if (vm.saving && !vm.dialog) Banner(BannerSeverity.Progress, label(S.auto_saving), live)
        if (!vm.dialog) vm.error?.let {
            Banner(BannerSeverity.Warning, label(it), live, actionLabel = label(S.today_refresh), onAction = refresh)
        }
        vm.notice?.let { Banner(BannerSeverity.Info, label(it), live) }
        if (section == RoutineSection.Activity && !vm.dialog) {
            LaunchedEffect(vm, vm.filters) {
                while (true) {
                    delay(15_000)
                    vm.reload()
                }
            }
        }
        key(section) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                when (section) {
                    RoutineSection.Agenda -> {
                        if (feed.pending.isNotEmpty()) {
                            item { SectionTitle(S.today_attention, Modifier.padding(vertical = Space.sm)) }
                            items(feed.pending) { run ->
                                Surface(shape = MaterialTheme.shapes.large, color = colors.tertiaryContainer,
                                    modifier = Modifier.fillMaxWidth().padding(bottom = Space.sm)) {
                                    Column(Modifier.padding(horizontal = Space.lg, vertical = Space.md),
                                        verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                                        val due = feed.deadline(run)
                                        Caption(if (due == null) localTime(run.triggeredAt.asInstant())
                                            else label(S.auto_by, localTime(due)), colors.onTertiaryContainer)
                                        Text(run.summary ?: label(S.today_action), style = MaterialTheme.typography.titleLarge)
                                        TextButton({ vm.inspect(run.id) }, Modifier.align(Alignment.End)) {
                                            Text(label(S.home_review), color = colors.onTertiaryContainer)
                                        }
                                    }
                                }
                            }
                        }
                        val items = page.items.filter { it.kind != "warmup" }
                        item {
                            val large = LocalDensity.current.fontScale > 1.15f
                            Row(Modifier.padding(top = Space.md, bottom = Space.sm),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    SectionTitle(S.auto_agenda)
                                    Caption(label(S.home_schedule_count, items.count { it.enabled }, items.size))
                                }
                                if (page.manage && page.reminders && !large) HavenTonalButton({ vm.edit(ScheduleDraft()) }, enabled = !vm.saving) {
                                    Text(label(S.auto_create))
                                }
                            }
                            if (page.manage && page.reminders && large) HavenTonalButton({ vm.edit(ScheduleDraft()) }, routineButton) {
                                Text(label(S.auto_create))
                            }
                            if (items.isEmpty()) EmptyState(Icons.Rounded.EventAvailable, label(S.home_no_agenda))
                        }
                        items(items, key = { it.id }) { row ->
                            val icon = when {
                                !row.enabled -> Icons.Rounded.PauseCircle
                                row.trigger != null -> Icons.Rounded.Sensors
                                row.kind == "reminder" -> Icons.Rounded.Notifications
                                else -> Icons.Rounded.Schedule
                            }
                            Link(row.title(), icon, row.caption()) { vm.open(row) }
                            HorizontalDivider(color = colors.outlineVariant)
                        }
                    }
                    RoutineSection.Activity -> {
                        item { Filters(vm) }
                        val runs = vm.history
                        if (runs == null && vm.loading) item { LoadingState() }
                        if (runs?.isEmpty() == true) item { EmptyState(Icons.Rounded.History, label(S.auto_none)) }
                        items(runs.orEmpty(), key = { it.id }) { run -> RunLink(run) { vm.inspect(run.id) } }
                    }
                    RoutineSection.Tasks -> {
                        item { Caption(label(S.auto_recent)) }
                        if (vm.tasks == null && vm.loading) item { LoadingState() }
                        if (vm.tasks?.isEmpty() == true) item { EmptyState(Icons.Rounded.Notifications, label(S.auto_no_tasks)) }
                        items(vm.tasks.orEmpty(), key = { it.task_id }) { task ->
                            Link(task.name(), if (task.state == "done") Icons.Rounded.CheckCircle else Icons.Rounded.Notifications,
                                task.caption()) { vm.task(task) }
                        }
                    }
                    RoutineSection.Engine -> item {
                        if (page.admin) {
                            HavenOutlinedButton({
                                vm.preview(ScheduleChange(if (status.paused) "resume" else "pause", revision = page.revision))
                            }, routineButton) { Text(label(if (status.paused) S.auto_resume else S.auto_pause)) }
                        }
                        status.timezone?.let { Fact(label(S.home_timezone), it) }
                        status.runsLastHour?.let { Fact(label(S.home_last_hour), it.toString()) }
                        status.hourlyCap?.let { Fact(label(S.auto_cap), it.toString()) }
                        status.deferred?.let { Fact(label(S.home_deferred), it.toString()) }
                        status.mqttConnected?.let { Fact(label(S.home_mqtt), label(if (it) S.home_connected else S.home_disconnected)) }
                        SectionTitle(S.home_sources, Modifier.padding(top = Space.lg))
                        if (page.events.isEmpty()) Text(label(S.home_no_events))
                        page.events.forEach { (source, count) -> Fact(triggerName(source), count.toString()) }
                        Link(label(S.today_dashboard), Icons.Rounded.Schedule, label(S.home_dashboard), true) { browser("autonomy") }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Caption(text: String, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.secondary) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
}

@Composable
internal fun RoutineTitle(title: String, close: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        IconButton(close) { Icon(Icons.Rounded.Close, label(S.home_close)) }
    }
}

@Composable internal fun AgendaItem.title() = name?.takeIf(String::isNotBlank) ?: label(kindLabel(kind))

@Composable
internal fun AgendaItem.caption(): String = listOfNotNull(
    label(kindLabel(kind)), if (!enabled) label(S.auto_disabled) else null,
    trigger?.let { triggerName(it) },
    nextFireAt.asInstant()?.takeIf { enabled }?.let { localTime(it) },
).joinToString(" · ")

@Composable
internal fun triggerName(source: String) = label(when (source) {
    "manual" -> S.auto_manual
    "mqtt" -> S.home_mqtt
    "webhook" -> S.auto_webhook
    "cron" -> S.auto_agenda
    else -> S.today_unknown
})

@Composable private fun PhoneTask.name() = title.ifBlank { label(S.auto_done) }
@Composable private fun PhoneTask.caption() = when (state) {
    "done" -> label(S.today_finished, localTime(completed_at.asInstant()))
    "snoozed" -> label(S.auto_snoozed, localTime(snoozed_until.asInstant()))
    else -> label(S.auto_due, localTime(created_at.asInstant()))
}

@Composable
private fun TaskDetail(task: PhoneTask, close: () -> Unit, submit: (Boolean) -> Unit) {
    RoutineTitle(task.name(), close)
    if (task.body.isNotBlank() && task.body != task.title) Text(task.body)
    Caption(task.caption())
    if (task.state != "done") HavenButton({ submit(true) }, routineButton) { Text(label(S.reminder_done)) }
    if (task.state in listOf("queued", "posted")) {
        HavenOutlinedButton({ submit(false) }, routineButton) { Text(label(S.reminder_snooze)) }
    }
}
