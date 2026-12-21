package ai.havencore.companion

import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.kiosk.*
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class GridPlacementTest {
    private val original = mapOf(
        "light.a" to Cell(0, 0, 1, 2), "light.b" to Cell(1, 0, 1, 2),
        "sensor.c" to Cell(2, 1, 1, 1), "sensor.d" to Cell(3, 4, 1, 1),
    )

    @Test fun movesSwapOnlyMatchingSizesAndDisplaceLocally() {
        val a = original.getValue("light.a")
        val b = original.getValue("light.b")
        assertEquals(original + mapOf("light.a" to b, "light.b" to a), original.place("light.a", b, 4))
        val large = original.place("light.a", Cell(0, 0, 3, 2), 4)!!
        assertEquals(Cell(3, 0, 1, 2), large["light.b"])
        assertEquals(Cell(2, 2, 1, 1), large["sensor.c"])
        assertEquals(original["sensor.d"], large["sensor.d"])
        val gap = Cell(3, 2, 1, 2)
        assertEquals(original + ("light.a" to gap), original.place("light.a", gap, 4))
        assertSame(original, original.place("light.a", a, 4))
    }

    @Test fun fragmentedGridRefusesAnImpossibleDropWithoutShrinkingNeighbors() {
        val full = (0..63).associate { "sensor.$it" to Cell(0, it * 6, 1, 6) }
        assertNull(full.place("sensor.0", Cell(0, 1, 1, 6), 1))
        assertNotNull(full.place("sensor.0", Cell(0, 6, 1, 6), 1))
    }

    @Test fun publicationChecksAllWidthsEvenWhenTheCurrentGridIsValid() {
        val doc = LayoutDocument(original.map { (id, cell) -> Tile(id, mapOf("4" to cell)) })
        assertTrue(doc.validGrids())
        assertTrue(LayoutDocument(emptyList()).validGrids())
        assertFalse(doc.withGrid(4, null).validGrids())
        assertFalse(doc.withGrid(5, original).validGrids())
        assertFalse(doc.copy(tiles = doc.tiles + Tile("sensor.new", emptyMap())).validGrids())
        val a = doc.tiles.first()
        for (cell in listOf(Cell(-1, 0, 1, 1), Cell(1, 0, 1, 1), Cell(0, 0, 0, 1),
            Cell(0, 0, 1, 7), Cell(0, 383, 1, 2), Cell(Int.MAX_VALUE, 0, 1, 1))) {
            val bad = doc.withGrid(4, original + (a.entity_id to cell))
                .withGrid(1, original.keys.withIndex().associate { (i, id) -> id to Cell(0, i, 1, 1) })
            assertFalse(bad.validGrids())
            val state = DisplayState(Connection.Online, Dashboard("id", "a", "r", "Room", emptyList(), dashboard = doc))
            assertThrows(IllegalArgumentException::class.java) {
                OwnerDraft(state).apply { document = bad }.publication(state)
            }
        }
        val camera = LayoutDocument(listOf(Tile("camera.one", mapOf("2" to Cell(0, 0, 1, 1)))))
        assertFalse(camera.validGrids())
    }

    @Test fun randomizedPlacementKeepsBoundsAnchorGapsAndNeighborSizes() {
        val rng = Random(32)
        for (columns in 1..4) {
            var cells: Cells = (0 until 64).associate {
                (if (it == 0) "camera.one" else "sensor.$it") to Cell(0, it * 3, if (it == 0) minOf(columns, 2) else 1, 2)
            }
            repeat(1500) {
                val id = cells.keys.random(rng)
                val start = cells.getValue(id)
                val corner = (Corner.entries + null).random(rng)
                val next = start.shift(id, columns, rng.nextInt(-5, 6), rng.nextInt(-400, 401), corner)
                if (corner != null) {
                    assertEquals(if (corner.left) start.x + start.width else start.x,
                        if (corner.left) next.x + next.width else next.x)
                    assertEquals(if (corner.top) start.y + start.height else start.y,
                        if (corner.top) next.y + next.height else next.y)
                }
                val placed = cells.place(id, next, columns) ?: return@repeat
                assertEquals(next, placed[id])
                assertEquals(cells.keys, placed.keys)
                val used = mutableSetOf<Pair<Int, Int>>()
                for ((key, box) in placed) {
                    assertTrue(box.width in (if (key.startsWith("camera.")) minOf(2, columns) else 1)..columns)
                    assertTrue(box.height in (if (key.startsWith("camera.")) 2 else 1)..6)
                    if (key != id) {
                        val old = cells.getValue(key)
                        assertEquals(old.copy(x = box.x, y = box.y), box)
                        if (old.x >= next.x + next.width || old.y >= next.y + next.height ||
                            old.x + old.width <= next.x || old.y + old.height <= next.y) assertEquals(old, box)
                    }
                    for (x in box.x until box.x + box.width) for (y in box.y until box.y + box.height) {
                        assertTrue(x in 0 until columns && y in 0..383 && used.add(x to y))
                    }
                }
                cells = placed
            }
        }
    }
}
