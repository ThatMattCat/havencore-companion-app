package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.Banner
import ai.havencore.companion.ui.components.BannerSeverity
import ai.havencore.companion.ui.components.HavenButton
import ai.havencore.companion.ui.components.HavenOutlinedButton
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Motion
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private data class PathPosition(
    val member: String, val anchor: String, val at: String, val point: VisitPosition,
)

@Composable
internal fun ObjectPaths(
    session: VisitSession, visit: VisitDetail, numbers: Map<String, Int>,
    clip: VisitEvidence? = null, seek: (Long) -> Unit = {},
) {
    var visible by remember { mutableStateOf(false) }
    val width = Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)
    Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        HavenOutlinedButton({ visible = !visible }, width) {
            Icon(Icons.Rounded.Route, null)
            Spacer(Modifier.width(Space.sm))
            Text(label(if (visible) S.path_hide else S.path_show))
        }
        if (!visible) return@Column
        // Reopen the first page against the new report. A position is only
        // a hint until the same anchored measurement is visible again.
        var position by remember { mutableStateOf<PathPosition?>(null) }
        var after by remember(visit) { mutableStateOf<String?>(null) }
        key(visit, after) {
            var page by remember { mutableStateOf<VisitPaths?>(null) }
            var error by remember { mutableStateOf<Int?>(null) }
            var playing by remember { mutableStateOf(false) }
            var checking by remember { mutableStateOf(false) }
            var selected by remember { mutableStateOf<MemberPath?>(null) }
            var index by remember { mutableIntStateOf(0) }
            var refresh by remember { mutableIntStateOf(0) }
            fun select(path: MemberPath, i: Int) {
                val anchor = visit.observations.single { it.id == path.anchor_id }
                position = PathPosition(path.member_id, path.anchor_id, anchor.observed_at, path.points[i])
                selected = path
                index = i
            }
            fun move(i: Int) {
                val current = selected ?: return
                select(current, i)
                if (clip != null) {
                    val anchor = visit.observations.single { it.id == current.anchor_id }
                    current.clipOffset(anchor, current.points[i], clip)?.let(seek)
                }
            }

            // The private reader can withdraw a stroke even at the same
            // revision. Restart this loop for every explicit playback.
            LaunchedEffect(refresh, session.pathCheck) {
                while (true) {
                    val result = session.paths(visit, after)
                    val old = selected
                    if (result == null || result.items.isEmpty() || old != null && old !in result.items) {
                        playing = false
                        checking = false
                        selected = null
                        if (result != null) position = null
                        page = null
                        error = if (result == null) S.path_error else S.path_empty
                        break
                    }
                    page = result
                    val saved = position
                    val match = saved?.let {
                        result.items.find { path -> path.member_id == saved.member && path.anchor_id == saved.anchor &&
                            visit.observations.any { row -> row.id == saved.anchor && row.observed_at == saved.at } }
                    }
                    val current = match ?: result.items.find { it.member_id == clip?.member_id } ?: result.items.first()
                    select(current, if (match == null) 0 else match.points.indexOf(saved.point).coerceAtLeast(0))
                    if (checking) {
                        checking = false
                        move(if (index == current.points.lastIndex) 0 else index)
                        playing = true
                    }
                    delay(10_000)
                }
            }
            val path = selected
            val options = page?.items
            if (path == null || options == null) {
                val issue = error
                if (issue == null) Banner(BannerSeverity.Progress, label(S.path_check))
                else Banner(BannerSeverity.Info, label(issue), actionLabel = label(S.today_refresh), onAction = {
                    error = null
                    if (after != null) after = null else refresh++
                })
            } else {
                val anchor = visit.observations.single { it.id == path.anchor_id }
                val points = path.points
                LaunchedEffect(playing, index) {
                    if (playing) {
                        if (index == points.lastIndex) playing = false
                        else {
                            delay(Motion.Standard * 4L)
                            move(index + 1)
                        }
                    }
                }
                fun scrub(i: Int) {
                    checking = false
                    playing = false
                    move(i)
                }
                @Composable fun name(item: MemberPath): String {
                    val row = visit.observations.single { it.id == item.anchor_id }
                    return label(S.visit_member, label(visitLabel(row.label)), numbers.getValue(row.member_id))
                }
                if (options.size > 1) {
                    var choosing by remember { mutableStateOf(false) }
                    Box {
                        TextButton({ choosing = true }, width) {
                            Text(name(path))
                            Icon(Icons.Rounded.ArrowDropDown, label(S.path_choose))
                        }
                        DropdownMenu(choosing, { choosing = false }) {
                            for (item in options) DropdownMenuItem(text = { Text(name(item)) }, onClick = {
                                choosing = false
                                playing = false
                                checking = false
                                select(item, 0)
                            })
                        }
                    }
                } else Text(name(path), style = MaterialTheme.typography.titleMedium)
                Caption(timestamp(anchor.observed_at))
                val span = label(S.path_span, (points.last().ms - points.first().ms) / 1000.0,
                    points.count { it.start } - 1)
                Caption(if (path.simplified) "$span · ${label(S.path_simple)}" else span)
                Diagram(points, index)
                Caption(label(S.path_key))
                val status = describePosition(points, index)
                Text(status, Modifier.semantics { if (!playing) liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium)
                if (clip != null) {
                    if (path.clipOffset(anchor, points[index], clip) == null) Caption(label(S.path_outside))
                    else if (points.size == 1) TextButton({ scrub(0) }, width) { Text(label(S.path_single)) }
                    else Caption(label(S.path_seek))
                }
                if (points.size > 1) {
                    val slider = label(S.path_position)
                    Slider(index.toFloat(), { scrub(it.roundToInt()) },
                        width.semantics { contentDescription = slider; stateDescription = status },
                        valueRange = 0f..points.lastIndex.toFloat(), steps = points.size - 2)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        IconButton({ scrub(index - 1) }, enabled = index > 0) {
                            Icon(Icons.Rounded.SkipPrevious, label(S.path_previous))
                        }
                        HavenButton({
                            if (playing) playing = false
                            else {
                                checking = true
                                refresh++
                            }
                        }, Modifier.weight(1f).heightIn(min = Layout.TouchTarget), enabled = !checking) {
                            Text(label(when {
                                checking -> S.path_check
                                playing -> S.path_pause
                                else -> S.path_play
                            }))
                        }
                        IconButton({ scrub(index + 1) }, enabled = index < points.lastIndex) {
                            Icon(Icons.Rounded.SkipNext, label(S.path_next))
                        }
                    }
                    var text by remember(path) { mutableStateOf(false) }
                    TextButton({ text = !text }, width) { Text(label(if (text) S.path_less else S.path_text)) }
                    if (text) points.indices.forEach { i ->
                        TextButton({ scrub(i) }, width.semantics { this.selected = i == index }) {
                            Text(describePosition(points, i))
                        }
                    }
                }
            }
            if (after != null) TextButton({ after = null }, width) { Text(label(S.path_first)) }
            page?.next?.let { next -> TextButton({ after = next }, width) { Text(label(S.path_more)) } }
        }
    }
}

@Composable
internal fun describePosition(points: List<VisitPosition>, index: Int): String {
    val point = points[index]
    val direction = if (point.start) label(if (index == 0) S.path_start else S.path_break) else {
        val previous = points[index - 1]
        val axes = listOfNotNull(
            if (point.x != previous.x) label(if (point.x > previous.x) S.path_right else S.path_left) else null,
            if (point.y != previous.y) label(if (point.y > previous.y) S.path_down else S.path_up) else null,
        )
        if (axes.isEmpty()) label(S.path_same) else axes.joinToString(" · ")
    }
    val step = label(S.path_point, index + 1, points.size, point.ms / 1000.0, direction)
    val location = label(S.path_location, (point.x * 100).roundToInt(), (point.y * 100).roundToInt())
    return "$step · $location"
}

@Composable
private fun Diagram(points: List<VisitPosition>, index: Int) {
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxWidth().height(Layout.DetailHeight)
        .background(colors.surface, MaterialTheme.shapes.medium).padding(Space.md)) {
        fun position(p: VisitPosition) = Offset(p.x.toFloat() * size.width, p.y.toFloat() * size.height)
        val unit = Space.xs.toPx()
        points.forEachIndexed { i, point ->
            val at = position(point)
            if (point.start) drawRect(colors.primary, at - Offset(unit, unit), Size(unit * 2, unit * 2))
            else {
                drawLine(colors.primary, position(points[i - 1]), at, unit * .6f)
                drawCircle(colors.primary, unit * .65f, at)
            }
        }
        val cursor = position(points[index])
        drawCircle(colors.surface, unit * 1.75f, cursor)
        drawCircle(colors.onSurface, unit * 1.75f, cursor, style = Stroke(unit * .75f))
    }
}
