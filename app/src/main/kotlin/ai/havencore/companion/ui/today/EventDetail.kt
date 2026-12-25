package ai.havencore.companion.ui.today

import ai.havencore.companion.R
import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.EventLink
import ai.havencore.companion.pairing.EventReport
import ai.havencore.companion.pairing.EventSubject
import ai.havencore.companion.ui.components.Banner
import ai.havencore.companion.ui.components.BannerSeverity
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay

@Composable
internal fun EventDetail(session: EventSession) {
    val event = session.open ?: return
    val report = session.report
    val row = session.rows.find { it.id == event }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Space.md)) {
        RoutineTitle(when {
            report != null -> seenTitle(report.names, report.labels, report.state)
            row != null -> seenTitle(row.names, row.labels, row.state)
            else -> label(S.home_events)
        }, session::dismiss)
        if (session.opening) Banner(BannerSeverity.Progress, label(S.vis_loading))
        session.issue?.let { issue -> Warning(label(issue)) { session.inspect(event) } }
        if (report != null) {
            Caption(listOfNotNull(report.camera_name ?: report.camera, eventTime(report.started_at),
                eventLength(report.duration_ms).takeIf { report.duration_ms > 0 }).joinToString(" · "))
            EventClipView(session, report)
            EventVerdictView(report)
            EventSubjects(session, report)
        }
        Spacer(Modifier.height(Space.lg))
    }
}

@Composable
private fun EventClipView(session: EventSession, report: EventReport) {
    val player = session.player
    val issue = session.clipIssue
    when {
        !report.has_video -> Banner(BannerSeverity.Info,
            label(if (report.state == "empty") S.evt_no_clip_quiet else S.evt_no_clip), icon = Icons.Rounded.VideocamOff)
        issue != null -> Warning(label(issue)) { session.replay() }
        player == null -> Banner(BannerSeverity.Progress, label(S.evt_preparing))
        else -> {
            LaunchedEffect(player) {
                // A clip that never shows a picture is treated as a failed load.
                delay(20_000)
                if (!player.ready) session.stalled()
            }
            val shape = report.video?.let { it.width.toFloat() / it.height }
            if (session.full) {
                FullScreenClip(session, player, shape)
                Banner(BannerSeverity.Info, label(S.evt_fullscreen), icon = Icons.Rounded.Fullscreen)
            } else {
                // A panorama fitted to the screen width is a thin strip. Leave room to zoom into it.
                ClipViewport(session, player, shape, Modifier.fillMaxWidth().aspectRatio(16f / 9)
                    .clip(MaterialTheme.shapes.large)) { if (player.playing) player.pause() else player.play() }
                ClipControls(session, player, false)
                session.drawingNotes.forEach { Caption(label(it)) }
                Caption(label(S.evt_zoom_hint))
            }
        }
    }
}

@Composable
private fun ClipViewport(
    session: EventSession, player: EventPlayer, shape: Float?, modifier: Modifier, tap: () -> Unit,
) {
    val zoom = session.zoom
    val ratio = player.ratio.takeIf { it > 0f } ?: shape ?: (16f / 9)
    var size by remember { mutableStateOf(IntSize.Zero) }
    SideEffect { zoom.layout(size, ratio) }
    val title = label(S.evt_video)
    // The size is known only after layout, and nothing else may recompose this once it is.
    Box(modifier.background(Color.Black).onSizeChanged {
        size = it
        zoom.layout(it, ratio)
    }
        .pointerInput(zoom) { zoomGestures(zoom) }
        .pointerInput(zoom) {
            detectTapGestures(onDoubleTap = {
                zoom.toggle(it)
                session.touch()
            }, onTap = {
                tap()
                session.touch()
            })
        }.semantics { contentDescription = title }, contentAlignment = Alignment.Center) {
        player.Output(zoom, Modifier.matchParentSize())
        // Drawn in the same viewport as the picture, here and in full screen.
        session.drawing?.let {
            EventOverlayLayer(it, player, zoom, session.layers, session.highlight, Modifier.matchParentSize())
        }
        if (!player.ready || player.buffering) CircularProgressIndicator()
    }
}

/** One chip for each thing that can be drawn over this clip. Hidden when there is nothing to draw. */
@Composable
private fun LayerChips(session: EventSession, modifier: Modifier = Modifier) {
    val drawing = session.drawing ?: return
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        drawing.layers.forEach { layer ->
            val on = layer.on(session.layers)
            val state = label(if (on) S.evt_layer_on else S.evt_layer_off)
            FilterChip(on, { session.layer(layer) }, { Text(label(layer.title)) },
                Modifier.semantics { stateDescription = state },
                leadingIcon = if (on) {
                    { Icon(Icons.Rounded.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }
                } else null)
        }
    }
}

/** [wide] is full screen, where the chips share the buttons' row to leave the picture more room. */
@Composable
private fun ClipControls(session: EventSession, player: EventPlayer, wide: Boolean) {
    var position by remember(player) { mutableLongStateOf(player.position) }
    var drag by remember(player) { mutableStateOf<Float?>(null) }
    LaunchedEffect(player) {
        while (true) {
            position = player.position
            delay(250)
        }
    }
    val length = player.duration.coerceAtLeast(1)
    val seek = label(S.evt_seek)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        Text(clipClock(drag?.toLong() ?: position), style = MaterialTheme.typography.labelMedium)
        Slider((drag ?: position.toFloat()).coerceIn(0f, length.toFloat()), {
            drag = it
            session.touch()
        }, Modifier.weight(1f).semantics { contentDescription = seek }, enabled = player.duration > 0,
            valueRange = 0f..length.toFloat(), onValueChangeFinished = {
                drag?.let { player.seek(it.toLong()) }
                drag = null
            })
        Text(clipClock(player.duration), style = MaterialTheme.typography.labelMedium)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        FilledIconButton({
            if (player.playing) player.pause() else player.play()
            session.touch()
        }) {
            when {
                player.ended -> Icon(Icons.Rounded.Replay, label(S.evt_replay))
                player.playing -> Icon(Icons.Rounded.Pause, label(S.evt_pause))
                else -> Icon(Icons.Rounded.PlayArrow, label(S.evt_play))
            }
        }
        if (wide) LayerChips(session, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
        IconButton({
            session.zoom.toggle()
            session.touch()
        }) {
            if (session.zoom.zoomed) Icon(Icons.Rounded.ZoomOut, label(S.evt_fit))
            else Icon(Icons.Rounded.ZoomIn, label(S.evt_zoom))
        }
        IconButton({ session.widen(!session.full) }) {
            if (session.full) Icon(Icons.Rounded.FullscreenExit, label(S.evt_exit_fullscreen))
            else Icon(Icons.Rounded.Fullscreen, label(S.evt_fullscreen))
        }
    }
    if (!wide) LayerChips(session)
}

/** The clip alone on a dark, landscape screen. Tap to show or hide the controls. */
@Composable
private fun FullScreenClip(session: EventSession, player: EventPlayer, shape: Float?) {
    Dialog({ session.widen(false) }, DialogProperties(usePlatformDefaultWidth = false,
        decorFitsSystemWindows = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        val view = LocalView.current
        DisposableEffect(view) {
            val window = (view.parent as? DialogWindowProvider)?.window
            val bars = window?.let { WindowCompat.getInsetsController(it, view) }
            bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars?.hide(WindowInsetsCompat.Type.systemBars())
            onDispose { }
        }
        var controls by remember { mutableStateOf(true) }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            ClipViewport(session, player, shape, Modifier.fillMaxSize()) { controls = !controls }
            if (controls) Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)) {
                Column(Modifier.safeDrawingPadding().padding(horizontal = Space.lg, vertical = Space.sm)) {
                    ClipControls(session, player, true)
                }
            }
        }
    }
}

@Composable
private fun EventVerdictView(report: EventReport) {
    val verdict = report.verdict
    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            VerdictPill(verdict?.level)
            stateNote(report.state)?.let { Caption(label(it)) }
        }
        verdict?.reason?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
        val source = when (verdict?.by) {
            "rule" -> label(S.evt_by_rule)
            "model" -> label(S.evt_by_model)
            else -> null
        }
        val notes = listOfNotNull(source, if (verdict?.pictures == true) label(S.evt_pictures) else null)
        if (notes.isNotEmpty()) Caption(notes.joinToString(" · "))
        verdict?.seen?.let { Caption(label(S.evt_seen, it)) }
        if (report.stored == "share") Caption(label(S.evt_stored_share))
    }
}

@Composable
private fun EventSubjects(session: EventSession, report: EventReport) {
    val (rest, moving) = report.subjects.partition { it.static || it.ignored }
    SectionTitle(S.evt_subjects)
    if (report.subjects.isEmpty()) Caption(label(S.evt_no_subjects))
    moving.forEach { SubjectCard(session, report, it) }
    if (rest.isNotEmpty()) {
        // Parked cars and ignored areas would bury what moved.
        var show by remember(report.id) { mutableStateOf(moving.isEmpty()) }
        TextButton({ show = !show }) {
            Text(if (show) label(S.evt_hide_rest) else label(S.evt_show_rest, rest.size))
        }
        if (show) rest.forEach { SubjectCard(session, report, it) }
    }
}

private fun EventSubject.title(): String = (name
    ?: (if (label == "animal") species?.name else null)
    ?: type ?: label).let(::eventWords).replaceFirstChar { it.uppercase() }

private fun EventSubject.faceNote(): Int? = when {
    label != "person" || face_frames == null -> null
    face_frames == 0 -> S.evt_face_small
    faces.isEmpty() -> S.evt_face_none
    name != null -> null
    else -> when (face_result) {
        "unknown_person" -> S.evt_face_unknown_person
        "ambiguous_subject" -> S.evt_face_ambiguous_subject
        "conflicting_views" -> S.evt_face_conflicting_views
        "single_weak_view" -> S.evt_face_single_weak_view
        "ambiguous_identity" -> S.evt_face_ambiguous_identity
        "not_detected" -> S.evt_face_not_detected
        "service_unavailable" -> S.evt_face_service_unavailable
        else -> null
    }
}

@Composable
private fun SubjectCard(session: EventSession, report: EventReport, subject: EventSubject) {
    val colors = MaterialTheme.colorScheme
    val title = subject.title()
    // The colour of this subject's box and path. Tapping the card makes them stand out.
    val trace = session.drawing?.takeIf { session.player != null }?.trace(subject.id)
    val chosen = trace != null && session.highlight == subject.id
    val tint = trace?.let { Color(it.color) }
    var card = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(colors.surfaceContainerLow)
    if (trace != null) {
        card = card.clickable(onClickLabel = label(if (chosen) S.evt_highlight_off else S.evt_highlight),
            role = Role.Button) { session.pick(subject.id) }.semantics { selected = chosen }
    }
    if (chosen && tint != null) card = card.border(2.dp, tint, MaterialTheme.shapes.large)
    Column(card.padding(Space.md), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            if (tint != null) Box(Modifier.size(12.dp).clip(CircleShape).background(tint)
                .border(1.dp, colors.outline, CircleShape))
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
        if (chosen) Caption(label(S.evt_highlight_on))
        Caption(listOfNotNull(
            label(S.evt_in_view, ((subject.seen_ms + 500) / 1000).toInt()),
            if (subject.pieces > 1) pluralStringResource(R.plurals.evt_pieces, subject.pieces, subject.pieces) else null,
            if (subject.static) label(S.evt_still) else null,
            if (subject.ignored) label(S.evt_ignored) else null,
        ).joinToString(" · "))
        // The zone summary is the sentence the verdict was judged on.
        subject.summary?.let {
            Text(it.replaceFirstChar { c -> c.uppercase() }.trimEnd('.') + ".", style = MaterialTheme.typography.bodyMedium)
        }
        if (subject.name != null) subject.confidence?.let { Caption(label(S.evt_match, it)) }
        subject.faceNote()?.let { Caption(label(it)) }
        if (subject.label == "animal" && subject.species != null) Caption(label(when (subject.species.sure) {
            "high" -> S.evt_species_high
            "medium" -> S.evt_species_medium
            "low" -> S.evt_species_low
            else -> S.evt_species_open
        }))
        subject.carried?.let { carried ->
            Caption(label(S.evt_carried, carried.name, eventClock(carried.event)))
            LinkedEvent(session, carried.event)
        }
        subject.continues_from?.let { Neighbour(session, it, S.evt_from) }
        subject.continues_in?.let { Neighbour(session, it, S.evt_into) }
        subject.joins.forEach { Caption(it) }
        if (subject.faces.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                subject.faces.forEach { name ->
                    LaunchedEffect(report.id, name) { session.face(name) }
                    val picture = session.faces[name]
                    val face = Modifier.size(HavenTokens.Layout.TouchTarget * 1.5f).clip(MaterialTheme.shapes.medium)
                    if (picture != null) Image(picture.asImageBitmap(), label(S.evt_face, title), face)
                    else Box(face.background(colors.surfaceVariant))
                }
            }
        }
        val player = session.player
        if (player != null && !subject.static) TextButton({
            player.seek(subject.start_ms)
            player.play()
            session.touch()
        }) { Text(label(S.evt_jump, clipClock(subject.start_ms))) }
    }
}

@Composable
private fun Neighbour(session: EventSession, link: EventLink, text: Int) {
    Caption(label(text, eventClock(link.event), ((link.gap_ms + 500) / 1000).toInt()))
    LinkedEvent(session, link.event)
}

@Composable
private fun LinkedEvent(session: EventSession, event: String) {
    TextButton({ session.inspect(event) }) { Text(label(S.evt_open_linked, eventClock(event))) }
}
