package ai.havencore.companion

import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.requestTarget
import ai.havencore.companion.ui.kiosk.*
import org.junit.Assert.*
import org.junit.Test

class DisplayControlsTest {
    private val fan = Reading("fan.office", "Fan", "on", "2026-12-20T08:00:00Z", true,
        actions = listOf("speed"), speed = 33, speed_count = 3)
    private val lamp = Reading("light.desk", "Lamp", "on", fan.updated, true, brightness = 50,
        actions = listOf("brightness"), area_id = "den")
    private fun room(row: Reading, grants: List<String> = row.liveActions) =
        Dashboard("tablet", "session", "den", "Den", listOf(row), revision = 4,
            dashboard = LayoutDocument(listOf(Tile(row.entity_id, emptyMap(), grants))))

    @Test fun catalogAcceptsIndependentSubsetsAndRejectsOtherDomains() {
        val catalog = CatalogEntry(fan.entity_id, fan.name, true, listOf("power", "brightness", "speed"))
        assertEquals(listOf("power", "speed"), catalog.controls)
        for (actions in listOf(emptyList(), listOf("power"), listOf("speed"), listOf("power", "speed"))) {
            assertTrue(catalog.permits(Tile(fan.entity_id, emptyMap(), actions)))
        }
        for (actions in listOf(listOf("brightness"), listOf("speed", "speed"), listOf("speed", "target"))) {
            assertFalse(catalog.permits(Tile(fan.entity_id, emptyMap(), actions)))
        }
    }

    @Test fun allowOnlyExactStepsOnTheCurrentPoweredDevice() {
        for (count in 2..100) {
            val row = fan.copy(speed_count = count, speed = 100)
            val room = room(row)
            val levels = (0..101).mapNotNull { row.levelCommand(room, it)?.speed }
            assertEquals((1 until count).map { it * 100 / count }, levels)
        }
        for (count in listOf(null, -1, 0, 1, 101)) assertNull(fan.copy(speed_count = count).levelCommand(room(fan), 100))
        for (row in listOf(fan, lamp)) {
            val room = room(row)
            assertNull(row.command(room))
            assertNull(row.requestTarget(room))
            assertNull(row.levelCommand(room, 0))
            assertNull(row.levelCommand(room, 101))
            for (state in listOf("off", "stale", "unknown", "unavailable")) {
                assertNull(row.copy(state = state).levelCommand(room, 100))
            }
            for (other in listOf(row.copy(controllable = false), row.copy(actions = null),
                row.copy(updated = null), row.copy(actions = listOf("power")))) {
                assertNull(other.levelCommand(room, 100))
            }
            assertNull(row.levelCommand(room(row, listOf("power")), 100))
            assertNull(row.levelCommand(room.copy(dashboard = null, revision = 0), 100))
            assertThrows(IllegalStateException::class.java) { room.checkAccess(row.copy(actions = listOf("power"))) }
            val command = row.levelCommand(room, 100)!!
            assertEquals(4L, command.revision)
            assertNull(command.power)
            assertNull(command.target)
            val actual = row.copy(updated = "2026-12-20T08:00:01Z", speed = command.speed, brightness = command.brightness)
            assertTrue(command.confirmedBy(DisplayResult("confirmed", actual)))
            assertFalse(command.confirmedBy(DisplayResult("unconfirmed", actual)))
            for (bad in listOf(row.copy(updated = actual.updated), actual.copy(updated = row.updated),
                actual.copy(state = "off"), actual.copy(entity_id = "switch.other"))) {
                assertFalse(command.confirmedBy(DisplayResult("confirmed", bad)))
            }
        }
    }
}
