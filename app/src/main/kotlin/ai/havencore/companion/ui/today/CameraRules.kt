package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale

private val modes = listOf("home", "away", "sleeping", "unknown")
private val objects = listOf("person", "vehicle", "animal", "package")
private val activities = objects + listOf("motion", "doorbell", "contact", "knock", "bark", "impact",
    "alarm", "horn", "glass_break", "loud_change")
private val terms = mapOf(
    "home" to S.rules_home, "away" to S.rules_away, "sleeping" to S.rules_sleeping, "unknown" to S.rules_unknown,
    "missing" to S.rules_missing, "conflict" to S.rules_conflict, "stale" to S.rules_stale,
    "future" to S.rules_future, "unavailable" to S.rules_unavailable, "on" to S.visit_on, "off" to S.visit_off,
    "known" to S.rules_known, "unresolved" to S.rules_unresolved, "notify" to S.rules_notify,
    "ignore" to S.rules_ignore, "history" to S.rules_history, "digest" to S.rules_digest,
    "priority" to S.rules_priority, "quiet" to S.rules_quiet, "entry" to S.visit_enter, "exit" to S.visit_exit,
    "stop" to S.visit_stop, "crossing" to S.visit_cross, "dwell" to S.visit_dwell,
    "negative_to_positive" to S.visit_positive, "positive_to_negative" to S.visit_negative,
    "matched" to S.rules_match, "lower_rank" to S.rules_lower, "lower_urgency" to S.rules_urgency,
    "later_rule" to S.rules_later, "mode" to S.rules_modes, "presence" to S.rules_presence,
    "count" to S.rules_count, "identity" to S.rules_identity, "zone" to S.rules_zone,
    "line" to S.rules_line, "object" to S.rules_class, "sound" to S.rules_sound, "sensor" to S.rules_sensor,
    "class" to S.rules_class, "contact" to S.visit_contact, "schedule" to S.rules_when,
)

@Composable private fun term(value: String?) = label(if (value == null) S.rules_any else terms[value] ?: S.rules_unknown)

private enum class RulesPanel { Overview, Timing, Edit, Consent }
private class RulesDraft(initial: RulePolicy?) {
    var panel by mutableStateOf(RulesPanel.Overview)
    var policy by mutableStateOf(initial)
    var index by mutableIntStateOf(0)
    var at by mutableStateOf("2030-01-10 23:00")
    fun update(row: CameraRule) {
        val p = policy ?: return
        policy = p.copy(rules = p.rules.toMutableList().apply { set(index, row) })
    }
}

@Composable
internal fun CameraRules(session: RuleSession) {
    val error = session.failure
    if (error != null) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            ErrorState(label(S.rules_title), label(error), session::refresh,
                if (error == S.rules_denied || error == S.setup_locked) Icons.Rounded.Lock else Icons.Rounded.Info,
                label(S.today_refresh))
        }
        return
    }
    val ids = session.access?.cameras.orEmpty()
    val current = session.current
    if (current == null) {
        if (session.busy || ids.isEmpty()) return LoadingState()
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Caption(label(S.rules_dry))
            ids.forEach { Link(it, Icons.Rounded.Videocam) { session.select(it) } }
        }
        return
    }
    val form = remember(current) { RulesDraft(current.settings) }
    val review = session.review
    fun back() {
        session.discard()
        form.panel = RulesPanel.Overview
    }
    BackHandler(form.panel != RulesPanel.Overview || review != null) { if (!session.busy) back() }
    if (session.busy) return Banner(BannerSeverity.Progress, label(S.setup_working))
    val policy = form.policy
    val consent = current.opted_in
    key(current, form.panel, review) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(bottom = Space.lg),
            verticalArrangement = Arrangement.spacedBy(Space.md)) {
            Text(label(S.rules_header, current.camera, current.revision), style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary)
            Caption(label(if (policy == null) S.rules_consent_only else S.rules_dry))
            session.notice?.let {
                Banner(if (it == S.rules_invalid || it == S.rules_saved_draft) BannerSeverity.Warning else BannerSeverity.Info, label(it),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            when {
                review != null && policy != null -> ReviewCases(review, policy, session)
                form.panel == RulesPanel.Consent -> {
                    Banner(BannerSeverity.Warning, label(S.rules_confirm, current.camera))
                    HavenButton(session::consent, Modifier.fillMaxWidth()) {
                        Text(label(if (consent == true) S.rules_decline else S.rules_accept))
                    }
                }
                form.panel == RulesPanel.Edit && policy != null -> EditRule(form, policy)
                form.panel == RulesPanel.Timing && policy != null -> {
                    SectionTitle(S.rules_timing)
                    Caption(label(S.rules_time_help))
                    SetupField(label(S.rules_tz), policy.timezone) { form.policy = policy.copy(timezone = it) }
                    NumberField(S.rules_fresh, policy.presence_max_age_s, 1..86400) {
                        form.policy = policy.copy(presence_max_age_s = it)
                    }
                    WindowEditor(S.rules_sleep, policy.sleep) { form.policy = policy.copy(sleep = it) }
                    WindowEditor(S.rules_quiet_hours, policy.quiet_hours) { form.policy = policy.copy(quiet_hours = it) }
                }
                else -> {
                    if (ids.size > 1) Choice(label(S.setup_choose), current.camera, ids, { it }) {
                        if (it != current.camera) session.select(it)
                    }
                    if (consent != null) Link(label(S.rules_invite), Icons.Rounded.Notifications,
                        label(if (consent) S.rules_on else S.rules_off)) { form.panel = RulesPanel.Consent }
                    if (policy != null) Overview(form, policy, current.camera, session)
                    HavenOutlinedButton(session::refresh, Modifier.fillMaxWidth()) { Text(label(if (policy == null) S.today_refresh else S.setup_reload)) }
                }
            }
            if (review != null || form.panel != RulesPanel.Overview) {
                HavenOutlinedButton(::back, Modifier.fillMaxWidth()) {
                    Text(label(if (form.panel == RulesPanel.Consent) S.setup_cancel else S.setup_return))
                }
            }
        }
    }
}

@Composable
private fun Overview(form: RulesDraft, p: RulePolicy, camera: String, session: RuleSession) {
    Link(label(S.rules_timing), Icons.Rounded.Schedule,
        p.timezone + " · " + label(S.rules_quiet_hours) + " " +
            (p.quiet_hours?.let { "${it.start} – ${it.end}" } ?: label(S.visit_off))) { form.panel = RulesPanel.Timing }
    HorizontalDivider()
    SectionTitle(S.rules_activity)
    Caption(label(S.rules_explain))
    Column {
        p.rules.forEachIndexed { i, rule ->
            Link(rule.id, Icons.Rounded.Tune, label(visitLabel(rule.conditions.activity)) + " · " + term(rule.action.outcome)) {
                form.index = i
                form.panel = RulesPanel.Edit
            }
        }
    }
    if (p.rules.size < 128) HavenOutlinedButton({
        val n = (1..129).first { n -> p.rules.none { it.id == "person_$n" } }
        form.index = p.rules.size
        form.policy = p.copy(rules = p.rules + CameraRule(camera, "person_$n"))
        form.panel = RulesPanel.Edit
    }, Modifier.fillMaxWidth()) { Text(label(S.rules_add)) }
    HorizontalDivider()
    SectionTitle(S.rules_test)
    Caption(label(S.rules_help))
    if (p.rules.isNotEmpty()) Choice(label(S.rules_test), form.index, p.rules.indices.toList(),
        { p.rules[it].id }) { form.index = it }
    val instant = runCatching { Instant.parse(form.at.replace(' ', 'T') + ":00Z") }.getOrNull()
    SetupField(label(S.rules_instant), form.at, instant == null) { form.at = it }
    HavenButton({ session.preview(p, RuleSample(p.rules.getOrNull(form.index)?.id, instant.toString())) },
        Modifier.fillMaxWidth(), enabled = instant != null) { Text(label(S.rules_compare)) }
}

@Composable
private fun NumberField(title: Int, value: Int, range: IntRange, change: (Int) -> Unit) {
    SetupField(label(title), if (value < 0) "" else value.toString(), value !in range, true) {
        change(it.toIntOrNull() ?: -1)
    }
}

@Composable
private fun WindowEditor(title: Int, window: RuleWindow?, update: (RuleWindow?) -> Unit) {
    SetupCheck(label(title), window != null) { update(if (it) RuleWindow() else null) }
    if (window == null) return
    fun invalid(text: String) = text.length != 5 || window.start == window.end ||
        runCatching { LocalTime.parse(text) }.isFailure
    SetupField(label(S.rules_start), window.start, invalid(window.start)) { update(window.copy(start = it)) }
    SetupField(label(S.rules_end), window.end, invalid(window.end)) { update(window.copy(end = it)) }
    Column {
        (0..6).forEach { day ->
            SetupCheck(DayOfWeek.of(day + 1).getDisplayName(TextStyle.FULL, Locale.getDefault()), day in window.days) {
                update(window.copy(days = if (it) window.days + day else window.days - day))
            }
        }
    }
}

@Composable
private fun Optional(title: Int, value: String?, options: List<String>, select: (String?) -> Unit) {
    Choice(label(title), value, listOf(null) + options, { term(it) }, select)
}

@Composable
private fun EditRule(form: RulesDraft, p: RulePolicy) {
    val r = p.rules[form.index]
    val w = r.conditions
    fun apply(conditions: RuleWhen) = form.update(r.copy(conditions = conditions))
    SectionTitle(S.rules_edit)
    SetupField(label(S.rules_id), r.id, !setupName.matches(r.id)) { form.update(r.copy(id = it)) }
    Caption(label(S.setup_name_hint))
    Choice(label(S.rules_class), w.activity, activities, { label(visitLabel(it)) }) {
        val tracked = it in objects
        form.update(r.copy(zone = r.zone.takeIf { tracked }, conditions = w.copy(activity = it,
            identity = w.identity.takeIf { _ -> it == "person" }, count = w.count.takeIf { tracked },
            line = w.line.takeIf { tracked }, direction = w.direction.takeIf { tracked },
            event = w.event.takeIf { tracked }, dwell_s = w.dwell_s.takeIf { tracked })))
    }
    Choice(label(S.rules_action), r.action.outcome, listOf("history","quiet","ignore","digest","notify","priority"),
        { term(it) }) {
        val action = if (it == "priority") RuleAction("notify", "high") else RuleAction(it)
        form.update(r.copy(action = action, cooldown_s = if (action.kind == "notify") r.cooldown_s else 0))
    }
    NumberField(S.rules_rank, r.rank, 0..1000) { form.update(r.copy(rank = it)) }
    if (r.action.kind == "notify") NumberField(S.rules_cooldown, r.cooldown_s, 0..86400) {
        form.update(r.copy(cooldown_s = it))
    }
    SectionTitle(S.rules_modes)
    Column {
        modes.forEach { m -> SetupCheck(term(m), m in w.modes) { apply(w.copy(modes = if (it) w.modes + m else w.modes - m)) } }
    }
    SectionTitle(S.rules_conditions)
    Optional(S.rules_presence, w.presence, listOf("home","away","missing","conflict","stale","future","unavailable")) {
        apply(w.copy(presence = it))
    }
    Optional(S.visit_contact, w.contact, listOf("on","off","missing","conflict")) { apply(w.copy(contact = it)) }
    if (w.activity == "person") Optional(S.rules_identity, w.identity, listOf("known","unresolved")) { apply(w.copy(identity = it)) }
    if (w.activity in objects) {
        SetupField(label(S.rules_count), w.count?.toString().orEmpty(), w.count != null && w.count !in 1..512, true) {
            apply(w.copy(count = if (it.isEmpty()) null else it.toIntOrNull() ?: 0))
        }
        val movement = w.event ?: when {
            w.line != null -> "crossing"
            w.dwell_s != null -> "dwell"
            else -> null
        }
        Optional(S.rules_movement, movement, listOf("entry","exit","stop","dwell","crossing")) { kind ->
            form.update(r.copy(zone = if (kind == null || kind == "crossing") null else r.zone.orEmpty(),
                conditions = w.copy(line = if (kind == "crossing") w.line.orEmpty() else null, direction = null,
                    dwell_s = if (kind == "dwell") 30 else null, event = kind?.takeIf { it !in listOf("dwell","crossing") })))
        }
        r.zone?.let { zone -> SetupField(label(S.rules_zone), zone, !setupName.matches(zone)) { form.update(r.copy(zone = it)) } }
        w.dwell_s?.let { seconds -> NumberField(S.rules_dwell, seconds, 1..3600) { apply(w.copy(dwell_s = it)) } }
        if (w.line != null) {
            SetupField(label(S.rules_line), w.line, !setupName.matches(w.line)) { apply(w.copy(line = it)) }
            Optional(S.rules_direction, w.direction, listOf("negative_to_positive","positive_to_negative")) {
                apply(w.copy(direction = it))
            }
        }
    }
    WindowEditor(S.rules_when, w.schedule) { apply(w.copy(schedule = it)) }
    if (form.index > 0) HavenOutlinedButton({
        val rows = p.rules.toMutableList()
        rows.removeAt(form.index)
        form.index--
        rows.add(form.index, r)
        form.policy = p.copy(rules = rows)
    }, Modifier.fillMaxWidth()) { Text(label(S.rules_move)) }
    TextButton({
        form.policy = p.copy(rules = p.rules.filterIndexed { i, _ -> i != form.index })
        form.index = 0
        form.panel = RulesPanel.Overview
    }, Modifier.fillMaxWidth()) { Text(label(S.rules_remove), color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun outcomeLabel(result: RuleResult) =
    if (result.effective == result.outcome) term(result.effective)
    else if (result.facts_blocked) label(S.rules_no_facts, term(result.effective))
    else label(S.rules_held, term(result.effective), term(result.outcome))

@Composable
private fun ReviewCases(review: RuleReview, policy: RulePolicy, session: RuleSession) {
    SectionTitle(S.rules_review)
    val missing = review.unsupported
    if (missing == null) {
        Banner(BannerSeverity.Warning, label(S.rules_unchecked))
    } else if (missing.isNotEmpty()) {
        Banner(BannerSeverity.Warning, label(S.rules_blocked))
        policy.rules.forEach { rule ->
            missing[rule.id]?.let { reason ->
                val detail = when (reason) {
                    "dwell" -> label(S.rules_timer, rule.zone.orEmpty(), rule.conditions.dwell_s ?: 0)
                    "zone" -> rule.zone.orEmpty()
                    "line" -> rule.conditions.line.orEmpty()
                    else -> term(reason)
                }
                Caption(label(S.rules_unsupported, rule.id, detail))
            }
        }
    }
    var expanded by remember { mutableStateOf<String?>(null) }
    review.cases.forEach { row ->
        Link(term(row.case), Icons.Rounded.Timeline,
            label(S.rules_delta, outcomeLabel(row.before), outcomeLabel(row.after))) {
            expanded = row.case.takeUnless { expanded == row.case }
        }
        if (expanded == row.case) {
            Caption(label(S.rules_example, outcomeLabel(row.after)))
            val facts = row.after.facts
            Caption(label(S.rules_facts, label(visitLabel(facts.label)), facts.count?.toString() ?: label(S.setup_none),
                facts.identity?.let { term(it) } ?: label(S.setup_none), term(facts.contact)))
            facts.spatial.forEach { f ->
                Caption(listOfNotNull(term(f.kind), f.zone, f.line, f.direction?.let { term(it) },
                    f.duration_ms?.let { label(S.rules_duration, it / 1000) }).joinToString(" · "))
            }
            for ((title, result) in listOf(S.setup_before to row.before, S.setup_after to row.after)) {
                Text(label(title) + " · " + (result.rule_id ?: label(S.rules_default)) + " · " + outcomeLabel(result),
                    style = MaterialTheme.typography.titleMedium)
                Caption(label(S.rules_context, result.household.local, term(result.household.mode),
                    term(result.household.presence)))
                if (result.quiet) Caption(label(S.rules_quiet_hours))
                result.checks.forEach { check ->
                    val reason = if (check.reason in listOf("matched","lower_rank","lower_urgency","later_rule")) term(check.reason)
                        else label(S.rules_miss, term(check.reason))
                    Caption(label(S.rules_check, check.rule_id, check.rank, reason, check.remaining_s, check.cooldown_s))
                }
            }
        }
        HorizontalDivider()
    }
    val example = review.cases.firstOrNull { it.case == expanded } ?: review.cases.firstOrNull()
    example?.let {
        Caption(term(it.case) + " · " + (it.after.rule_id ?: label(S.rules_default)) + " · " + outcomeLabel(it.after))
    }
    Caption(label(if (missing?.isEmpty() == true) S.rules_activation else S.rules_draft_only))
    HavenButton({ session.confirm() }, Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)) { Text(label(S.rules_save)) }
}
