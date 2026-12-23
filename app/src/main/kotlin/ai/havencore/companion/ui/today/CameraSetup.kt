package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType

private enum class Panel(val title: Int) {
    Profile(S.setup_profile), Inputs(S.setup_inputs), Storage(S.setup_storage),
    Geometry(S.setup_geometry), Restore(S.setup_restore), Pause(S.setup_pause),
}

private val capture = mapOf("detect_fps" to S.setup_fps, "pre_roll_s" to S.setup_pre,
    "post_roll_s" to S.setup_post, "ring_mib" to S.setup_ring)
private val retention = mapOf("known" to S.setup_known, "unidentified" to S.setup_unknown_face,
    "thumbnail" to S.setup_thumbnail, "clip" to S.setup_clip)

/** Keep text as entered until validation. An empty override means inherit. */
private class Form(val current: SetupSettings) {
    val row = current.camera
    private val original = row.draft
    var panel by mutableStateOf<Panel?>(null)
    var draft by mutableStateOf(original)
    var name by mutableStateOf("")
    var profileName by mutableStateOf("")
    var score by mutableStateOf(original.min_score?.toString().orEmpty())
    var bytes by mutableStateOf(original.max_bytes.toString())
    var overrides by mutableStateOf(original.capture.mapValues { it.value.toString() })
    var seconds by mutableStateOf(original.retention.mapValues { it.value.toString() })
    var restore by mutableStateOf<Long?>(null)
    val drawing = original.geometry?.let { Drawing(it) }
    var vertical by mutableStateOf(false)
    var offset by mutableStateOf("0.5")
    var reverse by mutableStateOf(false)

    fun bounds(key: String) = when (key) {
        "detect_fps" -> 1..row.max_fps
        "pre_roll_s" -> 0..if (row.main) 60 else 0
        "ring_mib" -> 1..256
        else -> 0..60
    }

    fun preview(): SetupChange? {
        if (!setupName.matches(name)) return null
        val change = SetupChange(row.id, current.revision, "preview", 1, name = name)
        restore?.let { return change.copy(restore = it) }
        if (profileName.isNotEmpty() && !setupName.matches(profileName)) return null
        if (score.isNotEmpty() && score.unit() == null) return null
        val values = overrides.filterValues { it.isNotEmpty() }.mapValues { (key, text) ->
            text.toIntOrNull()?.takeIf { it in bounds(key) } ?: return null
        }
        val limits = seconds.mapValues { (_, text) -> text.toIntOrNull()?.takeIf { it in 1..31536000 } ?: return null }
        val total = bytes.toLongOrNull()?.takeIf { it in 1..(1L shl 40) } ?: return null
        if (drawing?.valid == false) return null
        val walk = if (row.video) Walk(if (vertical) "y" else "x", offset.unit() ?: return null, reverse) else null
        return change.copy(replay = walk, draft = draft.copy(save_profile = profileName.ifEmpty { null },
            capture = values, min_score = score.unit(), geometry = drawing?.geometry, max_bytes = total, retention = limits))
    }
}

internal fun String.unit() = replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..1.0 }

@Composable
internal fun SetupField(title: String, value: String, error: Boolean = false,
                        numeric: Boolean = false, change: (String) -> Unit) {
    OutlinedTextField(value, { change(it.take(48)) }, Modifier.fillMaxWidth(), singleLine = true,
        isError = error, label = { Text(title) },
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Ascii))
}

@Composable
internal fun SetupCheck(title: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = change)
        .heightIn(min = Layout.TouchTarget), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        Checkbox(checked, null)
        Text(title)
    }
}

@Composable
internal fun <T> Choice(title: String, selected: T, options: List<T>, text: @Composable (T) -> String, choose: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text(title, style = MaterialTheme.typography.labelLarge)
        HavenOutlinedButton({ open = true }, Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)) {
            Text(text(selected), Modifier.weight(1f))
            Icon(Icons.Rounded.ExpandMore, title)
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { item ->
                DropdownMenuItem({ Text(text(item)) }, { open = false; choose(item) })
            }
        }
    }
}

@Composable
internal fun CameraSetup(session: SetupSession) {
    val error = session.failure
    if (error != null) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            ErrorState(label(S.setup_title), label(error), session::refresh,
                if (error == S.setup_locked || error == S.setup_denied) Icons.Rounded.Lock else Icons.Rounded.Info,
                label(S.today_refresh))
        }
        return
    }
    val ids = session.access?.config_cameras.orEmpty()
    val settings = session.settings
    if (settings == null) {
        if (session.busy || ids.isEmpty()) return LoadingState()
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Caption(label(S.setup_scope))
            ids.forEach { Link(it, Icons.Rounded.Videocam) { session.select(it) } }
        }
        return
    }
    val form = remember(settings) { Form(settings) }
    val review = session.review
    fun back() {
        session.discardReview()
        form.panel = null
    }
    BackHandler(enabled = form.panel != null || review != null) { if (!session.busy) back() }
    if (session.busy) return Banner(BannerSeverity.Progress, label(S.setup_working))
    val panel = form.panel
    key(settings, panel, review) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = Space.lg),
            verticalArrangement = Arrangement.spacedBy(Space.md)) {
            val row = form.row
            if (panel == null && review == null && ids.size > 1) {
                Choice(label(S.setup_choose), row.id, ids, { it }) { if (it != row.id) session.select(it) }
            } else Text(row.id, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            val status = when (row.effective?.enabled) {
                true -> S.setup_active
                false -> S.setup_paused
                null -> S.setup_unused
            }
            Caption(label(S.setup_revision, settings.revision, label(status)))
            Caption(label(row.sourceLabel()))
            session.notice?.let {
                Banner(if (it == S.setup_saved || it == S.setup_pause_saved) BannerSeverity.Info else BannerSeverity.Warning, label(it),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            when {
                review != null -> Review(form, review, session)
                panel == null -> Overview(form, session)
                else -> {
                    SectionTitle(panel.title)
                    when (panel) {
                        Panel.Profile -> Profile(form)
                        Panel.Inputs -> Inputs(form, session)
                        Panel.Storage -> Storage(form)
                        Panel.Geometry -> {
                            GeometryEditor(requireNotNull(form.drawing), row.host_masks, row.projected)
                            HorizontalDivider()
                            Text(label(S.setup_walk), style = MaterialTheme.typography.titleMedium)
                            Caption(label(S.setup_walk_hint))
                            SetupCheck(label(S.setup_vertical), form.vertical) { form.vertical = it }
                            SetupCheck(label(S.setup_reverse), form.reverse) { form.reverse = it }
                            SetupField(label(S.setup_offset), form.offset, form.offset.unit() == null, true) { form.offset = it }
                        }
                        Panel.Restore -> {
                            Caption(label(S.setup_restore_hint))
                            val revisions = listOf(null) + settings.history
                            Choice(label(S.setup_earlier), form.restore, revisions,
                                { it?.let { n -> label(S.setup_from, n) } ?: label(S.setup_edit) }) { form.restore = it }
                        }
                        Panel.Pause -> {
                            Banner(BannerSeverity.Warning, label(S.setup_pause_hint))
                            HavenButton(session::pause, Modifier.fillMaxWidth()) { Text(label(S.setup_stop)) }
                        }
                    }
                    HavenOutlinedButton(::back, Modifier.fillMaxWidth()) {
                        Text(label(if (panel == Panel.Pause) S.setup_cancel else S.setup_return))
                    }
                }
            }
        }
    }
}

@Composable
private fun Overview(form: Form, session: SetupSession) {
    val row = form.row
    Caption(label(S.setup_scope))
    fun show(panel: Panel) {
        session.discardReview()
        form.panel = panel
    }
    Column {
        if (form.restore == null) {
            Link(label(S.setup_profile), Icons.Rounded.Tune, form.profileName.ifEmpty { form.draft.profile }) { show(Panel.Profile) }
            form.drawing?.geometry?.let { g ->
                Link(label(S.setup_geometry), Icons.Rounded.CropFree,
                    label(S.setup_counts, g.zones.size, g.masks.size, g.lines.size)) { show(Panel.Geometry) }
            }
            Link(label(S.setup_inputs), Icons.Rounded.SettingsInputComponent,
                label(if (form.draft.listen) S.setup_listening else S.setup_muted)) { show(Panel.Inputs) }
            Link(label(S.setup_storage), Icons.Rounded.Storage) { show(Panel.Storage) }
        }
        if (form.current.history.isNotEmpty() && row.effective != null) {
            Link(label(S.setup_restore), Icons.Rounded.Restore,
                form.restore?.let { label(S.setup_from, it) }) { show(Panel.Restore) }
        }
    }
    HorizontalDivider()
    SetupField(label(S.setup_name), form.name, form.name.isNotEmpty() && !setupName.matches(form.name)) { form.name = it }
    Caption(label(S.setup_name_hint))
    val change = form.preview()
    if (change == null && setupName.matches(form.name)) Banner(BannerSeverity.Warning, label(S.setup_fix))
    HavenButton({ change?.let(session::inspect) }, Modifier.fillMaxWidth(), enabled = change != null) {
        Text(label(S.setup_preview))
    }
    if (row.effective?.enabled == true) {
        TextButton({ show(Panel.Pause) }, Modifier.fillMaxWidth()) { Text(label(S.setup_pause)) }
    }
    TextButton(session::refresh, Modifier.fillMaxWidth()) { Text(label(S.setup_reload)) }
}

@Composable
private fun Profile(form: Form) {
    Choice(label(S.setup_base), form.draft.profile, form.current.profiles, { it }) {
        form.draft = form.draft.copy(profile = it)
    }
    if (form.row.video) {
        Caption(label(S.setup_inherit))
        for ((key, name) in capture) {
            val bounds = form.bounds(key)
            val value = form.overrides[key].orEmpty()
            Caption(label(S.setup_range, bounds.first, bounds.last))
            SetupField(label(name), value,
                value.isNotEmpty() && value.toIntOrNull() !in bounds, true) {
                form.overrides = form.overrides + (key to it)
            }
        }
        SetupField(label(S.setup_score), form.score, form.score.isNotEmpty() && form.score.unit() == null, true) { form.score = it }
    }
    Caption(label(S.setup_shared))
    SetupField(label(S.setup_new_profile), form.profileName,
        form.profileName.isNotEmpty() && !setupName.matches(form.profileName)) { form.profileName = it }
}

private fun SetupCamera.sourceLabel() = when (adapter) {
    "fixture" -> S.setup_file
    "rtsp" -> S.setup_stream
    "legacy" -> S.setup_mirror
    "ha" -> S.setup_ha
    "microphone" -> S.setup_mic
    else -> S.setup_source_unknown
}

@Composable
private fun Inputs(form: Form, session: SetupSession) {
    val row = form.row
    val draft = form.draft
    if (row.adapter == "fixture" || row.adapter == "rtsp") {
        val file = row.adapter == "fixture"
        Caption(label(if (file) S.setup_file_test else S.setup_rtsp_test))
        if (row.main) SetupCheck(label(if (file) S.setup_swap_files else S.setup_swap), draft.reverse_streams) {
            session.discardReview()
            form.draft = draft.copy(reverse_streams = it)
        }
        for (role in if (row.main) listOf("sub", "main") else listOf("sub")) {
            HavenOutlinedButton({
                session.inspect(SetupChange(row.id, form.current.revision, "test", 1, draft, role = role))
            }, Modifier.fillMaxWidth()) {
                Text(label(when (role) {
                    "main" -> if (file) S.setup_file_main else S.setup_test_main
                    else -> if (file) S.setup_file_sub else S.setup_test_sub
                }))
            }
        }
        session.tested?.let {
            val input = if (!draft.reverse_streams) it.role else if (it.role == "main") "sub" else "main"
            Banner(BannerSeverity.Info, label(S.setup_size, it.role, label(row.sourceLabel()), input, it.width, it.height))
        }
    } else Caption(label(S.setup_no_streams))
    if (row.inputs.any { it.label == "main" || it.label == "sub" }) Caption(label(S.setup_ha_status))
    for (input in row.inputs) {
        val roles = listOf("main", "sub")
        val selected = draft.ha_inputs.find { it.id == input.id }?.label
        fun assign(value: String?) {
            val others = draft.ha_inputs.filterNot { it.id == input.id || value in roles && it.label == value }
            form.draft = draft.copy(ha_inputs = if (value == null) others else others + input.copy(label = value))
        }
        if (input.label in roles) {
            Choice(input.id, selected, listOf(null) + roles, { it ?: label(S.visit_off) }, ::assign)
        } else SetupCheck(label(visitLabel(input.label)) + " · " + input.id, selected != null) {
            assign(if (it) input.label else null)
        }
    }
    if (row.microphone) {
        SetupCheck(label(S.setup_listen), draft.listen) { form.draft = draft.copy(listen = it) }
        Caption(label(S.setup_sound_hint))
        for (sound in row.sounds) SetupCheck(label(visitLabel(sound)), sound in draft.sounds) {
            form.draft = draft.copy(sounds = if (it) draft.sounds + sound else draft.sounds - sound)
        }
    } else Caption(label(S.setup_no_mic))
}

@Composable
private fun Storage(form: Form) {
    Caption(label(S.setup_allowance))
    SetupField(label(S.setup_bytes), form.bytes, form.bytes.toLongOrNull() !in 1..(1L shl 40), true) { form.bytes = it }
    Caption(label(S.setup_expiry))
    for ((kind, title) in retention) {
        val value = form.seconds.getValue(kind)
        SetupField(label(title), value, value.toIntOrNull() !in 1..31536000, true) {
            form.seconds = form.seconds + (kind to it)
        }
    }
}

@Composable
private fun Review(form: Form, preview: SetupPreview, session: SetupSession) {
    SectionTitle(S.setup_review)
    Text(form.name, style = MaterialTheme.typography.titleMedium)
    form.restore?.let { Text(label(S.setup_from, it)) }
    val impact = when {
        !preview.after.enabled -> S.setup_will_pause
        preview.keep_readers -> S.setup_keep
        else -> S.setup_restart
    }
    Banner(BannerSeverity.Info, label(impact))
    if (form.row.adapter == "rtsp" && preview.after.enabled && !preview.keep_readers) {
        Caption(label(S.setup_rtsp_publish))
    }
    if (preview.may_uncover) Banner(BannerSeverity.Warning, label(S.setup_exposed))
    if (preview.mask_changed) Banner(BannerSeverity.Warning, label(S.setup_mask_changed))
    if (preview.after.listen) Banner(BannerSeverity.Warning, label(S.setup_listening))
    if (form.restore == null && form.profileName.isNotBlank()) Caption(label(S.setup_shared))
    if (form.restore == null && form.drawing?.geometry != form.row.draft.geometry) {
        val geometry = requireNotNull(form.drawing).geometry
        Caption(label(S.setup_changes))
        val previous = form.row.draft.geometry
        if (previous != null) {
            Text(label(S.setup_before), style = MaterialTheme.typography.titleMedium)
            GeometrySummary(previous, form.row.host_masks, form.row.projected)
        }
        Text(label(S.setup_after), style = MaterialTheme.typography.titleMedium)
        GeometrySummary(geometry, form.row.host_masks, form.row.projected)
    }
    preview.replay?.let { replay ->
        SectionTitle(S.setup_walk)
        Caption(label(S.setup_walk_hint))
        WalkSummary(S.setup_before, replay.before)
        WalkSummary(S.setup_after, replay.after)
    }
    SectionTitle(S.setup_examples)
    Caption(label(S.setup_before) + " · " + preview.previous_examples.joinToString().ifEmpty { label(S.setup_none) })
    Caption(label(S.setup_after) + " · " + preview.examples.joinToString().ifEmpty { label(S.setup_none) })
    SectionTitle(S.setup_values)
    val old = preview.before?.let { values(it) }.orEmpty()
    for ((name, value) in values(preview.after)) {
        val previous = old[name]
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            Text(label(name), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(if (previous == value) value else label(S.setup_difference, previous ?: label(S.setup_none), value),
                Modifier.weight(1f), color = if (previous == value) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.primary)
        }
    }
    Caption(label(S.setup_expiry))
    if (preview.blocked) Banner(BannerSeverity.Warning, label(S.setup_blocked))
    else HavenButton(session::publish, Modifier.fillMaxWidth()) { Text(label(S.setup_publish)) }
    HavenOutlinedButton(session::discardReview, Modifier.fillMaxWidth()) { Text(label(S.setup_return)) }
}

@Composable
private fun values(row: Effective): Map<Int, String> {
    @Composable fun flag(value: Boolean) = label(if (value) S.visit_on else S.visit_off)
    val result = linkedMapOf(
        S.setup_active to flag(row.enabled), S.setup_base to row.profile,
        S.setup_inputs to row.inputs.joinToString().ifEmpty { label(S.setup_none) },
        S.setup_swap to flag(row.reverse_streams), S.setup_listen to flag(row.listen),
        S.setup_sounds to row.sounds.map { label(visitLabel(it)) }.joinToString().ifEmpty { label(S.setup_none) },
        S.setup_bytes to row.max_bytes.toString(), S.setup_known to row.known_seconds.toString(),
        S.setup_unknown_face to row.unidentified_seconds.toString(), S.setup_thumbnail to row.thumbnail_seconds.toString(),
        S.setup_clip to row.clip_seconds.toString(),
    )
    val video = mapOf("detect_fps" to row.detect_fps, "pre_roll_s" to row.pre_roll_s,
        "post_roll_s" to row.post_roll_s, "ring_mib" to row.ring_mib, "min_score" to row.min_score)
    for ((key, v) in video) if (v != null) {
        val origin = when (row.origins[key]) {
            "profile" -> S.setup_base
            "camera" -> S.setup_override
            else -> S.setup_default
        }
        result[capture[key] ?: S.setup_score] = "$v · " + label(origin)
    }
    return result
}

@Composable
private fun WalkSummary(title: Int, result: WalkResult?) {
    Text(label(title), style = MaterialTheme.typography.titleMedium)
    if (result == null) return Caption(label(S.setup_paused))
    Caption(label(S.setup_sample, result.samples, result.masked, result.outside))
    if (result.facts.isEmpty()) Caption(label(S.setup_none))
    result.facts.forEach {
        val action = when (it.kind) {
            "entry" -> S.visit_enter
            "exit" -> S.visit_exit
            "crossing" -> S.visit_cross
            "stop" -> S.visit_stop
            else -> S.visit_dwell
        }
        val direction = when (it.direction) {
            "negative_to_positive" -> label(S.visit_positive)
            "positive_to_negative" -> label(S.visit_negative)
            else -> null
        }
        Text(listOfNotNull(label(S.visit_duration, it.at_ms / 1000.0), label(action), it.line ?: it.zone,
            direction, it.duration_ms?.let { duration -> label(S.visit_duration, duration / 1000.0) }).joinToString(" · "))
    }
}
