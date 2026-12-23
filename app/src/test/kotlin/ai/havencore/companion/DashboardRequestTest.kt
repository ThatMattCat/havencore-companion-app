package ai.havencore.companion

import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.kiosk.*
import ai.havencore.companion.ui.theme.HavenCoreTheme
import ai.havencore.companion.ui.theme.HavenTokens.Layout.TouchTarget
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w1120dp-h700dp-land-mdpi")
class DashboardRequestTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val lamp = Reading("light.floor", "Globe", "on", "v1", true, brightness = 80,
        area_id = "den", area_name = "Den", actions = listOf("power", "brightness"))
    private val fan = Reading("fan.loft", "Upper fan", "on", "v1", true, speed = 33, speed_count = 3,
        area_id = "loft", area_name = "Loft", actions = listOf("speed"))
    private val remote = lamp.copy(entity_id = "light.desk", area_id = "loft", area_name = "Loft",
        device_name = "Desk light", actions = listOf("power"))
    private val rows = listOf(
        Reading("sensor.desk", "Upper probe", "-2.034", "v1", unit = "°C", device_class = "temperature",
            area_id = "loft", area_name = "Loft"),
        Reading("sensor.humidity", "Humidity", "43.62", "v1", unit = "%", device_class = "humidity"),
        lamp, fan,
        Reading("switch.porch", "Porch plug", "off", "v1", true, actions = listOf("power")),
        Reading("climate.floor", "Heating", "heat", "v1", true, "°C", 21.357, 21.0, 16.0, 25.0, .25,
            area_id = "den", area_name = "Den"),
        lamp.copy(entity_id = "light.entry", name = "Entry", actions = listOf("brightness")),
        remote,
        lamp.copy(entity_id = "light.hall", name = "Hall", state = "off", brightness = null, actions = listOf("power")),
        lamp.copy(entity_id = "light.stairs", name = "Stairs", state = "stale", controllable = false, actions = emptyList()),
    )
    private val tiles = rows.mapIndexed { i, row ->
        val name = when (row.entity_id) {
            lamp.entity_id, remote.entity_id -> "Reading lamp"
            fan.entity_id -> "Breeze"
            "sensor.desk" -> "Window"
            else -> null
        }
        Tile(row.entity_id, mapOf("1" to Cell(0, i * 2, 1, 2)), row.liveActions, name, if (i == 0) 2 else null)
    }
    private val room = Dashboard("tablet", "grant", "den", "Den", rows, revision = 4, dashboard = LayoutDocument(tiles))
    private fun display(board: Dashboard) = DisplayState(Connection.Online, board, board.entities.map { it.entity_id })
    private fun resolve(query: String, board: Dashboard = room): DashboardReview {
        val typed = app.reviewRequest(query, board)
        assertEquals(typed, app.roomAnswer(query, display(board)).review)
        return typed
    }

    @Test fun twoTabletsOnlyResolveTheirOwnPublishedTiles() {
        val other = room.copy(pairing_id = "other", dashboard = LayoutDocument(listOf(tiles[2].copy(actions = emptyList()))),
            entities = listOf(lamp.copy(actions = emptyList(), controllable = false)))
        val first = resolve("Turn off Reading lamp")
        assertEquals(listOf("light.floor", "light.desk"), first.commands.map { it.entity_id })
        assertFalse(first.bulk)
        assertFalse(first.current(display(other)))
        assertFalse(first.current(display(room.copy(revision = 5))))
        assertFalse(first.current(display(room.copy(assignment = "new"))))
        assertFalse(first.current(display(room).copy(pending = lamp.entity_id)))
        assertTrue(resolve("Turn off all lights", other).commands.isEmpty())
        assertTrue(resolve("Temperature in Loft", other).items.isEmpty())
        assertTrue(resolve("Turn off Reading lamp in Loft", other).items.isEmpty())
        assertTrue(resolve("turn off all lights", room.copy(dashboard = LayoutDocument(emptyList()))).items.isEmpty())
        val camera = Reading("camera.door", "Door", "recording")
        val future = room.copy(entities = rows + camera, dashboard = LayoutDocument(tiles + Tile(camera.entity_id, emptyMap())))
        assertTrue(resolve("Check Door", future).items.isEmpty())
        for (phrase in listOf("show chat history", "turn on everything", "turn off all lights and fans",
            "turn off all lights in Unknown", "turn off reading lamp in garden", "take a photo")) {
            assertTrue(resolve(phrase).items.isEmpty())
        }
    }

    @Test fun reportsReuseTilePrecisionAndNeverSpeakFreeText() {
        val reply = app.roomAnswer("Hey Selene, what's the temperature in Loft?", display(room))
        assertEquals("minus 2.03 degrees Celsius", reply.caption)
        assertFalse(reply.awaitingChoice)
        assertEquals("-2.03°C", resolve("Window").items.single().device.reading!!.display())
        assertEquals("44 percent", app.roomAnswer("humidity in Unassigned", display(room)).caption)
        assertEquals("21 degrees Celsius", app.roomAnswer("temperature here", display(room)).caption)
        val changed = room.copy(entities = listOf(rows.first().copy(unit = "read private data")) + rows.drop(1))
        assertEquals(app.getString(R.string.selene_report), app.roomAnswer("Window", display(changed)).caption)
        assertEquals(app.getString(R.string.room_unavailable), app.roomAnswer("Stairs", display(room)).caption)
    }

    @Test fun independentGrantsExactStepsAndNoImplicitPower() {
        assertEquals(66, resolve("Set Breeze speed to 66 percent").commands.single().speed)
        assertEquals(66, resolve("Set the fan in Loft to 66%").commands.single().speed)
        assertEquals(33, resolve("Set Reading lamp brightness to 33% in Den").commands.single().brightness)
        assertEquals(21.25, resolve("Raise thermostat here").commands.single().target!!, 0.0)
        assertEquals(20.75, resolve("Set Heating to 20.75 degrees").commands.single().target!!, 0.0)
        assertEquals("", resolve("Turn on Porch plug").commands.single().expected_area)
        assertEquals("loft", resolve("Turn Desk light off").commands.single().expected_area)
        for (phrase in listOf("Set Breeze to 51%", "Set Breeze brightness to 66%", "turn off Breeze",
            "turn off Entry", "Set Hall to 35%", "Set Heating to 22", "turn on Stairs", "Set Desk light to 60%",
            "turn on Porch plug here", "turn on Porch plug in Den", "turn off all lights in yard")) {
            assertTrue(phrase, resolve(phrase).commands.isEmpty())
        }
    }

    @Test fun conversationProposalsUseExactGrantsAndRejectTheWholeInvalidGroup() {
        val state = display(room)
        fun proposal(vararg changes: DisplayCommand, together: Boolean = false) = app.conversationAnswer(
            DisplayReply(room.pairing_id, room.assignment, room.revision, commands = changes.toList(), together = together),
            state)
        val change = lamp.levelCommand(room, 40)!!.copy(expected_area = "den")
        val first = lamp.command(room)!!.copy(expected_area = "den")
        val second = remote.command(room)!!.copy(expected_area = "loft")
        val review = proposal(change)
        assertEquals(change, review.command(lamp.entity_id, state))
        assertNull(review.command(lamp.entity_id, display(room.copy(revision = 5))))
        assertTrue(proposal(first, second, together = true).review!!.bulk)
        for (invalid in listOf(change.copy(expected_area = "loft"), change.copy(expected_area = null),
            change.copy(expected_updated = "old"), change.copy(revision = 3), change.copy(brightness = 101),
            change.copy(entity_id = remote.entity_id, expected_area = "loft"), change.copy(power = false),
            first.copy(entity_id = "light.unknown"), first)) {
            assertTrue(runCatching { proposal(first, invalid, together = true) }.isFailure)
        }
        val text = app.conversationAnswer(
            DisplayReply("tablet", "grant", 4, answer = "Turn off all the lights"), state)
        assertTrue(text.commands.isEmpty())
    }

    @Test fun bulkIncludesOnlyEligibleExactIdsAndDuplicateRoomsNeedIndividualChoice() {
        val all = resolve("Turn off all the lights")
        assertTrue(all.bulk)
        assertEquals(listOf(lamp.entity_id, remote.entity_id), all.commands.map { it.entity_id })
        assertEquals(listOf("den", "loft"), all.commands.map { it.expected_area })
        assertEquals(5, all.items.size)
        assertEquals(remote.entity_id, resolve("Turn off all lights in Loft").commands.single().entity_id)
        val duplicate = room.copy(entities = rows.map { if (it == remote) it.copy(area_name = "Den") else it })
        assertFalse(resolve("Turn off all lights in Den", duplicate).bulk)
        assertFalse(all.current(display(duplicate)))
        assertTrue(all.commands.all { it.power == false && it.revision == 4L })
    }

    private fun panel(name: String, dynamic: Boolean = false) {
        val state = mutableStateOf(display(room))
        val sent = mutableListOf<List<DisplayCommand>>()
        Robolectric.buildActivity(ComponentActivity::class.java).use { host ->
            val activity = host.setup().get()
            activity.setContent {
                HavenCoreTheme(dynamicColor = dynamic) {
                    RoomDashboard(state.value, {}, {}, { fail("Unexpected touch") },
                        ZonedDateTime.parse("2026-12-20T20:42:00Z"), requests = sent::add)
                }
            }
            if (name == "narrow") ui.onNodeWithText("Reading lamp · Globe · Loft").assertIsNotDisplayed()
            ui.onNodeWithText("Readings").performClick()
            ui.onNodeWithText("Breeze").assertDoesNotExist()
            ui.onNodeWithContentDescription("Room request").assertHeightIsAtLeast(TouchTarget).performClick()
            val input = ui.onNode(hasSetTextAction())
            fun shot(suffix: String) {
                val view = (input.fetchSemanticsNode().root as ViewRootForTest).view
                ui.runOnIdle { renderView("$name-$suffix", view, "hc34") }
            }
            shot("devices")
            ui.onNodeWithText("Breeze").performScrollTo().performClick()
            ui.onNodeWithText("On · 33%").assertExists()
            input.performTextReplacement("Turn off Reading lamp")
            input.performImeAction()
            assertTrue(sent.isEmpty())
            ui.onNodeWithText("Which device?").assertExists()
            shot("choice")
            input.performTextReplacement("Turn off all lights")
            ui.onNodeWithText("Turn off selected devices (2)").performScrollTo().assertHeightIsAtLeast(TouchTarget)
            shot("bulk")
            assertTrue(sent.isEmpty())
            ui.runOnIdle { state.value = display(room.copy(entities = rows.map { if (it == lamp) it.copy(updated = "v2") else it })) }
            ui.onNodeWithText("Turn off selected devices (2)").assertDoesNotExist()
            ui.onNodeWithText("Review again").performScrollTo().performClick()
            ui.onNodeWithText("Turn off selected devices (2)").performScrollTo().performClick()
            assertEquals(listOf("v2", "v1"), sent.single().map { it.expected_updated })
            ui.onNodeWithContentDescription("Room request").performClick()
            input.performTextReplacement("Set Breeze to 66%")
            ui.onNodeWithText("Set to 66% · Breeze").performScrollTo().assertIsDisplayed()
            shot("speed")
            ui.runOnIdle { state.value = display(room.copy(revision = 5)) }
            input.assertDoesNotExist()
            assertEquals(1, sent.size)
        }
    }

    @Test fun day() = panel("day")
    @Test @Config(qualifiers = "+night") fun night() = panel("night")
    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-port-night-mdpi") fun portrait() = panel("portrait")
    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-port-mdpi", fontScale = 1.5f)
    fun narrow() = panel("narrow", true)
}
