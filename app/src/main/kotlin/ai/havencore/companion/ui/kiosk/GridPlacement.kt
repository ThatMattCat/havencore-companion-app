package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.pairing.Cell
import ai.havencore.companion.pairing.LayoutDocument
import kotlin.math.abs

internal const val MaxRows = 384
internal const val MaxSpan = 6
internal typealias Cells = Map<String, Cell>
internal val Cells.bottom get() = values.maxOfOrNull { it.y + it.height } ?: 0

internal fun minWidth(id: String, columns: Int) = if (id.startsWith("camera.")) minOf(2, columns) else 1
internal fun minHeight(id: String) = if (id.startsWith("camera.")) 2 else 1

internal enum class Corner(val left: Boolean, val top: Boolean) {
    TopLeft(true, true), TopRight(false, true), BottomLeft(true, false), BottomRight(false, false)
}

/** Integer deltas from the initial pointer position, never from an intermediate frame. */
internal fun Cell.shift(id: String, columns: Int, dx: Int, dy: Int, corner: Corner?): Cell {
    if (corner == null) return copy(x = (x + dx).coerceIn(0, columns - width),
        y = (y + dy).coerceIn(0, MaxRows - height))
    val w = (width + if (corner.left) -dx else dx)
        .coerceIn(minWidth(id, columns), if (corner.left) x + width else columns - x)
    val h = (height + if (corner.top) -dy else dy)
        .coerceIn(minHeight(id), minOf(MaxSpan, if (corner.top) y + height else MaxRows - y))
    return Cell(if (corner.left) x + width - w else x, if (corner.top) y + height - h else y, w, h)
}

private fun Cell.overlaps(other: Cell) = x < other.x + other.width && other.x < x + width &&
    y < other.y + other.height && other.y < y + height

/** Shared by initial packing, displacement and publication checks. */
internal class Occupancy(private val columns: Int) {
    init { require(columns in 1..4) }
    private val used = BooleanArray(columns * MaxRows)

    private fun fits(cell: Cell): Boolean {
        if (cell.width !in 1..columns || cell.height !in 1..MaxSpan ||
            cell.x !in 0..columns - cell.width || cell.y !in 0..MaxRows - cell.height) return false
        for (y in cell.y until cell.y + cell.height) {
            for (x in cell.x until cell.x + cell.width) if (used[y * columns + x]) return false
        }
        return true
    }

    fun reserve(id: String, cell: Cell): Boolean {
        if (cell.width < minWidth(id, columns) || cell.height < minHeight(id) || !fits(cell)) return false
        for (y in cell.y until cell.y + cell.height) {
            used.fill(true, y * columns + cell.x, y * columns + cell.x + cell.width)
        }
        return true
    }

    /** Prefer the nearest vacancy. Break ties by reading order. */
    fun free(width: Int, height: Int, near: Cell? = null): Cell? {
        var best: Cell? = null
        var distance = Int.MAX_VALUE
        for (y in 0..MaxRows - height) {
            if (near != null && y - near.y >= distance) break
            for (x in 0..columns - width) {
                val cost = if (near == null) 0 else abs(x - near.x) + abs(y - near.y)
                if (cost >= distance) continue
                val candidate = Cell(x, y, width, height)
                if (!fits(candidate)) continue
                if (near == null) return candidate
                best = candidate
                distance = cost
            }
        }
        return best
    }
}

/** Keep every unaffected tile and gap. A fragmented full grid may have no legal solution. */
internal fun Cells.place(id: String, target: Cell, columns: Int): Cells? {
    val start = getValue(id)
    if (start == target) return this
    val occupied = Occupancy(columns)
    if (!occupied.reserve(id, target)) return null
    val result = toMutableMap()
    result[id] = target
    val displaced = mutableListOf<String>()
    for ((key, cell) in this) {
        if (key == id) continue
        if (target.overlaps(cell)) displaced.add(key)
        else if (!occupied.reserve(key, cell)) return null
    }
    for (key in displaced) {
        val cell = getValue(key)
        if (displaced.size == 1 && cell.width == start.width && cell.height == start.height &&
            occupied.reserve(key, start)) {
            result[key] = start
        } else {
            val next = occupied.free(cell.width, cell.height, cell) ?: return null
            check(occupied.reserve(key, next))
            result[key] = next
        }
    }
    return result
}

internal fun LayoutDocument.validGrids(): Boolean {
    val keys = tiles.firstOrNull()?.grids?.keys ?: return true
    if (keys.isEmpty() || tiles.any { it.grids.keys != keys }) return false
    return keys.all { key ->
        if (key !in setOf("1", "2", "3", "4")) return false
        val occupied = Occupancy(key.toInt())
        tiles.all { occupied.reserve(it.entity_id, it.grids.getValue(key)) }
    }
}

internal fun LayoutDocument.withGrid(columns: Int, cells: Cells?): LayoutDocument {
    val key = columns.toString()
    return copy(tiles = tiles.map { tile ->
        tile.copy(grids = if (cells == null) tile.grids - key
            else tile.grids + (key to cells.getValue(tile.entity_id)))
    })
}
