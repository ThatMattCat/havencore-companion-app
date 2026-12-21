package ai.havencore.companion

import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.kiosk.*
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class DeviceTilesTest {
    @Test fun precisionUsesClassAndUnitAndKeepsSmallReadingsDistinct() {
        fun show(n: String, unit: String?, kind: String?, precision: Int? = null) =
            formatReading(n.toBigDecimal(), unit, kind, precision, Locale.US)
        assertEquals("72°F", show("71.8234", "°F", "temperature"))
        assertEquals("46%", show("45.5", "%", "humidity"))
        assertEquals("84%", show("84.34", "%", "battery"))
        assertEquals("84.34%", show("84.34", "%", null))
        assertEquals("640 ppm", show("639.73", "ppm", "carbon_dioxide"))
        assertEquals("310 lx", show("309.6", "lx", "illuminance"))
        assertEquals("435 W", show("435.4", "W", "power"))
        assertEquals("1014 hPa", show("1014.2", "hPa", "pressure"))
        assertEquals("7.3 mph", show("7.331", "mph", "wind_speed"))
        assertEquals("0.6 mm", show("0.59", "mm", "precipitation"))
        assertEquals("119.8 V", show("119.82", "V", "voltage"))
        assertEquals("0.08 A", show("0.075", "A", "current"))
        assertEquals("1.26 kW", show("1.2567", "kW", "power"))
        assertEquals("5.31 kWh", show("5.305", "kWh", "energy"))
        assertEquals("0.03 in", show(".031", "in", "precipitation"))
        assertEquals("2.35", show("2.346", null, null))
        assertEquals("2.3", formatReading("2.340".toBigDecimal(), null, null, locale = Locale.US, hint = 1))
        assertEquals("<0.01 kW", show("0.00012", "kW", "power"))
        assertEquals(">-0.01 kW", show("-0.00012", "kW", "power"))
        assertEquals("0 kW", show("0.000", "kW", "power"))
        assertEquals("2 kW", show("2.41", "kW", "power", 0))
        assertEquals("2.0%", show("2.03", "%", "humidity", 1))
        assertEquals("2.00°C", show("2", "°C", "temperature", 2))
        assertEquals("2,35 kW", formatReading("2.345".toBigDecimal(), "kW", "power", locale = Locale.GERMANY))
        assertEquals("21.25°C", formatReading("21.250".toBigDecimal(), "°C", "temperature", 0, Locale.US, exact = true))
    }

    @Test fun preferLabelsThenDeviceNamesAndDisambiguateChannelsWithoutIds() {
        val rows = listOf(
            Reading("light.living", "Wall", "off", device_name = "Living Room Light 1"),
            Reading("sensor.t", "Hall Temperature", "18", device_name = "Hall"),
            Reading("sensor.h", "Humidity", "50", device_name = "Hall"),
            Reading("switch.a", "Outlet", "off", area_name = "Office"),
            Reading("switch.b", "Outlet", "off", area_name = "Loft"),
            Reading("sensor.missing", "sensor.missing", "unavailable"),
            Reading("fan.d", "Fan", "off", device_name = "Air circulator"),
            Reading("sensor.a", "Spare", "unknown"), Reading("sensor.b", "Spare", "unknown"),
            Reading("sensor.c", "Spare · 1", "unknown"),
        )
        val layout = LayoutDocument(rows.map { Tile(it.entity_id, emptyMap(), label = "Quiet fan".takeIf { _ -> it.domain == "fan" }) })
        val names = layout.devices(rows.reversed(), "Device")
        assertEquals(listOf("Living Room Light 1", "Hall Temperature", "Hall · Humidity", "Outlet · Office",
            "Outlet · Loft", "Device", "Quiet fan", "Spare · 2", "Spare · 3", "Spare · 1"), names.map { it.title })
        assertEquals(2, names.count { it.duplicate })
    }

    @Test fun switchingWidthsAndFiltersPreservesIndependentRectanglesAndGaps() {
        val rows = listOf(Reading("sensor.r", "Reading", "44"), Reading("fan.f", "Fan", "off"))
        val doc = LayoutDocument(listOf(
            Tile("sensor.r", mapOf("4" to Cell(2, 2, 2, 1), "3" to Cell(0, 0, 3, 1))),
            Tile("fan.f", mapOf("4" to Cell(0, 0, 2, 4), "3" to Cell(2, 1, 1, 2))),
        ))
        val devices = doc.devices(rows, "Device")
        val original = placeTiles(devices, 4, false)
        assertEquals(Cell(2, 2, 2, 1), original["sensor.r"])
        assertEquals(Cell(2, 1, 1, 2), placeTiles(devices, 3, false)["fan.f"])
        assertEquals(Cell(0, 1, 1, 2), placeTiles(devices, 1, false)["fan.f"])
        assertEquals(Cell(0, 0, 1, 2), placeTiles(devices.takeLast(1), 4, true)["fan.f"])
        assertEquals(original, placeTiles(devices, 4, false))
    }

    @Test fun malformedOrIncompleteGridsReflowWithoutOverlap() {
        val rows = (1..64).map { Reading("light.l$it", "Lamp $it", "on") }
        val doc = LayoutDocument(rows.map { Tile(it.entity_id, mapOf("4" to Cell(0, 0, 1, 1))) })
        for (columns in 1..4) {
            val cells = placeTiles(doc.devices(rows, "Device"), columns, false)
            val used = mutableSetOf<Pair<Int, Int>>()
            cells.values.forEach { cell ->
                assertTrue(cell.x in 0 until columns)
                repeat(cell.height) { assertTrue(used.add(cell.x to cell.y + it)) }
            }
            assertEquals(128, used.size)
        }
    }

    @Test fun rendererNeverUpgradesTheLiveGrantOrAnUnknownDomain() {
        val light = Reading("light.test", "Lamp", "on", "2026-12-20T09:01:02Z", true)
        val tile = Tile(light.entity_id, emptyMap(), actions = listOf("power"))
        fun can(row: Reading, config: Tile = tile) = DeviceTile(config, row, row.name, false).writable
        assertTrue(can(light))
        for (state in listOf("unknown", "unavailable", "stale")) assertFalse(can(light.copy(state = state)))
        assertFalse(can(light.copy(controllable = false)))
        assertFalse(can(light, tile.copy(actions = emptyList())))
        for (domain in listOf("switch", "fan", "future")) assertFalse(can(light.copy(entity_id = "$domain.test")))
    }
}
