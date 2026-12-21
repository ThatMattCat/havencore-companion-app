package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.Cell
import ai.havencore.companion.ui.theme.HavenTokens.Dashboard as Grid
import ai.havencore.companion.ui.theme.HavenTokens.Layout.TouchTarget
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

/** Pointer coordinates stay relative to the viewport while the grid scrolls under them. */
internal class GridDrag(
    val id: String, private val corner: Corner?, private val before: Cells, private val start: Offset,
    private val step: Offset, private val columns: Int, private val initialScroll: Int,
) {
    var cancelled = false
    var pointer by mutableStateOf(start)
        private set
    var translation by mutableStateOf(Offset.Zero)
        private set
    var placement by mutableStateOf<Cells?>(before)
        private set
    private val origin = before.getValue(id)
    private val limit = minOf(before.bottom, MaxRows - origin.height)
    private var last = origin

    fun update(at: Offset, scroll: Int) {
        pointer = at
        val x = (at.x - start.x) / step.x
        val y = (at.y - start.y + scroll - initialScroll) / step.y
        val next = origin.shift(id, columns, x.roundToInt(),
            if (corner == null) minOf(y.roundToInt(), limit - origin.y) else y.roundToInt(), corner)
        // The outline marks the snapped destination. The tile stays under the pointer.
        if (corner == null) translation = Offset(
            ((origin.x + x).coerceIn(0f, (columns - origin.width).toFloat()) - next.x) * step.x,
            ((origin.y + y).coerceIn(0f, limit.toFloat()) - next.y) * step.y,
        )
        if (next != last) {
            placement = before.place(id, next, columns)
            last = next
        }
    }
}

private class Viewport {
    var top = 0f
    var grid by mutableStateOf(Offset.Zero)
}

@Composable
private fun GridViewport(
    gesture: MutableState<GridDrag?>, viewport: Viewport, cells: Cells, edits: GridEdits, selected: String?,
    step: Offset, handle: Float, height: Float, space: Float, rtl: Boolean,
    select: (String) -> Unit, edit: () -> Unit, commit: (String, Cells?, Boolean) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val currentSelected by rememberUpdatedState(selected)
    val drag = gesture.value
    val columns = edits.columns
    val scroll = edits.scroll
    val direction by remember(drag, height, handle) {
        derivedStateOf {
            when {
                drag == null -> 0
                drag.pointer.y < handle -> -1
                drag.pointer.y > height - handle -> 1
                else -> 0
            }
        }
    }
    LaunchedEffect(drag, direction) {
        if (drag == null || direction == 0) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val frame = withFrameNanos { it }
            val seconds = ((frame - last) / 1e9f).coerceAtMost(.05f)
            last = frame
            if (scroll.scrollBy(step.y * 4 * direction * seconds) == 0f) break
            drag.update(drag.pointer, scroll.value)
        }
    }
    LaunchedEffect(edits.reveal) {
        val id = edits.reveal ?: return@LaunchedEffect
        withFrameNanos { }
        val cell = cells.getValue(id)
        val y = viewport.grid.y - viewport.top + cell.y * step.y
        val end = y + cell.height * step.y
        if (y < 0 || end > height) scroll.scrollBy(if (y < 0 || end - y > height) y - space else end - height)
        edits.reveal = null
    }
    // Capture only tile touches. Swipes in gaps and margins scroll normally.
    val gestures = Modifier.pointerInput(gesture, step, columns, edits, rtl) {
        fun logical(p: Offset) = if (rtl) Offset(size.width - p.x, p.y) else p
        awaitEachGesture {
            val down = awaitFirstDown(pass = PointerEventPass.Initial)
            val p = logical(down.position) - viewport.grid + Offset(0f, viewport.top)
            val (key, cell) = cells.entries.firstOrNull { (id, b) ->
                val pad = if (currentSelected == id) space / 2 else 0f
                p.x in b.x * step.x - pad..(b.x + b.width) * step.x - space + pad &&
                    p.y in b.y * step.y - pad..(b.y + b.height) * step.y - space + pad
            } ?: return@awaitEachGesture
            val again = currentSelected == key
            val corner = if (!again) null else Corner.entries.find { c ->
                val x = if (c.left) p.x - cell.x * step.x else (cell.x + cell.width) * step.x - space - p.x
                val y = if (c.top) p.y - cell.y * step.y else (cell.y + cell.height) * step.y - space - p.y
                x < handle - space / 2 && y < handle - space / 2
            }
            down.consume()
            select(key)
            val motion = GridDrag(key, corner, cells, logical(down.position), step, columns, scroll.value)
            var moving = false
            try {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                    if (motion.cancelled || change.id != down.id || change.isConsumed) break
                    val up = change.changedToUp()
                    if (!moving && (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                        moving = true
                        gesture.value = motion
                    }
                    change.consume()
                    if (moving) motion.update(logical(change.position), scroll.value)
                    if (up) {
                        if (moving) commit(key, motion.placement, false)
                        else if (again && corner == null) edit()
                        break
                    }
                }
            } finally {
                gesture.value = null
            }
        }
    }
    Column(Modifier.fillMaxSize().then(gestures).verticalScroll(scroll), content = content)
}

@Composable
internal fun EditorGrid(
    tiles: List<DeviceTile>, cells: Cells, visible: Cells, edits: GridEdits, selected: String?,
    gutter: Dp, unit: Dp, gap: Dp, afterSave: Set<String>, added: List<String>, invalid: List<String>,
    gesture: MutableState<GridDrag?>, select: (String) -> Unit, edit: () -> Unit,
    commit: (String, Cells?, Boolean) -> Unit, above: @Composable () -> Unit,
) {
    val drag = gesture.value
    val columns = edits.columns
    val colors = MaterialTheme.colorScheme
    val viewport = remember { Viewport() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { viewport.top = it.positionInRoot().y }) {
        val pitch = (maxWidth - gutter * 2 + gap) / columns
        val stride = unit + gap
        val (step, handle, height) = with(LocalDensity.current) {
            Triple(Offset(pitch.toPx(), stride.toPx()), TouchTarget.toPx(), maxHeight.toPx())
        }
        val space = with(LocalDensity.current) { gap.toPx() }
        val rows = minOf(MaxRows, maxOf(cells.bottom, visible.bottom) + 1)
        GridViewport(gesture, viewport, cells, edits, selected, step, handle, height, space, rtl,
            select, edit, commit) {
            Column(Modifier.fillMaxWidth().padding(horizontal = gutter).padding(top = Space.md),
                verticalArrangement = Arrangement.spacedBy(Space.sm)) { above() }
            if (selected == null) return@GridViewport
            val outline = colors.outlineVariant
            val radius = MaterialTheme.shapes.large
            val primary = colors.primary
            val target = drag?.let { visible.getValue(it.id) }
            Box(Modifier.padding(horizontal = gutter, vertical = Space.md).fillMaxWidth().height(stride * rows - gap)
                .onGloballyPositioned { viewport.grid = it.positionInRoot() }
                .drawBehind {
                    val dash = Space.xs.toPx()
                    val stroke = Stroke(Grid.Border.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)))
                    val curve = CornerRadius(Space.xl.toPx())
                    fun left(x: Int, width: Int) = (if (rtl) columns - x - width else x) * step.x
                    // Only draw rows near the viewport, even across large gaps.
                    val first = ((viewport.top - viewport.grid.y) / step.y).toInt()
                    val start = maxOf(0, first - 1)
                    val end = minOf(rows, first + (height / step.y).toInt() + 2)
                    for (row in start until end) for (x in 0 until columns) {
                        if (visible.values.any { x in it.x until it.x + it.width && row in it.y until it.y + it.height }) continue
                        drawRoundRect(outline, Offset(left(x, 1), row * step.y), Size(step.x - space, step.y - space),
                            cornerRadius = curve, style = stroke)
                    }
                    if (target != null) {
                        val position = Offset(left(target.x, target.width), target.y * step.y)
                        val span = Size(step.x * target.width - space, step.y * target.height - space)
                        drawRoundRect(primary.copy(alpha = .15f), position, span, curve)
                        drawRoundRect(primary, position, span, curve, style = stroke)
                    }
                }) {
                val ordered = tiles.sortedBy { visible.getValue(it.tile.entity_id).run { y * columns + x } }
                for (tile in ordered) key(tile.tile.entity_id) {
                    val id = tile.tile.entity_id
                    val cell = visible.getValue(id)
                    val active = selected == id
                    val location = label(S.arrange_location, cell.x + 1, cell.y + 1, cell.width, cell.height)
                    val action = label(if (active) S.editor_detail else S.arrange_select, tile.title)
                    val modifier = Modifier.offset(pitch * cell.x, stride * cell.y)
                        .size(pitch * cell.width - gap, stride * cell.height - gap)
                        .zIndex(if (active) 1f else 0f)
                        .then(if (drag?.id == id) Modifier.offset { drag.translation.round() } else Modifier)
                        .onFocusChanged { if (it.isFocused && drag == null) select(id) }
                        .onPreviewKeyEvent { event ->
                            if (drag != null || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            val delta = when (event.key) {
                                Key.DirectionLeft -> (if (rtl) 1 else -1) to 0
                                Key.DirectionRight -> (if (rtl) -1 else 1) to 0
                                Key.DirectionUp -> 0 to -1
                                Key.DirectionDown -> 0 to 1
                                Key.Enter, Key.Spacebar, Key.DirectionCenter -> {
                                    select(id)
                                    edit()
                                    return@onPreviewKeyEvent true
                                }
                                else -> return@onPreviewKeyEvent false
                            }
                            select(id)
                            val dest = cell.shift(id, columns, delta.first, delta.second,
                                if (event.isShiftPressed) Corner.BottomRight else null)
                            commit(id, cells.place(id, dest, columns), true)
                            true
                        }
                        .semantics(mergeDescendants = true) {
                            this.selected = active
                            stateDescription = location
                            role = Role.Button
                            onClick(action) {
                                if (active) edit() else select(id)
                                true
                            }
                        }.focusable()
                    Box(modifier) {
                        val narrow = pitch * cell.width - gap < TouchTarget * 4 * LocalDensity.current.fontScale
                        ArrangementCard(tile, cell, id in afterSave, id in added, id in invalid, narrow)
                        if (active) {
                            val rim = colors.surface
                            Box(Modifier.matchParentSize().border(Grid.Border * 3, primary, radius))
                            Canvas(Modifier.matchParentSize()) {
                                val r = Space.sm.toPx()
                                for (corner in Corner.entries) {
                                    val center = Offset(if (corner.left) 0f else size.width, if (corner.top) 0f else size.height)
                                    drawCircle(rim, r + Grid.Border.toPx() * 3, center)
                                    drawCircle(primary, r, center)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArrangementCard(
    item: DeviceTile, cell: Cell, afterSave: Boolean, added: Boolean, invalid: Boolean, narrow: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val tall = cell.height > 1
    val light = item.kind == TileKind.Light
    val active = item.row.state == "on" && item.kind.rows > 1
    val accent = if (active && light) colors.tertiary else colors.primary
    val tint = if (active) lerp(colors.surface, if (light) colors.tertiaryContainer else colors.primaryContainer, .8f)
        else colors.surface
    val value = if (item.kind == TileKind.Camera) label(S.camera_preview_hidden)
        else if (afterSave) label(S.editor_after_save) else item.reading?.display()
        ?: readingValue(item.row, tile = item.tile)
    val status = when {
        invalid -> label(S.editor_check)
        item.kind == TileKind.Camera -> label(S.camera_permission)
        added -> label(S.editor_new)
        item.tile.actions.isNotEmpty() -> label(S.arrange_control)
        item.kind.rows > 1 -> label(S.grid_view)
        else -> null
    }
    val details: @Composable () -> Unit = {
        Text(item.title, color = if (tall) colors.onSurface else colors.onSurfaceVariant,
            style = when {
                tall && !narrow -> type.titleLarge
                tall -> type.titleMedium
                narrow -> type.bodyMedium
                else -> type.bodyLarge
            },
            maxLines = if (tall) 2 else 1, overflow = TextOverflow.Ellipsis)
        Text(value, style = when {
            item.reading != null && value.length < 10 && status == null -> type.headlineSmall
            tall -> type.bodyLarge
            else -> type.bodyMedium
        },
            color = when {
                item.row.unavailable && !afterSave -> colors.error
                active -> accent
                else -> colors.onSurface
            }, maxLines = if (tall) 2 else 1, overflow = TextOverflow.Ellipsis)
    }
    val access: @Composable () -> Unit = {
        if (status != null) Text(status, style = type.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = when {
                invalid -> colors.error
                added -> colors.primary
                else -> colors.secondary
            })
    }
    val frame = Modifier.fillMaxSize()
        .background(Brush.linearGradient(listOf(tint, colors.surface)), MaterialTheme.shapes.large)
        .padding(horizontal = if (narrow) Space.sm else Space.md, vertical = if (tall) Space.md else Space.sm)
    if (tall) {
        Column(frame, verticalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TileIcon(item.kind, active, accent, Modifier.size(TouchTarget + Space.md))
                access()
            }
            Column { details() }
        }
    } else {
        Row(frame, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            TileIcon(item.kind, active, accent, Modifier.size(if (narrow) Space.xxl else Space.xxl + Space.sm))
            Column(Modifier.weight(1f)) {
                details()
                access()
            }
        }
    }
}
