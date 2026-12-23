package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.HavenButton
import ai.havencore.companion.ui.components.HavenOutlinedButton
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import kotlin.math.round

internal enum class ShapeType(val title: Int, val prefix: String) {
    Zone(S.setup_zone, "zone"), Mask(S.setup_mask, "mask"), Line(S.setup_line, "line"),
}

private data class Selection(val geometry: Geometry, val type: ShapeType, val index: Int, val vertex: Int)

internal class Drawing(initial: Geometry) {
    private val undo = mutableStateListOf<Selection>()
    private var state by mutableStateOf(Selection(initial, ShapeType.Zone, 0, 0))
    val geometry get() = state.geometry
    val kind get() = state.type
    val index get() = state.index
    val vertex get() = state.vertex
    val shapes get() = when (kind) {
        ShapeType.Zone -> geometry.zones
        ShapeType.Mask -> geometry.masks
        ShapeType.Line -> geometry.lines
    }
    val selected get() = shapes.getOrNull(index)
    val canUndo get() = undo.isNotEmpty()
    val valid get() = runCatching { geometry.validate() }.isSuccess

    fun choose(type: ShapeType, index: Int = 0, vertex: Int = 0) {
        state = Selection(geometry, type, index, vertex)
    }

    fun undo() {
        if (canUndo) state = undo.removeAt(undo.lastIndex)
    }

    private fun update(items: List<Shape>, index: Int, vertex: Int) {
        if (undo.size == 64) undo.removeAt(0)
        undo.add(state)
        val next = when (kind) {
            ShapeType.Zone -> geometry.copy(zones = items)
            ShapeType.Mask -> geometry.copy(masks = items)
            ShapeType.Line -> geometry.copy(lines = items)
        }
        state = Selection(next, kind, index, vertex)
    }

    fun add() {
        if (shapes.size >= 16) return
        val id = (1..16).map { "${kind.prefix}_$it" }.first { name -> shapes.none { it.id == name } }
        val shape = if (kind == ShapeType.Line) Shape(id, points = listOf(listOf(.5, .2), listOf(.5, .8)))
        else Shape(id, polygon = listOf(listOf(.2,.2), listOf(.8,.2), listOf(.8,.8), listOf(.2,.8)))
        update(shapes + shape, shapes.size, 0)
    }

    fun delete() = update(shapes.filterIndexed { i, _ -> i != index }, 0, 0)

    fun replace(shape: Shape, point: Int = vertex) =
        update(shapes.toMutableList().apply { set(index, shape) }, index, point)

    fun points(vertices: Polygon, point: Int) {
        val shape = selected ?: return
        replace(if (kind == ShapeType.Line) shape.copy(points = vertices) else shape.copy(polygon = vertices), point)
    }

    fun move(x: Double, y: Double) {
        val vertices = selected?.vertices?.toMutableList() ?: return
        vertices[vertex] = listOf(x.coerceIn(0.0, 1.0), y.coerceIn(0.0, 1.0))
        points(vertices, vertex)
    }

    fun nudge(dx: Int, dy: Int, fine: Boolean = false) {
        val p = selected?.vertices?.get(vertex) ?: return
        val step = if (fine) 10 else 100
        move(round(p[0] * 10000 + dx * step) / 10000, round(p[1] * 10000 + dy * step) / 10000)
    }
}

@Composable
internal fun GeometryEditor(drawing: Drawing, host: List<Polygon>, projected: Boolean) {
    val kind = drawing.kind
    val shape = drawing.selected
    Choice(label(S.setup_type), kind, ShapeType.entries, { label(it.title) }) { drawing.choose(it) }
    if (shape != null) Choice(label(S.setup_shape), drawing.index, drawing.shapes.indices.toList(),
        { drawing.shapes[it].id.ifEmpty { label(S.setup_name) } }) { drawing.choose(kind, it) }
    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        HavenButton(drawing::add, Modifier.weight(1f), enabled = drawing.shapes.size < 16) { Text(label(S.setup_add)) }
        HavenOutlinedButton(drawing::undo, Modifier.weight(1f), enabled = drawing.canUndo) { Text(label(S.setup_undo)) }
    }
    if (projected) Caption(label(S.setup_projected))
    val source = !projected || kind == ShapeType.Mask
    val plane = !projected || kind != ShapeType.Mask
    val g = drawing.geometry
    Grid(if (plane) g.zones + g.lines else emptyList(), if (source) g.masks else emptyList(),
        if (source) host else emptyList(), drawing)
    if (source) FixedMasks(host)
    if (shape == null) return
    Caption(label(S.setup_tap))
    SetupField(label(S.setup_shape_name), shape.id,
        !setupName.matches(shape.id) || drawing.shapes.count { it.id == shape.id } > 1) {
        drawing.replace(shape.copy(id = it))
    }
    shape.min_score?.let { Caption(label(S.visit_score, it)) }
    val points = shape.vertices
    val vertex = drawing.vertex
    Text(label(S.setup_vertices), style = MaterialTheme.typography.titleMedium)
    Caption(label(S.setup_point_keys))
    points.forEachIndexed { i, p ->
        val title = label(S.setup_point, i + 1, p[0].toString(), p[1].toString())
        TextButton({ drawing.choose(kind, drawing.index, i) },
            Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)
                .semantics { selected = i == vertex }.onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown || i != vertex) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.DirectionLeft -> drawing.nudge(-1, 0, e.isShiftPressed)
                        Key.DirectionRight -> drawing.nudge(1, 0, e.isShiftPressed)
                        Key.DirectionUp -> drawing.nudge(0, -1, e.isShiftPressed)
                        Key.DirectionDown -> drawing.nudge(0, 1, e.isShiftPressed)
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                }) {
            if (i == vertex) Icon(Icons.Rounded.Check, null)
            Text(title)
        }
    }
    val p = points[vertex]
    var x by remember(shape, vertex) { mutableStateOf(p[0].toString()) }
    var y by remember(shape, vertex) { mutableStateOf(p[1].toString()) }
    SetupField(label(S.setup_x, vertex + 1), x, x.unit() == null, true) { x = it }
    SetupField(label(S.setup_y, vertex + 1), y, y.unit() == null, true) { y = it }
    HavenOutlinedButton({ drawing.move(x.unit()!!, y.unit()!!) }, Modifier.fillMaxWidth(),
        enabled = x.unit() != null && y.unit() != null) { Text(label(S.setup_move)) }
    Caption(label(S.setup_nudge))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        IconButton({ drawing.nudge(-1, 0) }) { Icon(Icons.Rounded.ChevronLeft, label(S.setup_left)) }
        IconButton({ drawing.nudge(0, -1) }) { Icon(Icons.Rounded.ArrowUpward, label(S.setup_up)) }
        IconButton({ drawing.nudge(0, 1) }) { Icon(Icons.Rounded.ArrowDownward, label(S.setup_down)) }
        IconButton({ drawing.nudge(1, 0) }) { Icon(Icons.Rounded.ChevronRight, label(S.setup_right)) }
    }
    if (kind != ShapeType.Line) {
        HavenOutlinedButton({
            val next = points[(vertex + 1) % points.size]
            val midpoint = p.zip(next) { a, b -> (a + b) / 2 }
            drawing.points(points.toMutableList().apply { add(vertex + 1, midpoint) }, vertex + 1)
        }, Modifier.fillMaxWidth(), enabled = points.size < 32) { Text(label(S.setup_insert)) }
        TextButton({ drawing.points(points.filterIndexed { i, _ -> i != vertex }, 0) },
            Modifier.fillMaxWidth(), enabled = points.size > 3) { Text(label(S.setup_remove_point)) }
    }
    TextButton(drawing::delete, Modifier.fillMaxWidth()) { Text(label(S.setup_delete, shape.id)) }
}

@Composable
internal fun GeometrySummary(geometry: Geometry, host: List<Polygon>, projected: Boolean) {
    if (projected) {
        Caption(label(S.setup_projected))
        Grid(geometry.zones + geometry.lines, emptyList(), emptyList())
        Grid(emptyList(), geometry.masks, host)
    } else Grid(geometry.zones + geometry.lines, geometry.masks, host)
    for ((type, shapes) in listOf(S.setup_zone to geometry.zones, S.setup_line to geometry.lines, S.setup_mask to geometry.masks)) {
        for (s in shapes) Caption(label(type) + " · " + s.id + " · " + coordinates(s.vertices))
    }
    FixedMasks(host)
}

private fun coordinates(points: Polygon) = points.joinToString("  ") { "(${it[0]}, ${it[1]})" }

@Composable
private fun FixedMasks(host: List<Polygon>) {
    for (mask in host) Caption(label(S.setup_fixed, coordinates(mask)))
}

@Composable
private fun Grid(shapes: List<Shape>, masks: List<Shape>, host: List<Polygon>, drawing: Drawing? = null) {
    val colors = MaterialTheme.colorScheme
    val hint = label(S.setup_grid)
    val edit = if (drawing?.selected == null) Modifier else Modifier.pointerInput(drawing) {
        detectTapGestures { tap ->
            drawing.move(round(tap.x.toDouble() * 1000 / size.width) / 1000,
                round(tap.y.toDouble() * 1000 / size.height) / 1000)
        }
    }
    Canvas(Modifier.fillMaxWidth().aspectRatio(1.5f).background(colors.surfaceVariant)
        .semantics { contentDescription = hint }.then(edit)) {
        val unit = size.minDimension / 100
        for (i in 1..9) {
            val x = size.width * i / 10
            val y = size.height * i / 10
            drawLine(colors.outlineVariant, Offset(x,0f), Offset(x,size.height))
            drawLine(colors.outlineVariant, Offset(0f,y), Offset(size.width,y))
        }
        fun point(p: List<Double>) = Offset(p[0].toFloat() * size.width, p[1].toFloat() * size.height)
        fun path(vertices: Polygon, close: Boolean) = Path().apply {
            vertices.map(::point).forEachIndexed { i, p -> if (i == 0) moveTo(p.x,p.y) else lineTo(p.x,p.y) }
            if (close) close()
        }
        for (s in shapes) drawPath(path(s.vertices, s.points == null), colors.primary, style = Stroke(unit))
        for (s in masks) {
            val region = path(s.vertices, true)
            drawPath(region, colors.error.copy(alpha = .24f))
            drawPath(region, colors.error, style = Stroke(unit, pathEffect = PathEffect.dashPathEffect(floatArrayOf(unit*3,unit*2))))
        }
        for (mask in host) drawPath(path(mask, true), colors.onSurfaceVariant)
        drawing?.selected?.vertices?.forEachIndexed { i, p ->
            val radius = if (i == drawing.vertex) 3.5f * unit else 2 * unit
            drawCircle(colors.surface, radius + unit, point(p))
            drawCircle(colors.onSurface, radius, point(p))
        }
    }
}
