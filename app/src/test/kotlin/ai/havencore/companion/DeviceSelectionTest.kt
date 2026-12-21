package ai.havencore.companion

import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.kiosk.*
import org.junit.Assert.*
import org.junit.Test

class DeviceSelectionTest {
    private val lamp = CatalogEntry("light.main", "Reading lamp", true, listOf("power"), device_id = "a",
        device_name = "Lamp 1", area_id = "den", area_name = "Den")
    private val probe = CatalogEntry("sensor.probe", "Air probe", true, emptyList(), device_id = "b")
    private val battery = probe.copy(entity_id = "sensor.battery", device_id = "a", device_class = "battery")
    private val camera = lamp.copy(entity_id = "camera.front")
    private val missing = lamp.copy(entity_id = "light.missing", available = false)
    private val empty = LayoutDocument(emptyList())

    @Test fun eligibilityGroupingAndExactChannels() {
        val channels = Catalog(emptyMap(), listOf(battery, probe, lamp, camera)).channels()
        assertEquals(listOf(probe, lamp, battery), channels)
        assertTrue(lamp.matches("LAMP 1", "den", "light", "Lights"))
        assertTrue(lamp.matches("den", null, null, "Lights"))
        assertTrue(probe.matches("Sensors", "", "sensor", "Sensors"))
        assertFalse(probe.matches("", "den", null, "Sensors"))
        assertFalse(lamp.matches("", "", null, "Lights"))
        assertFalse(lamp.matches("", null, "sensor", "Lights"))
        val selection = empty.select(listOf(lamp, probe, lamp, camera, missing), true)
        assertEquals(mapOf(lamp.entity_id to emptyList<String>(), probe.entity_id to emptyList()), selection.access)
        assertEquals(mapOf(probe.entity_id to emptyList<String>()), selection.select(listOf(lamp), false).access)
        assertEquals(listOf("power"), lamp.copy(entity_id = "fan.test").controls)
        assertEquals(listOf("power"), lamp.copy(entity_id = "switch.test").controls)
        assertTrue(missing.controls.isEmpty())
        assertTrue(camera.controls.isEmpty())
        assertTrue(lamp.copy(actions = listOf("target")).controls.isEmpty())
        assertEquals(listOf("target"), lamp.copy(entity_id = "climate.test", actions = listOf("target")).controls)
        assertFalse(lamp.copy(actions = emptyList()).permits(selection.tiles.first().copy(actions = listOf("power"))))
    }

    @Test fun scatteredSingleCellsStillFitTheLastControl() {
        val existing = LayoutDocument((0..62).map {
            Tile("sensor.row_$it", mapOf("1" to Cell(0, it * 6 + minOf(it, 6), 1, 6)))
        })
        val full = existing.select(listOf(lamp), true)
        assertEquals(existing.tiles, full.tiles.dropLast(1))
        assertEquals(Cell(0, 6, 1, 1), full.tiles.last().grids["1"])
    }

    @Test fun bulkAdditionIsAtomicAndPreservesAllSavedWidthsAndSpans() {
        val tile = Tile(lamp.entity_id, mapOf("1" to Cell(0, 2, 1, 3), "4" to Cell(2, 0, 2, 2)),
            listOf("power"), "Custom label")
        val before = LayoutDocument(listOf(tile), header = "thin")
        val rows = (1..64).map { lamp.copy(entity_id = "light.row_$it") }
        assertSame(before, before.select(rows, true))
        val full = before.select(rows.dropLast(1) + missing + camera, true)
        assertEquals(64, full.tiles.size)
        assertEquals(tile, full.tiles.first())
        assertEquals("thin", full.header)
        assertTrue(full.tiles.drop(1).all { it.actions.isEmpty() && it.grids.keys == tile.grids.keys })
        for (key in tile.grids.keys) {
            val occupied = mutableSetOf<Pair<Int, Int>>()
            for (item in full.tiles) {
                val cell = item.grids.getValue(key)
                for (x in cell.x until cell.x + cell.width) for (y in cell.y until cell.y + cell.height) {
                    assertTrue(x in 0 until key.toInt() && y in 0..383 && occupied.add(x to y))
                }
            }
        }
        assertEquals(before, full.select(rows, false))
    }
}
