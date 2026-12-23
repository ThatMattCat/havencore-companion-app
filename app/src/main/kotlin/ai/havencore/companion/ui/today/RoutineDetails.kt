package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.Role
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private fun title(action: String) = when (action) {
    "enable" -> S.auto_enable
    "disable" -> S.auto_disable
    "edit" -> S.auto_edit
    "delete" -> S.auto_delete
    "run" -> S.auto_run
    "pause" -> S.auto_pause
    "resume" -> S.auto_resume
    else -> S.auto_save
}

@Composable
internal fun ScheduleDetail(
    vm: AutomationViewModel, page: AutomationPage?, close: () -> Unit, changed: () -> Unit,
) {
    val change = vm.command
    val item = vm.item
    val draft = vm.draft
    val timezone = page?.status?.timezone ?: "UTC"
    when {
        change != null -> {
            RoutineTitle(label(S.auto_confirm), close)
            Text(change.name ?: item?.title() ?: label(title(change.action)), style = MaterialTheme.typography.titleMedium)
            Text(label(when (change.action) {
                "create" -> S.auto_private
                "edit" -> S.auto_unchanged
                "delete" -> S.auto_delete_note
                "run" -> S.auto_run_note
                "pause", "resume" -> S.auto_global
                else -> S.auto_scope
            }))
            change.next_fire_at.asInstant()?.let {
                Text(label(if (change.one_shot) S.auto_once else S.auto_repeat), style = MaterialTheme.typography.titleSmall)
                Text(change.cron.orEmpty())
                val server = runCatching { it.atZone(ZoneId.of(timezone)) }.getOrNull()
                if (server != null) Caption(label(S.auto_server,
                    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).format(server) + " " + timezone))
                Caption(label(S.auto_local, localTime(it)))
            }
            HavenButton({ vm.change(changed) }, routineButton,
                colors = if (change.action == "delete") ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError
                ) else null) {
                Text(label(if (change.action == "edit") S.auto_save else title(change.action)))
            }
            TextButton({ vm.preview(null) }, routineButton) { Text(label(S.pair_cancel)) }
        }
        draft != null -> ScheduleEditor(vm, draft, timezone, close)
        item != null -> {
            RoutineTitle(item.title(), close)
            Text(item.caption())
            item.level?.let { level ->
                Caption(label(S.auto_level, label(when (level) {
                    "observe" -> S.auto_observe
                    "notify" -> S.auto_notify
                    "speak" -> S.auto_speak
                    "act" -> S.auto_act
                    else -> S.today_unknown
                })))
            }
            item.cron?.let { Caption(label(S.today_run_metadata, it, timezone)) }
            item.lastFiredAt.asInstant()?.let { Caption(label(S.auto_last, localTime(it))) }
            if (item.config?.once == true) Text(label(S.auto_once))
            if (item.actions.isEmpty()) Caption(label(S.auto_read_only))
            for (action in listOf("edit", "enable", "disable", "run", "delete")) {
                if (action !in item.actions || action == "run" && page?.status?.paused != false) continue
                HavenOutlinedButton({
                    if (action == "edit") vm.edit(ScheduleDraft(item))
                    else vm.preview(ScheduleChange(action, item.id, item.revision))
                }, routineButton) {
                    Text(label(title(action)), color = if (action == "delete") MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleEditor(vm: AutomationViewModel, draft: ScheduleDraft, timezone: String, close: () -> Unit) {
    val focus = LocalFocusManager.current
    RoutineTitle(label(if (draft.item == null) S.auto_create else S.auto_edit), close)
    OutlinedTextField(draft.name, { vm.edit(draft.copy(name = it.take(120))) }, Modifier.fillMaxWidth(),
        enabled = !vm.loading, singleLine = true, label = { Text(label(if (draft.item == null) S.auto_message else S.auto_name)) })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        listOf("0 9 * * *" to S.auto_morning, "0 18 * * 1-5" to S.auto_week).forEach { (cron, title) ->
            FilterChip(draft.cron == cron, { vm.edit(draft.copy(cron = cron)) }, { Text(label(title)) })
        }
    }
    OutlinedTextField(draft.cron, { vm.edit(draft.copy(cron = it.take(96))) }, Modifier.fillMaxWidth(),
        enabled = !vm.loading, singleLine = true, label = { Text(label(S.auto_cron, timezone)) },
        supportingText = { Text(label(S.auto_pattern)) })
    if (draft.item == null) {
        Row(Modifier.fillMaxWidth().toggleable(draft.once, role = Role.Checkbox) { vm.edit(draft.copy(once = it)) }
            .minimumInteractiveComponentSize(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            Checkbox(draft.once, null)
            Text(label(S.auto_once))
        }
    }
    vm.error?.let { Banner(BannerSeverity.Warning, label(it)) }
    HavenButton({ focus.clearFocus(); vm.forecast() }, routineButton, enabled = draft.ready && !vm.loading) {
        Text(label(if (vm.loading) S.home_loading else S.auto_preview))
    }
}

@Composable
internal fun RunDetail(vm: AutomationViewModel, close: () -> Unit, changed: () -> Unit) {
    val answer = vm.answer
    val colors = MaterialTheme.colorScheme
    RoutineTitle(label(when (answer) {
        true -> S.auto_confirm_yes
        false -> S.auto_confirm_no
        null -> S.auto_trace
    }), close)
    if (vm.loading) Banner(BannerSeverity.Progress, label(S.home_loading))
    val id = vm.runId ?: return
    vm.error?.let {
        Banner(BannerSeverity.Warning, label(it), actionLabel = label(S.today_refresh), onAction = { vm.inspect(id) })
    }
    val review = vm.review ?: return
    val run = review.run
    val waiting = run.status == "awaiting_confirmation"
    if (answer == null) {
        StatusPill(label(statusLabel(run.status)), if (waiting) colors.tertiaryContainer else colors.secondaryContainer,
            if (waiting) colors.onTertiaryContainer else colors.onSecondaryContainer)
        Text(run.summary ?: label(kindLabel(run.kind)), style = MaterialTheme.typography.titleLarge)
        if (run.response == "approved") Caption(label(S.auto_approved))
        val source = run.source?.let { triggerName(it) } ?: label(kindLabel(run.kind))
        Caption(label(S.today_run_metadata, source, localTime(run.triggeredAt.asInstant())))
        run.delivery?.let { Caption(label(S.auto_via, it)) }
        run.scheduledFor.asInstant()?.let { Text(label(S.today_scheduled_for, localTime(it))) }
        run.completedAt.asInstant()?.let { Caption(label(S.today_finished, localTime(it))) }
        run.error?.takeIf { it.isNotBlank() }?.let { Banner(BannerSeverity.Error, it) }
        if (run.status == "error" && run.response == "approved") Banner(BannerSeverity.Warning, label(S.auto_readback))
    } else Text(label(S.auto_only))
    if (waiting) review.deadline.asInstant()?.let { Text(label(S.auto_by, localTime(it)), color = colors.primary) }
    if (review.evidence.isNotEmpty()) {
        Text(label(S.auto_evidence), style = MaterialTheme.typography.titleMedium)
        review.evidence.forEach { (key, value) ->
            Column {
                Text(label(S.auto_condition, key, label(if (value.state == "on") S.room_on else S.room_off)))
                Caption(label(S.today_updated, localTime(value.updated.asInstant())))
            }
        }
    }
    run.steps.orEmpty().forEachIndexed { index, step ->
        HorizontalDivider()
        Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            val args = step.args.orEmpty()
            val state = (args["state"] as? JsonPrimitive)?.content
            val light = (args["entity_id"] as? JsonPrimitive)?.content
            val direct = step.tool == "ha_control_light" && state in listOf("on", "off") && light != null
            val action = if (direct) label(if (state == "on") S.auto_light_on else S.auto_light_off, light.orEmpty())
                else step.tool ?: label(S.today_action)
            Text(label(S.auto_step, index + 1, action), style = MaterialTheme.typography.titleMedium)
            Caption(label(if (step.outcome == "pending") S.auto_step_pending else statusLabel(step.outcome)))
            step.rationale?.takeIf(String::isNotBlank)?.let { Text(it) }
            if (direct) Caption(step.tool.orEmpty())
            args.forEach { (name, value) -> Caption(label(S.today_run_metadata, name, value.toString())) }
            step.error?.let { Banner(BannerSeverity.Error, it) }
            step.result?.let {
                Text(label(S.auto_result), color = colors.primary, style = MaterialTheme.typography.titleSmall)
                val fields = runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull()
                if (fields.isNullOrEmpty()) Caption(it)
                else fields.forEach { (name, value) -> Caption(label(S.today_run_metadata, name, value.toString())) }
            }
        }
    }
    when {
        vm.expired -> Banner(BannerSeverity.Warning, label(S.auto_check),
            actionLabel = label(S.today_refresh), onAction = { vm.inspect(id) })
        answer != null -> {
            HavenButton({ vm.decide(changed) }, routineButton) { Text(label(if (answer) S.auto_approve else S.auto_decline)) }
            TextButton({ vm.choose(null) }, routineButton) { Text(label(S.pair_cancel)) }
        }
        waiting -> {
            review.blocked?.let {
                Banner(BannerSeverity.Info, label(when (it) {
                    "grant" -> S.auto_decision_grant
                    "paused" -> S.auto_paused
                    "expired" -> S.auto_expired
                    "conditions" -> S.auto_unavailable
                    "legacy" -> S.auto_legacy
                    else -> S.auto_unsupported
                }))
            }
            if (review.proof != null) {
                if (review.blocked == null && review.evidence.isNotEmpty()) {
                    HavenButton({ vm.choose(true) }, routineButton) { Text(label(S.auto_approve)) }
                }
                HavenOutlinedButton({ vm.choose(false) }, routineButton) { Text(label(S.auto_decline)) }
            }
            TextButton({ vm.inspect(id) }, routineButton) { Text(label(S.today_refresh)) }
        }
        else -> TextButton(close, routineButton) { Text(label(S.home_close)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Filters(vm: AutomationViewModel) {
    val filters = vm.filters
    var expanded by remember { mutableStateOf(filters != RunFilters()) }
    Column {
        Caption(label(S.auto_latest))
        TextButton({ expanded = !expanded }) {
            Icon(Icons.Rounded.FilterList, null)
            Text(label(S.auto_filter), Modifier.padding(start = Space.sm))
        }
        if (!expanded) return@Column
        @Composable fun options(title: Int, values: List<String>, current: String?,
                                name: @Composable (String) -> String, apply: (String?) -> Unit) {
            Text(label(title), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                values.forEach { value ->
                    FilterChip(current == value, { apply(value.takeUnless { it == current }) }, { Text(name(value)) })
                }
            }
        }
        options(S.auto_kind, listOf("routine", "reminder", "act", "watch", "watch_llm", "briefing",
            "anomaly_sweep", "memory_review", "warmup"), filters.kind,
            { label(kindLabel(it)) }) { vm.select(RoutineSection.Activity, filters.copy(kind = it)) }
        options(S.auto_status, listOf("ok", "error", "scheduled", "awaiting_confirmation", "confirmation_denied",
            "confirmation_timeout", "skipped_quiet_hours", "rate_limited"), filters.status,
            { label(statusLabel(it)) }) { vm.select(RoutineSection.Activity, filters.copy(status = it)) }
        options(S.auto_source, listOf("cron", "manual", "mqtt", "webhook"), filters.source,
            { triggerName(it) }) { vm.select(RoutineSection.Activity, filters.copy(source = it)) }
        TextButton({ vm.select(RoutineSection.Activity) }) { Text(label(S.auto_clear)) }
    }
}
