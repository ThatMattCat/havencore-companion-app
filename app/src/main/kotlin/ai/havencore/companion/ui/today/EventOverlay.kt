package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.EventOverlay
import ai.havencore.companion.pairing.EventReport
import ai.havencore.companion.pairing.EventSubject
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.hypot

/** What a viewer can turn off over the clip. The choice is remembered as these bits. */
internal enum class EventLayer(val bit: Int, val title: Int) {
    Boxes(1, S.evt_layer_boxes), Paths(2, S.evt_layer_paths), Zones(4, S.evt_layer_zones),
    /** Parked cars and anything inside an ignore area. Off until asked for, as on the dashboard. */
    Still(8, S.evt_layer_still);

    fun on(bits: Int) = bits and bit != 0
}

internal const val DefaultEventLayers = 7

/** A box stays this long after the last time its subject was seen, as on the dashboard. */
internal const val EventBoxHoldMs = 400L

/** One colour per moving subject, by its place in the report. Chosen to stand out on video. */
internal val EventSubjectColors = intArrayOf(
    0xFFFF6B6B.toInt(), 0xFF59AEFF.toInt(), 0xFF63D76B.toInt(), 0xFFFFB86B.toInt(),
    0xFFFF7AD9.toInt(), 0xFFFFE14D.toInt(), 0xFF6FE3DD.toInt(), 0xFFB9A0FF.toInt(),
)
internal const val EventStillColor = 0xFFC9CDD6.toInt()
private const val LineColor = 0xFFFFE14D.toInt()
private const val LabelInk = 0xFF10121C.toInt()

// The dashboard's zone colours, so an area looks the same in both places.
private fun kindColor(kind: String) = when (kind) {
    "property" -> 0xFF63D76B
    "street" -> 0xFF59AEFF
    "driveway" -> 0xFFFFB86B
    "door" -> 0xFFFF7AD9
    "ignore" -> 0xFF9AA0B4
    else -> 0xFFD7D9E0
}.toInt()

/** One unbroken stretch of a path. Times are clip milliseconds and rise strictly.
 * [boxes] holds left, top, right and bottom for each time, as shares of the picture. */
internal class EventPiece(val joined: Boolean, val times: LongArray, val boxes: FloatArray) {
    val start get() = times[0]
    val end get() = times[times.size - 1]

    /** The last point at or before [t], or -1 before the piece starts. */
    fun before(t: Long): Int {
        var low = 0
        var high = times.size - 1
        var found = -1
        while (low <= high) {
            val middle = (low + high) ushr 1
            if (times[middle] <= t) {
                found = middle
                low = middle + 1
            } else high = middle - 1
        }
        return found
    }

    /** Writes the box at [t] into [out]. False while the subject is not in view. */
    fun boxAt(t: Long, out: FloatArray): Boolean {
        val index = before(t)
        if (index < 0) return false
        if (index == times.size - 1) {
            if (t - times[index] > EventBoxHoldMs) return false
            System.arraycopy(boxes, index * 4, out, 0, 4)
            return true
        }
        val share = (t - times[index]).toFloat() / (times[index + 1] - times[index])
        for (side in 0..3) {
            val from = boxes[index * 4 + side]
            out[side] = from + (boxes[(index + 1) * 4 + side] - from) * share
        }
        return true
    }
}

/** One subject of the report with everything a frame needs. [quiet] subjects are still or ignored. */
internal class EventTrace(
    val id: String, val label: String, val color: Int, val quiet: Boolean,
    val start: Long, val end: Long, val box: FloatArray?, val pieces: List<EventPiece>,
)

/** A drawn area or line. [xy] holds x then y for each corner, as shares of the picture. */
internal class EventShape(
    val name: String, val color: Int, val area: Boolean, val dashed: Boolean, val right: Boolean, val xy: FloatArray,
)

internal class EventDrawing(val traces: List<EventTrace>, val shapes: List<EventShape>, val notes: List<Int>) {
    val moving get() = traces.any { !it.quiet }
    val quiet get() = traces.any { it.quiet }
    fun trace(id: String) = traces.firstOrNull { it.id == id }

    /** The layers that would draw something for this event. */
    val layers: List<EventLayer>
        get() = listOfNotNull(
            EventLayer.Boxes.takeIf { moving || quiet }, EventLayer.Paths.takeIf { moving },
            EventLayer.Zones.takeIf { shapes.isNotEmpty() }, EventLayer.Still.takeIf { quiet },
        )
}

private fun share(value: Float) = if (value.isFinite()) value.coerceIn(0f, 1f) else null

private fun corners(points: List<List<Float>>, least: Int): FloatArray? {
    val found = points.mapNotNull { pair ->
        if (pair.size != 2) return null
        val x = share(pair[0]) ?: return null
        val y = share(pair[1]) ?: return null
        x to y
    }
    if (found.size < least) return null
    return FloatArray(found.size * 2) { if (it % 2 == 0) found[it / 2].first else found[it / 2].second }
}

private fun box(values: List<Float>?): FloatArray? {
    if (values == null || values.size != 4) return null
    val sides = values.map { share(it) ?: return null }
    return floatArrayOf(minOf(sides[0], sides[2]), minOf(sides[1], sides[3]), maxOf(sides[0], sides[2]), maxOf(sides[1], sides[3]))
}

/** What a box says about its subject: what it is and who, without a score.
 * A name carried over from another event is marked by [probably]. */
internal fun eventBoxLabel(subject: EventSubject, probably: (String) -> String): String {
    val kind = ((if (subject.label == "animal") subject.species?.name else null) ?: subject.type ?: subject.label)
        .let(::eventWords).replaceFirstChar { it.uppercase() }
    val who = subject.name ?: subject.carried?.name?.let(probably)
    return if (who == null) kind else "$kind · $who"
}

/** Turns the server's overlay into flat arrays. Anything unreadable is left out, and a subject
 * the report does not list is not drawn, because its card is where its details are. */
internal fun eventDrawing(overlay: EventOverlay, report: EventReport, probably: (String) -> String): EventDrawing {
    val subjects = report.subjects.associateBy { it.id }
    val traces = overlay.subjects.mapNotNull { path ->
        val subject = subjects[path.id] ?: return@mapNotNull null
        val pieces = path.pieces.mapNotNull { piece ->
            val times = ArrayList<Long>(piece.points.size)
            val boxes = ArrayList<Float>(piece.points.size * 4)
            for (point in piece.points) {
                if (point.size != 5 || !point[0].isFinite() || point[0] < 0f) continue
                val time = point[0].toLong()
                val sides = box(point.subList(1, 5)) ?: continue
                if (times.isNotEmpty() && time <= times.last()) continue
                times.add(time)
                sides.forEach(boxes::add)
            }
            if (times.isEmpty()) null else EventPiece(piece.gap == "joined", times.toLongArray(), boxes.toFloatArray())
        }.sortedBy { it.start }
        val still = if (path.static) box(path.box) else null
        if (pieces.isEmpty() && still == null) return@mapNotNull null
        val quiet = path.static || subject.static || subject.ignored
        EventTrace(
            path.id, eventBoxLabel(subject, probably),
            if (quiet) EventStillColor else EventSubjectColors[Math.floorMod(path.order, EventSubjectColors.size)], quiet,
            if (still != null) path.start_ms else pieces.first().start,
            if (still != null) maxOf(path.end_ms, path.start_ms) else pieces.maxOf { it.end }, still,
            if (still != null) emptyList() else pieces,
        )
    }
    val current = overlay.zones.state == "current"
    val areas = if (!current) emptyList() else overlay.zones.areas.mapNotNull { area ->
        corners(area.points, 3)?.let { EventShape(area.name, kindColor(area.kind), true, area.kind == "ignore", false, it) }
    }
    val lines = if (!current) emptyList() else overlay.zones.lines.mapNotNull { line ->
        corners(line.points, 2)?.let { EventShape(line.name, LineColor, false, false, line.inside != "left", it) }
    }
    return EventDrawing(traces, areas + lines, listOfNotNull(
        S.evt_draw_too_large.takeIf { overlay.state == "too_large" },
        S.evt_zones_changed.takeIf { overlay.zones.state == "changed" },
    ))
}

/** Draws one frame of an event's overlay into the viewport. The picture's place comes from
 * the same [EventZoom] frame that places the video, so both move together. Line widths and
 * text sizes are in screen units and do not grow with the zoom. Nothing is allocated per frame. */
internal class EventPainter(private val dp: Float, sp: Float) {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textSize = 12f * sp
    }
    private val zoneText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textSize = 11f * sp
        setShadowLayer(2f * dp, 0f, 0f, 0xB3000000.toInt())
    }
    private val dotted = DashPathEffect(floatArrayOf(3f * dp, 7f * dp), 0f)
    private val dashed = DashPathEffect(floatArrayOf(6f * dp, 4f * dp), 0f)
    private val solid = Path()
    private val bridges = Path()
    private val box = FloatArray(4)
    private var left = 0f
    private var top = 0f
    private var wide = 0f
    private var high = 0f

    private fun x(share: Float) = left + share * wide
    private fun y(share: Float) = top + share * high

    /** [frame] is where the whole picture lies in the viewport, in pixels. [t] is the clip position. */
    fun draw(
        canvas: Canvas, drawing: EventDrawing, frameLeft: Float, frameTop: Float, frameWidth: Float, frameHeight: Float,
        viewWidth: Float, t: Long, layers: Int, highlight: String?,
    ) {
        if (frameWidth <= 0f || frameHeight <= 0f) return
        left = frameLeft
        top = frameTop
        wide = frameWidth
        high = frameHeight
        if (EventLayer.Zones.on(layers)) drawing.shapes.forEach { shape(canvas, it) }
        val chosen = highlight?.takeIf { id -> drawing.traces.any { it.id == id } }
        // The chosen subject is drawn last, on top of the others.
        for (trace in drawing.traces) if (trace.id != chosen) trace(canvas, trace, viewWidth, t, layers, chosen != null, false)
        drawing.traces.firstOrNull { it.id == chosen }?.let { trace(canvas, it, viewWidth, t, layers, false, true) }
    }

    private fun shape(canvas: Canvas, shape: EventShape) {
        val xy = shape.xy
        solid.rewind()
        solid.moveTo(x(xy[0]), y(xy[1]))
        for (i in 2 until xy.size step 2) solid.lineTo(x(xy[i]), y(xy[i + 1]))
        line.strokeWidth = 1.5f * dp
        line.color = shape.color
        zoneText.color = shape.color
        zoneText.alpha = 200
        if (shape.area) {
            solid.close()
            fill.color = shape.color
            fill.alpha = 18
            canvas.drawPath(solid, fill)
            line.alpha = 128
            line.pathEffect = if (shape.dashed) dashed else null
            canvas.drawPath(solid, line)
            var cx = 0f
            var cy = 0f
            for (i in xy.indices step 2) {
                cx += xy[i]
                cy += xy[i + 1]
            }
            val count = xy.size / 2
            zoneText.textAlign = Paint.Align.CENTER
            canvas.drawText(shape.name, x(cx / count), y(cy / count), zoneText)
        } else {
            // A short tick on each stretch points to the line's inside.
            for (i in 0 until xy.size - 2 step 2) {
                val ax = x(xy[i])
                val ay = y(xy[i + 1])
                val bx = x(xy[i + 2])
                val by = y(xy[i + 3])
                val length = hypot(bx - ax, by - ay).takeIf { it > 0f } ?: continue
                val sign = if (shape.right) 1f else -1f
                val mx = (ax + bx) / 2
                val my = (ay + by) / 2
                solid.moveTo(mx, my)
                solid.lineTo(mx + sign * -(by - ay) * 9f * dp / length, my + sign * (bx - ax) * 9f * dp / length)
            }
            line.alpha = 153
            line.pathEffect = null
            canvas.drawPath(solid, line)
            zoneText.textAlign = Paint.Align.LEFT
            canvas.drawText(shape.name, x(xy[0]) + 4f * dp, y(xy[1]) - 5f * dp, zoneText)
        }
        line.pathEffect = null
    }

    private fun trace(canvas: Canvas, trace: EventTrace, viewWidth: Float, t: Long, layers: Int, dim: Boolean, chosen: Boolean) {
        // A still or ignored subject shows only when asked for, by its layer or by its card.
        if (trace.quiet && !chosen && !EventLayer.Still.on(layers)) return
        val alpha = if (dim) 80 else 255
        val width = (if (chosen) 3.5f else 2f) * dp
        if (trace.box != null) {
            if (!EventLayer.Boxes.on(layers) && !chosen) return
            if (t < trace.start - EventBoxHoldMs || t > trace.end + EventBoxHoldMs) return
            // Only a chosen still subject is labelled. A street of parked cars would hide the picture.
            frame(canvas, trace.box, trace, viewWidth, alpha, if (chosen) width else 1.5f * dp, true, chosen)
            return
        }
        if (EventLayer.Paths.on(layers)) path(canvas, trace, t, alpha, width)
        if (EventLayer.Boxes.on(layers)) for (piece in trace.pieces) {
            if (piece.start > t) break
            if (piece.boxAt(t, box)) frame(canvas, box, trace, viewWidth, alpha, width, trace.quiet, true)
        }
    }

    /** Where the subject has been so far: a line through the bottom centre of its boxes. */
    private fun path(canvas: Canvas, trace: EventTrace, t: Long, alpha: Int, width: Float) {
        solid.rewind()
        bridges.rewind()
        var lastX = 0f
        var lastY = 0f
        var drawn = false
        for (piece in trace.pieces) {
            val reached = piece.before(t)
            if (reached < 0) break
            val boxes = piece.boxes
            val startX = x((boxes[0] + boxes[2]) / 2)
            val startY = y(boxes[3])
            if (drawn && piece.joined) {
                // Not seen between two joined pieces: a dotted bridge.
                bridges.moveTo(lastX, lastY)
                bridges.lineTo(startX, startY)
                solid.moveTo(startX, startY)
            } else if (drawn) solid.lineTo(startX, startY) else solid.moveTo(startX, startY)
            for (i in 1..reached) solid.lineTo(x((boxes[i * 4] + boxes[i * 4 + 2]) / 2), y(boxes[i * 4 + 3]))
            lastX = x((boxes[reached * 4] + boxes[reached * 4 + 2]) / 2)
            lastY = y(boxes[reached * 4 + 3])
            if (reached < piece.times.size - 1 && piece.boxAt(t, box)) {
                lastX = x((box[0] + box[2]) / 2)
                lastY = y(box[3])
                solid.lineTo(lastX, lastY)
            }
            drawn = true
        }
        if (!drawn) return
        line.color = trace.color
        line.alpha = alpha * 7 / 10
        line.strokeWidth = width
        line.pathEffect = null
        canvas.drawPath(solid, line)
        line.pathEffect = dotted
        canvas.drawPath(bridges, line)
        line.pathEffect = null
    }

    private fun frame(
        canvas: Canvas, sides: FloatArray, trace: EventTrace, viewWidth: Float, alpha: Int, width: Float,
        broken: Boolean, labelled: Boolean,
    ) {
        val l = x(sides[0])
        val t = y(sides[1])
        val r = x(sides[2])
        val b = y(sides[3])
        // A dark edge first, so the box reads on snow and on a bright sky.
        line.pathEffect = if (broken) dashed else null
        line.color = 0xFF000000.toInt()
        line.alpha = alpha * 4 / 10
        line.strokeWidth = width + 2f * dp
        canvas.drawRect(l, t, r, b, line)
        line.color = trace.color
        line.alpha = alpha
        line.strokeWidth = width
        canvas.drawRect(l, t, r, b, line)
        line.pathEffect = null
        if (!labelled) return
        val pad = 4f * dp
        val tall = text.textSize + pad
        val long = text.measureText(trace.label) + 2 * pad
        // Above the box, or inside its top edge at the top of the screen. Never off the side.
        val labelLeft = l.coerceIn(0f, maxOf(viewWidth - long, 0f))
        val labelTop = if (t - tall >= 0f) t - tall else maxOf(t, 0f)
        fill.color = trace.color
        fill.alpha = alpha
        canvas.drawRect(labelLeft, labelTop, labelLeft + long, labelTop + tall, fill)
        text.color = LabelInk
        text.alpha = alpha
        canvas.drawText(trace.label, labelLeft + pad, labelTop + tall - pad - text.descent() / 2, text)
    }
}

/** The overlay over the video. It follows the player's position, so it stays right while the
 * clip plays, pauses, seeks or runs at another speed, and reads the zoom while drawing, so a
 * pinch or pan moves it with the picture. It carries no semantics: TalkBack reads the same
 * facts from the subject cards. */
@Composable
internal fun EventOverlayLayer(
    drawing: EventDrawing, player: EventPlayer, zoom: EventZoom, layers: Int, highlight: String?, modifier: Modifier,
) {
    var position by remember(player) { mutableLongStateOf(player.position) }
    LaunchedEffect(player) { player.follow { position = it } }
    val density = LocalDensity.current
    val painter = remember(density) { EventPainter(density.density, density.density * density.fontScale) }
    Spacer(modifier.clipToBounds().drawBehind {
        val frame = zoom.frame()
        drawIntoCanvas {
            painter.draw(it.nativeCanvas, drawing, frame.left, frame.top, frame.width, frame.height, size.width,
                position, layers, highlight)
        }
    })
}
