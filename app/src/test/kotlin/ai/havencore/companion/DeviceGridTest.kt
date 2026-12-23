package ai.havencore.companion

import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.kiosk.*
import ai.havencore.companion.ui.theme.HavenCoreTheme
import ai.havencore.companion.ui.theme.HavenTokens.Layout.TouchTarget
import android.Manifest
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

private const val updated = "2026-12-20T20:41:00Z"
private val rows = listOf(
    Reading("sensor.hall", "Hall Temperature", "71.8234", updated, unit = "°F", device_class = "temperature"),
    Reading("sensor.office", "Office Humidity", "45.7981", updated, unit = "%", device_class = "humidity"),
    Reading("sensor.load", "Power", "1.2567", updated, unit = "kW", device_class = "power"),
    Reading("binary_sensor.front", "Front Door", "off", updated, kind = "door", triggered = updated),
    Reading("light.living", "Channel 1", "on", updated, true, brightness = 68, device_name = "Living Room Light 1"),
    Reading("fan.bed", "Bedroom Fan", "on", updated),
    Reading("switch.porch", "Porch Switch", "off", updated),
    Reading("light.pendants", "Kitchen Pendants", "on", updated, true, brightness = 40),
    Reading("climate.hall", "Hall Heating", "heat", updated, true, "°C", 20.36, 21.5, 16.0, 23.0, .5),
    Reading("light.study", "Study Lamp", "off", updated),
    Reading("sensor.garden", "Garden", "9.675", updated, unit = "°C", device_class = "temperature"),
    Reading("sensor.energy", "Energy Today", "5.305", updated, unit = "kWh", device_class = "energy"),
)
private val layout = LayoutDocument(rows.mapIndexed { i, row ->
    val four = when (i) {
        in 0..3 -> Cell(i, 0, 1, 1)
        in 4..7 -> Cell(i % 2, if (i < 6) 1 else 3, 1, 2)
        8 -> Cell(2, 1, 2, 2)
        9 -> Cell(2, 3, 1, 2)
        else -> Cell(3, i - 7, 1, 1)
    }
    val three = when (i) {
        in 0..2 -> Cell(i, 0, 1, 1)
        3 -> Cell(2, 1, 1, 1)
        4 -> Cell(2, 2, 1, 2)
        in 5..7 -> Cell(i - 5, 4, 1, 2)
        8 -> Cell(0, 1, 2, 2)
        9 -> Cell(1, 6, 2, 1)
        10 -> Cell(0, 3, 1, 1)
        else -> Cell(1, 3, 1, 1)
    }
    Tile(row.entity_id, mapOf("4" to four, "3" to three),
        if (!row.controllable) emptyList() else listOf(if (i == 8) "target" else "power"),
        label = if (i == 2) "House Power" else null, precision = when (i) { 8 -> 0; 10 -> 1; else -> null })
})
private val board = Dashboard("tablet", "assignment", "office", "Office", rows, revision = 8, dashboard = layout)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w1120dp-h700dp-land-mdpi")
class DeviceGridTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    private lateinit var activity: ComponentActivity
    private val state = mutableStateOf(DisplayState(Connection.Online, board, rows.map { it.entity_id }))
    private val sent = mutableListOf<DisplayCommand>()
    private val preview = mutableStateOf(false)
    private val now = ZonedDateTime.parse("2026-12-20T20:42:00Z")
    private val portrait = mutableStateOf(false)

    private fun open(dynamic: Boolean = false, resize: Boolean = false, check: () -> Unit) {
        Robolectric.buildActivity(ComponentActivity::class.java).use { host ->
            activity = host.setup().get()
            shadowOf(activity.application).grantPermissions(Manifest.permission.RECORD_AUDIO)
            activity.setContent {
                HavenCoreTheme(dynamicColor = dynamic) {
                    val size = if (!resize) Modifier else if (portrait.value) Modifier.size(800.dp, 1024.dp)
                        else Modifier.size(1120.dp, 700.dp)
                    Box(size) {
                        val data = state.value
                        if (preview.value) DeviceDashboard(data.room!!.dashboard!!, data.room!!.entities,
                            data.preferences, now, { preview.value = false })
                        else RoomDashboard(data, {}, { preview.value = true }, sent::add, now, ask = {}, sleep = {})
                    }
                }
            }
            ui.waitForIdle()
            check()
        }
    }

    private fun shot(name: String) {
        ui.waitForIdle()
        ui.runOnIdle { renderScreen(name, activity, "hc30") }
    }

    private fun withControls() {
        val readings = rows.mapIndexed { i, row ->
            when (i) {
                4 -> row.copy(actions = listOf("power", "brightness"))
                5 -> row.copy(controllable = true, actions = listOf("power", "speed"), speed = 33, speed_count = 3)
                6 -> row.copy(controllable = true, actions = listOf("power"))
                7 -> row.copy(actions = listOf("brightness"))
                else -> row
            }
        }
        val doc = layout.copy(tiles = layout.tiles.mapIndexed { i, tile ->
            tile.copy(actions = readings[i].liveActions)
        })
        state.value = state.value.copy(room = board.copy(entities = readings, dashboard = doc))
    }

    private fun controlShot(name: String) {
        ui.waitForIdle()
        ui.runOnIdle { renderScreen(name, activity, "hc33") }
    }

    private fun dialogShot(name: String) {
        ui.waitForIdle()
        ui.runOnIdle { renderView(name, ShadowDialog.getLatestDialog().window!!.decorView, "hc33") }
    }

    @Test fun distinctPowerAndLevelTargetsAndInertPreview() {
        withControls()
        val room = state.value.room!!
        val fan = room.entities[5]
        open {
            controlShot("day")
            val speed = ui.onNodeWithContentDescription("Fan speed for Bedroom Fan")
            val brightness = ui.onNodeWithContentDescription("Brightness for Kitchen Pendants")
            val power = ui.onNodeWithContentDescription("Bedroom Fan")
            val porch = ui.onNodeWithText("Porch Switch")
            speed.assertHeightIsAtLeast(TouchTarget).assertWidthIsAtLeast(TouchTarget)
            power.assertHeightIsAtLeast(TouchTarget).assertWidthIsAtLeast(TouchTarget).assertIsOn()
            porch.assertIsOff()
            ui.onNodeWithText("Kitchen Pendants").assertHasNoClickAction()
            ui.onNodeWithContentDescription("Kitchen Pendants").assertDoesNotExist()
            ui.onNodeWithText("Study Lamp").assertHasNoClickAction()
            ui.onNodeWithContentDescription("Owner settings").performClick()
            speed.assertIsNotEnabled().performTouchInput { click() }
            porch.assertHasNoClickAction().performTouchInput { click() }
            ui.onNode(isDialog()).assertDoesNotExist()
            ui.onNodeWithText("Back to editor").performClick()
            speed.performTouchInput { click() }
            ui.onNodeWithText("Set to 33%").assertIsNotEnabled()
            ui.onNodeWithContentDescription("Increase Fan speed").performClick()
            dialogShot("speed")
            ui.onNodeWithText("Cancel").performClick()
            brightness.performClick()
            ui.onNodeWithContentDescription("Decrease Brightness").performClick()
            assertTrue(sent.isEmpty())
            ui.onNodeWithText("Set to 39%").performClick()
            speed.performClick()
            ui.onNodeWithContentDescription("Increase Fan speed").performClick()
            ui.onNodeWithText("Set to 66%").performClick()
            power.performClick()
            porch.performClick()
            assertEquals(listOf(room.entities[7].levelCommand(room, 39), fan.levelCommand(room, 66),
                fan.command(room), room.entities[6].command(room)), sent)
            speed.performClick()
            ui.runOnIdle {
                state.value = state.value.copy(room = room.copy(entities = room.entities.map {
                    if (it == fan) it.copy(state = "unavailable", controllable = false, actions = emptyList()) else it
                }))
            }
            ui.onNode(isDialog()).assertDoesNotExist()
            speed.assertDoesNotExist()
            ui.onNodeWithText("Unavailable").assertHasNoClickAction()
            controlShot("unavailable")
            assertEquals(4, sent.size)
        }
    }

    @Test @Config(qualifiers = "+night") fun pendingFanRetainsPowerAndDisablesNeighboringControls() {
        withControls()
        open {
            controlShot("night")
            ui.runOnIdle { state.value = state.value.copy(pending = "fan.bed") }
            ui.onNodeWithText("Checking device…").assertIsDisplayed()
            ui.onNodeWithContentDescription("Bedroom Fan").assertIsOn().assertIsNotEnabled()
            ui.onNodeWithContentDescription("Brightness for Living Room Light 1").assertIsNotEnabled()
            ui.onNodeWithText("Porch Switch").assertIsNotEnabled()
            controlShot("pending")
            assertTrue(sent.isEmpty())
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-port-mdpi", fontScale = 1.5f)
    fun narrowLevelsRemainReachable() {
        withControls()
        open(dynamic = true) {
            ui.onNodeWithText("Fans").performScrollTo().performClick()
            val speed = ui.onNodeWithContentDescription("Fan speed for Bedroom Fan")
            speed.performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(TouchTarget)
            controlShot("narrow")
            speed.performClick()
            ui.onNodeWithContentDescription("Increase Fan speed").performClick()
            dialogShot("narrow-speed")
            ui.onNodeWithText("Set to 66%").assertIsDisplayed().performClick()
            assertEquals(66, sent.single().speed)
        }
    }

    @Test @Config(qualifiers = "en-rUS-w360dp-h800dp-port-night-mdpi")
    fun twoColumnLevelButtonsKeepPowerSeparateAndSliderLocal() {
        withControls()
        open {
            ui.onNodeWithText("Lights").performScrollTo().performClick()
            val control = ui.onNodeWithContentDescription("Brightness for Living Room Light 1")
            control.assertHeightIsAtLeast(TouchTarget).assertIsDisplayed()
            controlShot("two-columns")
            control.performTouchInput { click() }
            ui.onNodeWithContentDescription("Brightness").performSemanticsAction(SemanticsActions.SetProgress) { it(84f) }
            dialogShot("brightness")
            assertTrue(sent.isEmpty())
            ui.onNodeWithText("Set to 84%").performClick()
            assertEquals(84, sent.single().brightness)
        }
    }

    private fun clock(expand: Boolean) = ui.onNode(SemanticsMatcher("Clock") {
        it.config.getOrElseNullable(SemanticsActions.OnClick) { null }?.label ==
            if (expand) "Expand clock" else "Collapse clock"
    })

    @Test fun landscapeFiltersClockAndReadOnlyPreview() = open {
        shot("day")
        for (text in listOf("72°F", "46%", "1.26 kW", "Closed", "9.7°C", "5.31 kWh", "Set to 21.5°C\nRoom 20°C")) {
            ui.onNodeWithText(text).assertIsDisplayed()
        }
        assertTrue(ui.onNodeWithText("Energy Today").getUnclippedBoundsInRoot().bottom <= 700.dp)
        ui.onNodeWithContentDescription("House Power, 1.26 kilowatts").assertIsDisplayed()
        ui.onNodeWithContentDescription("Office Humidity, 46 percent").assertIsDisplayed()
        val light = ui.onNodeWithText("Living Room Light 1")
        val bounds = light.getUnclippedBoundsInRoot()
        light.assertIsOn().assertHeightIsAtLeast(TouchTarget).assertWidthIsAtLeast(TouchTarget)
        for (title in listOf("Bedroom Fan", "Porch Switch", "Study Lamp")) {
            ui.onNodeWithText(title).assertHasNoClickAction()
        }
        ui.onNodeWithContentDescription("Owner settings").assertHeightIsAtLeast(TouchTarget)
        ui.onNodeWithText("Lights").assertWidthIsAtLeast(TouchTarget).assertHeightIsAtLeast(TouchTarget).performClick()
        ui.onNodeWithText("Bedroom Fan").assertDoesNotExist()
        shot("lights")
        ui.onNodeWithText("All").performClick()
        assertEquals(bounds, light.getUnclippedBoundsInRoot())
        clock(true).performClick()
        shot("expanded")
        clock(false).performClick()
        ui.waitForIdle()
        assertEquals(bounds, light.getUnclippedBoundsInRoot())
        ui.onNodeWithContentDescription("Owner settings").performClick()
        ui.onNodeWithText("Ask Selene").assertDoesNotExist()
        light.assertHasNoClickAction().performTouchInput { click() }
        ui.onNodeWithContentDescription("Raise Hall Heating by 0.5°C").assertIsNotEnabled().performTouchInput { click() }
        shot("preview")
        ui.onNodeWithText("Back to editor").performClick()
        assertTrue(sent.isEmpty())
        light.performClick()
        assertEquals(listOf(rows[4].command(board)), sent)
    }

    @Test fun channelFallbackAndVerySmallMeasurementsAreAccessible() {
        val channels = rows.take(2).map { it.copy(name = "Office", device_name = "Office") }
        val entities = channels + rows[2].copy(state = "0.0006")
        state.value = state.value.copy(room = board.copy(entities = entities, dashboard = layout.copy(tiles = layout.tiles.take(3))))
        open {
            ui.onNodeWithText("Office · Temperature").assertIsDisplayed()
            ui.onNodeWithText("Office · Humidity").assertIsDisplayed()
            ui.onNodeWithText("<0.01 kW").assertIsDisplayed()
            ui.onNodeWithContentDescription("House Power, less than 0.01 kilowatts").assertIsDisplayed()
        }
    }

    @Test @Config(qualifiers = "+night") fun nightThinAndScenicPreferences() = open {
        shot("night")
        val devices = ui.onNodeWithText("Devices")
        val compact = devices.getUnclippedBoundsInRoot().top
        fun header(mode: String) {
            ui.runOnIdle { state.value = state.value.copy(room = board.copy(dashboard = layout.copy(header = mode))) }
            shot(mode)
        }
        header("thin")
        val thin = devices.getUnclippedBoundsInRoot().top
        assertEquals(47.dp, compact - thin)
        clock(true).performClick()
        clock(false).performClick()
        ui.waitForIdle()
        assertEquals(thin, ui.onNodeWithText("Devices").getUnclippedBoundsInRoot().top)
        header("scenic")
        assertEquals(154.dp, devices.getUnclippedBoundsInRoot().top - compact)
        clock(false).performClick()
        ui.waitForIdle()
        assertTrue(ui.onNodeWithText("Devices").getUnclippedBoundsInRoot().top > thin)
        assertEquals("scenic", state.value.room!!.dashboard!!.header)
        assertTrue(sent.isEmpty())
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-port-night-mdpi")
    fun portrait() = open {
        shot("portrait")
        ui.onNodeWithText("Front Door").assertIsDisplayed()
        ui.onNodeWithContentDescription("Raise Hall Heating by 0.5°C").assertIsDisplayed().assertHeightIsAtLeast(TouchTarget)
        val pendant = ui.onNodeWithText("Kitchen Pendants").assertIsDisplayed()
        assertTrue(pendant.getUnclippedBoundsInRoot().bottom <= 1024.dp)
    }

    @Test @Config(qualifiers = "en-rUS-w1120dp-h700dp-land-night-mdpi", fontScale = 1.3f)
    fun plainAndIllustratedHeadersKeepClockAndActionsReachable() = open {
        val first = ui.onNodeWithText("Devices").getUnclippedBoundsInRoot().top
        for (hills in listOf(false, true)) {
            ui.runOnIdle {
                state.value = state.value.copy(preferences = DisplayPreferences(hills = hills, avatar = true))
            }
            shot(if (hills) "avatar" else "plain")
            for (action in listOf("Start screensaver", "Owner settings")) {
                ui.onNodeWithContentDescription(action).assertIsDisplayed()
                    .assertWidthIsAtLeast(TouchTarget).assertHeightIsAtLeast(TouchTarget)
            }
            clock(true).assertIsDisplayed().performClick()
            ui.waitForIdle()
            clock(false).assertIsDisplayed().performClick()
            ui.waitForIdle()
            assertEquals(first, ui.onNodeWithText("Devices").getUnclippedBoundsInRoot().top)
        }
        assertTrue(sent.isEmpty())
    }

    @Test @Config(qualifiers = "en-rUS-w1120dp-h1024dp-land-mdpi")
    fun rotationReflowsWithoutChangingDocumentOrSendingAnything() = open(resize = true) {
        val tile = ui.onNodeWithText("Front Door")
        val original = tile.getUnclippedBoundsInRoot()
        ui.runOnIdle { portrait.value = true }
        assertTrue(tile.getUnclippedBoundsInRoot().top > original.top)
        ui.runOnIdle { portrait.value = false }
        assertEquals(original, tile.getUnclippedBoundsInRoot())
        assertSame(layout, state.value.room!!.dashboard)
        assertTrue(sent.isEmpty())
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-port-night-mdpi", fontScale = 1.5f)
    fun largeTextAndLongLabel() {
        val name = "Reading light beside the tall bookshelf in the upstairs hallway"
        state.value = state.value.copy(room = board.copy(entities = rows.mapIndexed { i, row ->
            if (i == 4) row.copy(device_name = name) else row
        }), preferences = DisplayPreferences(avatar = true))
        open {
            shot("narrow")
            clock(true).performClick()
            shot("narrow-expanded")
            clock(false).performClick()
            ui.waitForIdle()
            ui.onNodeWithText(name).performScrollTo().assertIsDisplayed().assertIsOn()
            shot("long")
            ui.onNodeWithContentDescription("Raise Hall Heating by 0.5°C").performScrollTo()
                .assertIsDisplayed().assertHeightIsAtLeast(TouchTarget).performClick()
            shot("narrow-thermostat")
            assertEquals(listOf(rows[8].command(board, 1)), sent)
        }
    }

    @Test @Config(qualifiers = "en-rUS-w420dp-h880dp-port-mdpi")
    fun dynamicColorAndUnavailableControls() {
        state.value = state.value.copy(room = board.copy(entities = rows.mapIndexed { i, row ->
            when (i) {
                4 -> row.copy(state = "stale")
                8 -> row.copy(state = "unknown")
                7 -> row.copy(state = "unavailable")
                else -> row
            }
        }))
        open(dynamic = true) {
            shot("dynamic")
            ui.onNodeWithText("Out of date").assertHasNoClickAction()
            ui.onNodeWithText("Unavailable").assertHasNoClickAction()
            ui.onNodeWithText("Unknown").performScrollTo().assertHasNoClickAction()
            ui.onNodeWithContentDescription("Lower Hall Heating by 0.5°C").assertDoesNotExist()
            shot("unavailable")
            assertTrue(sent.isEmpty())
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w1120dp-h700dp-land-mdpi")
class GridEditorTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    private lateinit var activity: ComponentActivity
    private val portrait = mutableStateOf(false)
    private val display = DisplayState(Connection.Online, board, rows.map { it.entity_id })
    private val draft = OwnerDraft(display)
    private val lamp get() = ui.onNodeWithText("Living Room Light 1")
    private val fan get() = ui.onNodeWithText("Bedroom Fan")

    private fun open(resize: Boolean = false, dynamic: Boolean = false, check: () -> Unit) {
        Robolectric.buildActivity(ComponentActivity::class.java).use { host ->
            activity = host.setup().get()
            activity.setContent {
                HavenCoreTheme(dynamicColor = dynamic) {
                    val size = if (!resize) Modifier else if (portrait.value) Modifier.size(800.dp, 1024.dp)
                        else Modifier.size(1120.dp, 700.dp)
                    Box(size) {
                        EditSelection(display, draft, null, { error("Unexpected lock") },
                            { error("Unexpected catalog") }, { error("Unexpected save") })
                    }
                }
            }
            ui.waitForIdle()
            check()
            assertEquals(layout.access, draft.document.access)
            assertTrue(draft.document.validGrids())
        }
    }

    private fun shot(name: String) {
        ui.waitForIdle()
        ui.runOnIdle { renderScreen(name, activity, "hc32") }
    }

    private fun cell(index: Int, width: String = "4"): Cell = ui.runOnIdle {
        draft.document.tiles[index].grids.getValue(width)
    }

    private fun press(title: String) = ui.onNodeWithText(title).performClick()

    @Test fun swapsReversalCancellationAndOneUndoPerDrop() = open {
        shot("day")
        lamp.assertIsSelected().performTouchInput {
            down(center)
            moveBy(Offset(195f, 0f))
        }
        shot("drag")
        assertEquals(layout, draft.document)
        assertTrue(lamp.getUnclippedBoundsInRoot().left > fan.getUnclippedBoundsInRoot().left)
        ui.onNodeWithText("Save and lock").assertIsNotEnabled()
        ui.onRoot().performTouchInput { moveBy(Offset(-195f, 0f)); up() }
        ui.onNodeWithText("Undo").assertIsNotEnabled()
        assertEquals(layout, draft.document)
        lamp.performTouchInput { down(center); moveBy(Offset(260f, 0f)); cancel() }
        lamp.performTouchInput {
            down(0, center)
            moveBy(0, Offset(260f, 0f))
            down(1, topLeft)
            up(1)
            up(0)
        }
        ui.onNodeWithText("Undo").assertIsNotEnabled()
        assertEquals(layout, draft.document)
        lamp.performTouchInput { down(center); moveBy(Offset(260f, 0f)) }
        ui.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        ui.onRoot().performTouchInput { up() }
        assertEquals(layout, draft.document)
        lamp.performTouchInput { down(center); moveBy(Offset(520f, 0f)); moveBy(Offset(-260f, 0f)); up() }
        assertEquals(Cell(1, 1, 1, 2), cell(4))
        assertEquals(Cell(0, 1, 1, 2), cell(5))
        press("Preview")
        lamp.assertHasNoClickAction().performTouchInput { click() }
        ui.onNodeWithContentDescription("Raise Hall Heating by 0.5°C").assertIsNotEnabled()
        shot("preview")
        press("Back to editor")
        press("Undo")
        ui.onNodeWithText("Undo").assertIsNotEnabled()
        assertEquals(layout, draft.document)
    }

    @Test @Config(qualifiers = "+night") fun allFourCornersDisplaceAndUndo() = open {
        shot("night")
        fan.performClick()
        for (corner in Corner.entries) {
            fan.assertIsSelected().performTouchInput {
                down(Offset(if (corner.left) 5f else right - 5f, if (corner.top) 5f else bottom - 5f))
                moveBy(Offset(if (corner.left) -260f else 260f, if (corner.top) -100f else 100f))
                up()
            }
            assertEquals(Cell(if (corner.left) 0 else 1, if (corner.top) 0 else 1, 2, 3), cell(5))
            assertTrue(draft.document.validGrids())
            assertEquals(layout.tiles.map { it.grids["3"] }, draft.document.tiles.map { it.grids["3"] })
            if (corner == Corner.TopLeft) shot("resize")
            press("Undo")
            ui.waitForIdle()
            assertEquals(layout, draft.document)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun exactPlacementAndKeyboardPreserveNameOnUndo() = open {
        lamp.assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription,
            "Column 1, row 2, width 1, height 2"))
        press("Edit tile")
        ui.onNode(hasSetTextAction()).performTextReplacement("Lamp")
        for (label in listOf("Increase Column", "Increase Row", "Increase Width", "Decrease Height")) {
            ui.onNodeWithContentDescription(label).assertHeightIsAtLeast(TouchTarget)
                .assertWidthIsAtLeast(TouchTarget).performClick()
        }
        ui.onNodeWithContentDescription("Decrease Height").assertIsNotEnabled()
        shot("position")
        press("Apply")
        assertEquals(Cell(1, 2, 2, 1), cell(4))
        press("Undo")
        assertEquals(Cell(0, 1, 1, 2), cell(4))
        val renamed = ui.onNodeWithText("Lamp")
        renamed.performSemanticsAction(SemanticsActions.RequestFocus)
        renamed.performKeyInput { pressKey(Key.DirectionRight) }
        assertEquals(Cell(1, 1, 1, 2), cell(4))
        renamed.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.DirectionRight) } }
        assertEquals(Cell(1, 1, 2, 2), cell(4))
        renamed.performKeyInput { pressKey(Key.Enter) }
        ui.onNodeWithText("Width 2").assertIsDisplayed()
        ui.onNodeWithContentDescription("Increase Row").performClick()
        ui.onNodeWithContentDescription("Cancel").performClick()
        assertEquals(Cell(1, 1, 2, 2), cell(4))
    }

    @Test @Config(qualifiers = "en-rUS-w1120dp-h1024dp-land-mdpi")
    fun rotationCancelsGestureAndSeparatesChangesAndUndoByColumnCount() = open(resize = true) {
        lamp.performTouchInput { down(center); moveBy(Offset(260f, 0f)); up() }
        val wide = cell(4)
        assertEquals(Cell(1, 1, 1, 2), wide)
        lamp.performTouchInput { down(center); moveBy(Offset(260f, 0f)) }
        ui.runOnIdle { portrait.value = true }
        ui.onRoot().performTouchInput { up() }
        assertEquals(wide, cell(4))
        ui.onNodeWithText("Undo").assertIsNotEnabled()
        shot("portrait")
        lamp.performTouchInput { down(center); moveBy(Offset(-254f, 0f)); up() }
        assertEquals(Cell(1, 2, 1, 2), cell(4, "3"))
        ui.runOnIdle { portrait.value = false }
        press("Undo")
        assertEquals(layout.tiles[4].grids["4"], cell(4))
        assertEquals(Cell(1, 2, 1, 2), cell(4, "3"))
    }

    @Test fun edgeScrollingContinuesWithoutPointerMotion() {
        draft.document = layout.withGrid(4, layout.tiles.associate { tile ->
            tile.entity_id to if (tile.entity_id == "sensor.energy") Cell(3, 18, 1, 1) else tile.grids.getValue("4")
        })
        open {
            lamp.performTouchInput { down(center); moveBy(Offset(0f, 270f)) }
            ui.waitForIdle()
            ui.onRoot().performTouchInput { up() }
            assertTrue(cell(4).y >= 7)
            shot("scroll")
            lamp.performTouchInput { down(center); moveBy(Offset(0f, -300f)) }
            ui.waitForIdle()
            ui.onRoot().performTouchInput { up() }
            assertTrue(cell(4).y < 3)
            press("Undo")
            assertTrue(cell(4).y >= 7)
            press("Undo")
            lamp.assertIsDisplayed()
            assertEquals(Cell(0, 1, 1, 2), cell(4))
        }
    }

    @Test @Config(qualifiers = "en-rUS-w420dp-h880dp-port-mdpi")
    fun automaticWidthCanBeEditedAndUndone() = open(dynamic = true) {
        lamp.performScrollTo().assertIsDisplayed()
        shot("phone")
        press("Edit tile")
        ui.onNodeWithContentDescription("Increase Row").performScrollTo().performClick()
        press("Apply")
        ui.waitForIdle()
        assertTrue(draft.document.tiles.all { it.grids.keys == setOf("2", "3", "4") })
        ui.onNodeWithContentDescription("Undo").performClick()
        ui.waitForIdle()
        assertEquals(layout, draft.document)
    }
}
