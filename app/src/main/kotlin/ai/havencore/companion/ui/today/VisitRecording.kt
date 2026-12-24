package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import kotlin.math.roundToInt

private val control = Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)
private val announce = Modifier.semantics { liveRegion = LiveRegionMode.Polite }

@Composable
internal fun RecordingPanel(
    session: VisitSession, visit: VisitDetail, numbers: Map<String, Int>,
    video: @Composable (RecordingPlayback, () -> Unit, () -> Unit, @Composable BoxScope.() -> Unit) -> Unit =
        { view, ended, error, overlay -> RecordingVideo(view, ended, error, overlay) },
) {
    val ref = visit.recording ?: return
    if (!session.recordingOpen) {
        Link(label(S.recording_open), Icons.Rounded.Movie,
            label(S.recording_summary, timestamp(ref.review_at), ref.duration_ms / 1000.0), onClick = session::openRecording)
        return
    }
    DisposableEffect(session) {
        // Scrolling past the player must not resume private media on return.
        onDispose { if (session.recordingOpen) session.closeMedia() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label(S.recording_title), Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleMedium)
            IconButton({ session.closeMedia() }, Modifier.size(Layout.TouchTarget)) {
                Icon(Icons.Rounded.Close, label(S.recording_close))
            }
        }
        val view = session.recording
        if (view == null) {
            Banner(BannerSeverity.Progress, label(S.recording_check), announce)
            return@Column
        }
        val busy = session.checkingRecording
        val mode = view.mode
        val index = view.index
        val position = view.frame ?: view.target
        var preview by remember(view) { mutableStateOf<Int?>(null) }
        val labels = remember(view, position) {
            if (mode.overview) emptyList() else index.labelsAt(position)
        }
        val gap = if (view.part == null) index.gaps.find { position in it[0] until it[1] } else null
        val next = gap?.let { index.parts.firstOrNull { part -> part[0] >= it[1] } }
        val description = label(if (view.path != null) S.recording_still else S.recording_title)
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9).background(MaterialTheme.colorScheme.surfaceVariant)
            .semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
            when {
                busy -> Banner(BannerSeverity.Progress, label(S.recording_check), announce)
                index.parts.isEmpty() -> Banner(BannerSeverity.Info, label(S.recording_empty), announce)
                gap != null -> Text(label(S.recording_gap, gap[0] / 1000.0, gap[1] / 1000.0), announce)
                view.clip == null -> Text(label(S.recording_end), announce)
                else -> key(view) {
                    video(view, {
                        session.seekRecording(view, checkNotNull(view.interval)[1], play = true)
                    }, {
                        if (session.recording === view && !session.checkingRecording) session.closeMedia(S.visit_unsupported)
                    }) { RecordingOverlay(view, labels) }
                }
            }
        }
        if (index.parts.isEmpty()) return@Column
        val time = label(S.recording_clock, (preview ?: position) / 1000.0, ref.duration_ms / 1000.0)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            HavenButton({
                if (view.playing) view.playing = false
                else {
                    val target = if (view.clip != null) position else (next ?: index.parts.first())[0]
                    session.seekRecording(view, target, mode.copy(overview = false), play = true)
                }
            }, Modifier.heightIn(min = Layout.TouchTarget).weight(1f), enabled = !busy && preview == null) {
                Text(label(when {
                    view.playing -> S.recording_pause
                    next != null -> S.recording_next
                    view.clip == null -> S.recording_replay
                    else -> S.recording_play
                }))
            }
            Text(time, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
        }
        if (ref.duration_ms > 1) {
            val slider = label(S.recording_position)
            fun seek(ms: Int) = session.seekRecording(view, ms, mode.copy(overview = false))
            Slider((preview ?: position).toFloat(), {
                view.playing = false
                preview = it.roundToInt().coerceIn(0, ref.duration_ms - 1)
            }, control.semantics { contentDescription = slider; stateDescription = time }.onPreviewKeyEvent {
                val delta = when (it.key) {
                    Key.DirectionLeft, Key.DirectionDown -> -100
                    Key.DirectionRight, Key.DirectionUp -> 100
                    Key.PageDown -> -1000
                    Key.PageUp -> 1000
                    else -> return@onPreviewKeyEvent false
                }
                if (it.type == KeyEventType.KeyDown) seek((position.toLong() + delta).coerceIn(0, ref.duration_ms - 1L).toInt())
                true
            }, enabled = !busy, valueRange = 0f..(ref.duration_ms - 1).toFloat(),
                onValueChangeFinished = { preview?.let(::seek) })
        }
        RecordingToggles(mode, !busy && preview == null) { options ->
            session.seekRecording(view, if (options.overview) null else position, options,
                play = view.playing && !options.overview)
        }
        if (!busy) {
            @Composable fun subject(id: String, kind: String) =
                label(S.visit_member, label(visitLabel(kind)), numbers.getValue(id))
            val path = view.path
            if (path != null) {
                if (view.paths.size > 1) Caption(label(S.recording_choose))
                for (item in view.paths) {
                    val kind = visit.observations.first { it.id == item.anchor_id }.label
                    TextButton({ session.seekRecording(view, null, member = item.member_id) },
                        control.semantics { selected = item == path }) {
                        if (item == path) Icon(Icons.Rounded.Check, null)
                        Text(subject(item.member_id, kind))
                    }
                }
                Caption(label(S.recording_key))
                if (path.simplified) Caption(label(S.path_simple))
                var expanded by remember(path) { mutableStateOf(false) }
                TextButton({ expanded = !expanded }, control) {
                    Text(label(if (expanded) S.path_less else S.recording_timeline))
                }
                if (expanded) path.points.forEachIndexed { i, point ->
                    TextButton({ session.seekRecording(view, point.ms) },
                        control.semantics { selected = position == point.ms }) {
                        Text(describePosition(path.points, i))
                    }
                }
            } else if (mode.overview || index.strokes?.isEmpty() == true) {
                Banner(BannerSeverity.Info, label(S.recording_no_paths), announce)
            } else if (mode.labels && view.frame != null) {
                for (item in labels) {
                    val title = label(S.recording_subject, item.number, subject(item.member, item.label))
                    val detail = item.sample.detail?.let { label(S.recording_possible, it) }
                    Column(Modifier.semantics(mergeDescendants = true) {}) {
                        Text(listOfNotNull(title, item.name, detail).joinToString(" · "),
                            style = MaterialTheme.typography.titleSmall)
                        Caption(label(S.recording_class, (item.sample.score * 100).roundToInt(), item.measuredMs / 1000.0))
                    }
                }
            }
        }
        if (index.gaps.isNotEmpty()) Caption(label(S.recording_gaps, index.gaps.size))
        Caption(label(S.visit_expires, timestamp(ref.expires_at)))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecordingToggles(mode: RecordingMode, enabled: Boolean, change: (RecordingMode) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        @Composable fun toggle(title: Int, selected: Boolean, option: RecordingMode) {
            FilterChip(selected, { change(option) }, label = { Text(label(title)) },
                modifier = Modifier.heightIn(min = Layout.TouchTarget), enabled = enabled,
                leadingIcon = if (selected) { { Icon(Icons.Rounded.Check, null, Modifier.size(Space.lg)) } } else null)
        }
        toggle(S.recording_overview, mode.overview, mode.copy(overview = !mode.overview))
        if (!mode.overview) {
            toggle(S.recording_boxes, mode.boxes, mode.copy(boxes = !mode.boxes))
            toggle(S.recording_labels, mode.labels, mode.copy(labels = !mode.labels))
        }
    }
}
