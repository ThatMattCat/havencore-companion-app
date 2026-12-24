package ai.havencore.companion.ui.today

import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlin.math.roundToInt

@Composable
internal fun BoxScope.RecordingOverlay(view: RecordingPlayback, labels: List<PictureLabel>) {
    val colors = MaterialTheme.colorScheme
    val mode = view.mode
    val highlight = if (colors.surface.luminance() > .5f) colors.surface else colors.onSurface
    Canvas(Modifier.matchParentSize()) {
        val line = Layout.Border.toPx()
        // A two-tone edge keeps thin geometry visible over bright or dark video.
        for ((ink, width) in listOf(colors.scrim to 4 * line, highlight to 2 * line)) {
            if (mode.overview) view.path?.let { route(it.points, ink, width) }
            else if (mode.boxes) for (label in labels) {
                val (l, t, r, b) = label.sample.box
                drawRect(ink, Offset(l * size.width, t * size.height),
                    Size((r - l) * size.width, (b - t) * size.height), style = Stroke(width))
            }
        }
    }
    // Keep names, class confidence and long translated descriptions in
    // the accessible key below the picture, even at maximum text scale.
    if (!mode.overview && mode.labels) for (label in labels) {
        val (left, top, right) = label.sample.box
        Text(label.number.toString(), Modifier.matchParentSize().layout { measurable, constraints ->
            val badge = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
            val w = constraints.maxWidth
            val h = constraints.maxHeight
            layout(w, h) {
                val x = ((left + right) * w - badge.width) / 2
                val y = top * h - badge.height
                badge.place(x.roundToInt().coerceIn(0, w - badge.width), y.roundToInt().coerceIn(0, h - badge.height))
            }
        }.background(colors.primaryContainer, MaterialTheme.shapes.extraSmall)
            .padding(horizontal = Space.xs).clearAndSetSemantics {},
            style = MaterialTheme.typography.labelMedium, color = colors.onPrimaryContainer)
    }
}

private fun DrawScope.route(points: List<VisitPosition>, ink: Color, width: Float) {
    val unit = Space.xs.toPx()
    var previous = Offset.Zero
    var direction = Offset.Zero
    points.forEachIndexed { i, point ->
        val at = Offset(point.x.toFloat() * size.width, point.y.toFloat() * size.height)
        if (point.start) {
            drawRect(ink, at - Offset(unit, unit), Size(unit * 2, unit * 2), style = Stroke(width))
            direction = Offset.Zero
        } else if (at != previous) {
            direction = (at - previous) / (at - previous).getDistance()
            drawLine(ink, previous, at, width)
        }
        if (points.getOrNull(i + 1)?.start != false && direction != Offset.Zero) {
            val base = at - direction * (unit * 2)
            val wing = Offset(-direction.y, direction.x) * unit
            drawLine(ink, base + wing, at, width)
            drawLine(ink, base - wing, at, width)
        }
        previous = at
    }
}
