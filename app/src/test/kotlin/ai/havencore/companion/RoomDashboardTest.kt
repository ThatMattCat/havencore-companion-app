package ai.havencore.companion

import ai.havencore.companion.pairing.*
import ai.havencore.companion.push.PushNotifier
import ai.havencore.companion.push.PushPayload
import ai.havencore.companion.ui.kiosk.*
import ai.havencore.companion.ui.share.ShareActivity
import ai.havencore.companion.ui.theme.HavenCoreTheme
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.wakeword.MicrophoneForegroundService
import android.content.Intent
import android.os.BatteryManager
import android.os.Looper
import org.robolectric.Shadows.shadowOf
import android.view.WindowManager
import android.view.ViewGroup
import android.webkit.WebView
import androidx.core.view.descendants
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import java.time.ZonedDateTime
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

private const val PIN = "017391"
private const val ID = "d8b58247-f72b-4869-b3b9-503b75cce0cc"
private const val ASSIGNMENT = "ee4d045a-5afe-4cfc-984f-cceabcfa8431"
private const val OLD = "2026-12-20T08:34:00Z"
private const val NEW = "2026-12-20T08:35:00Z"
private val light = Reading("light.counter", "Counter lights", "on", OLD, true, brightness = 65)
private val heat = Reading("climate.floor", "Underfloor heating", "heat", OLD, true, "°C", 20.0, 21.0, 16.0, 25.0, .5)
private val weather = Reading("weather.local", "Forecast", "sunny", OLD, unit = "°C", current = 12.0)
private val kitchen = Dashboard(ID, ASSIGNMENT, "kitchen", "Kitchen", listOf(weather, light,
    Reading("light.table", "Dining table", "off", OLD, true), heat,
    Reading("sensor.humidity", "Humidity", "44", OLD, unit = "%"),
    Reading("media_player.kitchen", "Kitchen speaker", "playing", OLD, title = "Sunday morning"),
    Reading("automation.porch", "Porch lights", "on", OLD, triggered = OLD)))
private val bedroom = Dashboard(ID, "e817bc79-a03c-4819-8c2a-4e4d632b835a", "bedroom", "Bedroom", listOf(
    Reading("sensor.bedroom", "Temperature", "19", OLD, unit = "°C"),
    Reading("light.bed", "Reading lamp", "off", OLD, true),
    Reading("binary_sensor.window", "Bedroom window", "off", OLD, triggered = OLD, kind = "window"),
    Reading("sensor.humidity", "Humidity", "stale"),
    Reading("light.cove", "Cove lights", "unavailable"),
    weather.copy(state = "clear-night", current = 7.0)))

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w1120dp-h700dp-land-mdpi")
class RoomDashboardTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val key = KeyGenerator.getInstance("AES").generateKey()
    private val server = MockWebServer()
    private val path = "/api/companion/pairing/display"
    private val origin get() = server.url("/").toString().trimEnd('/')
    private lateinit var api: PairingApi
    private lateinit var store: DisplayStore
    private lateinit var display: DisplayController
    private lateinit var activity: ComponentActivity
    private val gate = CountDownLatch(1)

    private fun tap(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()
    private fun icon(description: String) = ui.onNodeWithContentDescription(description).performClick()
    private fun render(name: String) {
        ui.waitForIdle()
        ui.runOnIdle { renderScreen(name, activity, "hc19") }
    }

    private fun setup(paired: Boolean = true) {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val host = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        server.useHttps(host.sslSocketFactory(), false)
        server.dispatcher = object : QueueDispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.method == "DELETE" && request.path == "$path/editor") MockResponse().setResponseCode(204)
                else super.dispatch(request)
        }
        server.start()
        api = PairingApi(OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager))
        store = DisplayStore(folder.root, { key })
        store.create(PIN)
        if (paired) store.replace(null, Pairing(origin, ID, "Tablet", "synthetic"))
        display = DisplayController(store, api)
    }

    @After fun close() {
        gate.countDown()
        server.shutdown()
    }

    private fun reply(room: Dashboard = kitchen) = MockResponse().setBody(Json.encodeToString(room))

    private fun open(walk: () -> Unit) {
        Robolectric.buildActivity(ComponentActivity::class.java).use { window ->
            activity = window.setup().get()
            activity.setContent { HavenCoreTheme { KioskScreen(display, app.container.settings, activity.window) } }
            walk()
        }
    }

    private fun preview(room: Dashboard, name: String, dynamic: Boolean = false) {
        val state = mutableStateOf(DisplayState(Connection.Online, room, room.entities.map { it.entity_id }))
        Robolectric.buildActivity(ComponentActivity::class.java).use { window ->
            activity = window.setup().get()
            activity.setContent {
                HavenCoreTheme(dynamicColor = dynamic) {
                    RoomDashboard(state.value, {}, {}, {},
                        ZonedDateTime.parse(if (room == bedroom) "2026-12-20T22:15:00Z" else "2026-12-20T08:42:00Z")) {}
                }
            }
            render(name)
            val target = HavenTokens.Layout.TouchTarget
            for (id in listOf("Start screensaver", "Refresh room", "Owner settings")) {
                ui.onNodeWithContentDescription(id).assertHeightIsAtLeast(target).assertWidthIsAtLeast(target)
            }
            if (room == bedroom) {
                ui.onNodeWithText("Closed", substring = true).assertExists()
                ui.onNodeWithText("Out of date").assertExists()
                ui.onNodeWithText("Cove lights").assertHasNoClickAction()
            } else {
                ui.onNodeWithText("Counter lights").assertHeightIsAtLeast(target).assertWidthIsAtLeast(target)
                for (id in listOf("Raise", "Lower")) {
                    ui.onNodeWithContentDescription("$id Underfloor heating by 0.5°C")
                        .assertHeightIsAtLeast(target).assertWidthIsAtLeast(target)
                }
                ui.onNodeWithText("Porch lights").performScrollTo()
                if (name == "narrow") {
                    ui.onNodeWithText("Reading lamp beside the dining room window").performScrollTo()
                        .assertIsDisplayed().assertHasNoClickAction()
                }
                render("$name-end")
            }
            if (name == "day") {
                ui.runOnIdle { state.value = state.value.copy(room = kitchen.copy(entities = emptyList()), order = emptyList()) }
                render("empty")
                for (status in listOf(Connection.Waiting, Connection.Offline, Connection.Revoked, Connection.Locked)) {
                    ui.runOnIdle { state.value = DisplayState(status, pairingId = ID.takeIf { status != Connection.Revoked }) }
                    render(status.name)
                    ui.onNodeWithText("Kitchen").assertDoesNotExist()
                }
            }
        }
    }

    private fun awaitDisplay(condition: (DisplayState) -> Boolean) {
        ui.waitUntil(10_000) {
            shadowOf(Looper.getMainLooper()).idle()
            condition(display.state)
        }
        ui.waitForIdle()
    }

    private fun editorReplies(token: String = "editor") {
        server.enqueue(MockResponse().setBody("""{"editor":"$token","expires_at":"2099-01-01T00:00:00Z"}"""))
        server.enqueue(MockResponse().setBody("""{"areas":{"a":"Area"},"entities":[
            {"entity_id":"sensor.indoor","name":"Probe","area_id":null,"available":true,"actions":[]}
        ]}"""))
    }

    private val desk = CatalogEntry("light.counter", "Main light", true, listOf("power"), device_id = "one",
        device_name = "Desk Lamp", area_id = "study", area_name = "Study")
    private val air = CatalogEntry("sensor.air", "Air temperature", true, emptyList(),
        device_class = "temperature", unit = "°C")
    private val inventory = Catalog(mapOf("kitchen" to "Kitchen", "study" to "Study"),
        listOf(air, desk, desk.copy(entity_id = "light.offline", name = "Bulb", device_name = "Entry Lamp", device_id = "two",
            available = false), CatalogEntry("fan.bed", "Bedroom Fan", true, emptyList()),
            CatalogEntry("sensor.hall", "Hall Humidity", true, emptyList(), unit = "%", device_class = "humidity")))

    private fun editorShot(name: String) {
        ui.waitForIdle()
        ui.runOnIdle { renderScreen(name, activity, "hc31") }
    }

    private fun press(text: String) = ui.onNodeWithText(text).performClick()

    private fun openList(list: Catalog = inventory, retry: Boolean = false) {
        server.enqueue(MockResponse().setBody("""{"editor":"browse","expires_at":"2099-01-01T00:00:00Z"}"""))
        server.enqueue(MockResponse().setBody(Json.encodeToString(list)))
        if (retry) tap("Retry")
        ui.onNodeWithText("Setup code").assertDoesNotExist()
        ui.awaitContent("All rooms")
    }

    private fun publishedFeed(document: LayoutDocument, revision: Long = 1): Dashboard {
        val feed = document.tiles.map { tile ->
            if (tile.entity_id == desk.entity_id) light.copy(controllable = tile.actions.isNotEmpty(),
                device_name = "Desk Lamp", area_name = "Study", area_id = "study")
            else Reading(tile.entity_id, air.name, "20.876", OLD, unit = air.unit, device_class = air.device_class)
        }
        return kitchen.copy(entities = feed, dashboard = document, revision = revision)
    }

    @Test fun editorGestureOnlyPublishesTheLayoutThenReopensFromTheVerifiedFeed() {
        setup()
        val initial = LayoutDocument(emptyList()).select(listOf(desk, air), true).let { layout ->
            layout.copy(tiles = listOf(layout.tiles.first().copy(actions = listOf("power")), layout.tiles.last()))
        }
        val room = publishedFeed(initial, 7)
        val expected = initial.withGrid(4, mapOf(desk.entity_id to Cell(2, 1, 2, 2), air.entity_id to Cell(1, 0, 1, 1)))
        val published = publishedFeed(expected, 8)
        server.enqueue(reply(room))
        open {
            ui.awaitContent("Desk Lamp")
            icon("Owner settings")
            pin()
            ui.awaitContent("Edit dashboard")
            tap("Edit dashboard")
            val lamp = ui.onNodeWithText("Desk Lamp")
            lamp.performTouchInput { down(center); moveBy(Offset(520f, 100f)); up() }
            lamp.performTouchInput { down(Offset(right - 4, bottom - 4)); moveBy(Offset(260f, 0f)); up() }
            ui.waitForIdle()
            assertEquals(expected, display.draft!!.document)
            press("Preview")
            val preview = lamp.assertHasNoClickAction().getUnclippedBoundsInRoot()
            lamp.performTouchInput { click() }
            press("Back to editor")
            assertEquals(1, server.requestCount)
            server.enqueue(MockResponse().setBody(Json.encodeToString(Published(ID, ASSIGNMENT, 8, expected))))
            server.enqueue(reply(published))
            press("Save and lock")
            awaitDisplay { display.draft == null && it.room == published }
            assertEquals(preview, lamp.assertIsOn().getUnclippedBoundsInRoot())
            assertEquals(3, server.requestCount)
            assertEquals("GET", server.takeRequest().method)
            val write = server.takeRequest()
            assertEquals("$path/dashboard", write.path)
            assertNull(write.getHeader("X-Display-Editor"))
            assertEquals(Publication(ASSIGNMENT, "kitchen", 7, expected),
                Json.decodeFromString<Publication>(write.body.readUtf8()))
            assertEquals("GET", server.takeRequest().method)
        }
        store = DisplayStore(folder.root, { key })
        display = DisplayController(store, api)
        server.enqueue(reply(published))
        open {
            ui.awaitContent("Desk Lamp")
            icon("Owner settings")
            pin()
            ui.awaitContent("Edit dashboard")
            tap("Edit dashboard")
            ui.onNodeWithText("Desk Lamp").assert(SemanticsMatcher.expectValue(
                androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Column 3, row 2, width 2, height 2"))
            ui.onNodeWithText("Undo").assertIsNotEnabled()
            ui.onNodeWithText("Desk Lamp").performTouchInput { down(center); moveBy(Offset(-260f, 0f)); up() }
            press("Cancel")
            awaitDisplay { display.draft == null }
            assertEquals(published, display.state.room)
            assertEquals(4, server.requestCount)
        }
    }

    @Test fun editorFirstSetupSelectsAcrossRoomsReviewsAndPersistsAfterRestart() {
        lateinit var published: Dashboard
        setup()
        server.enqueue(MockResponse().setResponseCode(403))
        open {
            ui.awaitContent("Waiting for a room")
            icon("Owner settings")
            pin()
            ui.awaitContent("Choose devices")
            editorShot("setup")
            tap("Choose devices")
            ui.awaitContent(app.getString(R.string.editor_loading))
            editorShot("loading")
            openList()
            val original = display.draft!!
            editorShot("picker-day")
            press("Choose a room")
            press("Kitchen")
            press("All types")
            press("Lights")
            ui.onNodeWithText("Entry Lamp").assertIsNotEnabled()
            press("Select all matches")
            assertEquals(mapOf(desk.entity_id to emptyList<String>()), original.document.access)
            press("Clear matches")
            assertTrue(original.document.tiles.isEmpty())
            press("Select all matches")
            press("Lights")
            press("All types")
            press("All rooms")
            press("Unassigned")
            ui.onNodeWithText("Desk Lamp").assertDoesNotExist()
            ui.onNode(hasSetTextAction()).performTextReplacement("AIR")
            press(air.name)
            press("Review tiles")
            editorShot("tiles-day")
            press("Thin")
            press("Desk Lamp")
            editorShot("control")
            tap("Allow control · On and off")
            press("Apply")
            press(air.name)
            press("Edit tile")
            ui.onNode(hasSetTextAction()).performTextReplacement("Indoors")
            press("1")
            ui.onNodeWithText("Example · 21.5°C").assertExists()
            editorShot("precision")
            press("Apply")
            ui.onNodeWithText("2 tiles · 1 controllable").assertExists()
            ui.onNodeWithText("1 new control").assertExists()
            press("Preview")
            editorShot("preview")
            ui.onNodeWithText("Desk Lamp").assertHasNoClickAction().performTouchInput { click() }
            ui.onAllNodesWithText("After save").assertCountEquals(2)
            press("Back to editor")
            assertEquals(3, server.requestCount)
            val doc = original.document
            assertEquals("thin", doc.header)
            assertEquals("Indoors", doc.tiles.last().label)
            assertEquals(1, doc.tiles.last().precision)
            assertEquals(listOf("power"), doc.access[desk.entity_id])
            published = publishedFeed(doc)
            server.enqueue(MockResponse().setBody(Json.encodeToString(Published(ID, ASSIGNMENT, 1, doc))))
            server.enqueue(reply(published))
            press("Save and lock")
            ui.awaitContent("20.9°C")
            ui.onNodeWithText("Arrange tiles").assertDoesNotExist()
            assertNull(original.catalog)
            assertNull(display.draft)
            editorShot("saved")
            repeat(3) { server.takeRequest() }
            val write = server.takeRequest()
            assertEquals("$path/dashboard", write.path)
            assertEquals("browse", write.getHeader("X-Display-Editor"))
            assertEquals(Publication(null, "kitchen", 0, doc), Json.decodeFromString<Publication>(write.body.readUtf8()))
            assertEquals("GET", server.takeRequest().method)
        }
        store = DisplayStore(folder.root, { key })
        display = DisplayController(store, api)
        server.enqueue(reply(published))
        open {
            ui.awaitContent("20.9°C")
            ui.onNodeWithText("Desk Lamp").assertIsOn()
            ui.onNodeWithText("Indoors").assertIsDisplayed()
            assertEquals(published, display.state.room)
            assertNull(display.draft)
        }
    }

    @Test @Config(qualifiers = "+night") fun editorVisualSaveRetriesOnlyReadAndNeedsNoCatalog() {
        setup()
        val initial = LayoutDocument(emptyList()).select(listOf(air, desk), true)
        val room = publishedFeed(initial, 3)
        server.enqueue(reply(room))
        open {
            ui.awaitContent("Desk Lamp")
            icon("Owner settings")
            pin()
            ui.awaitContent("Edit dashboard")
            editorShot("owner-night")
            tap("Edit dashboard")
            editorShot("tiles-night")
            press("Scenic")
            press(air.name)
            press("Edit tile")
            press("2")
            ui.onNodeWithText("20.88°C").assertExists()
            editorShot("visual-night")
            press("Apply")
            val changed = display.draft!!.document
            assertEquals(initial.access, changed.access)
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(reply(publishedFeed(changed, 4)))
            press("Save and lock")
            ui.awaitContent("Retry")
            editorShot("lost")
            press("Retry")
            ui.awaitContent("20.88°C")
            assertNull(display.draft)
            val requests = List(4) { server.takeRequest() }
            assertEquals(listOf("GET", "POST", "GET", "GET"), requests.map { it.method })
            assertEquals("$path/dashboard", requests[1].path)
            assertNull(requests[1].getHeader("X-Display-Editor"))
            assertEquals(Publication(ASSIGNMENT, "kitchen", 3, changed),
                Json.decodeFromString<Publication>(requests[1].body.readUtf8()))
        }
    }

    @Test @Config(qualifiers = "+night") fun editorMigrationKeepsDraftOnRejectionReloadsConflictAndClearsOnCancel() {
        setup()
        val legacy = kitchen.copy(entities = listOf(light.copy(controllable = false)))
        server.enqueue(reply(legacy))
        open {
            ui.awaitContent(light.name)
            icon("Owner settings")
            pin()
            ui.awaitContent("Choose devices")
            tap("Choose devices")
            server.enqueue(MockResponse().setResponseCode(403))
            ui.awaitContent(app.getString(R.string.editor_denied))
            editorShot("denied")
            openList(retry = true)
            val old = display.draft!!
            ui.onNodeWithText("Desk Lamp").assertIsOn()
            editorShot("picker-night")
            press(air.name)
            press("Review tiles")
            press("Thin")
            val attempted = old.document
            assertTrue(attempted.tiles.all { it.actions.isEmpty() })
            server.enqueue(MockResponse().setResponseCode(422))
            server.enqueue(reply(legacy))
            press("Save and lock")
            ui.awaitContent(app.getString(R.string.editor_rejected))
            editorShot("rejected")
            assertNull(old.catalog)
            assertEquals(attempted, display.draft!!.document)
            assertNull(display.state.room!!.dashboard)
            ui.onNodeWithText("Save and lock").assertIsNotEnabled()
            press("Choose devices")
            openList()
            press("Review tiles")
            val newer = publishedFeed(LayoutDocument(emptyList()), 1)
            server.enqueue(MockResponse().setResponseCode(409))
            server.enqueue(reply(newer))
            press("Save and lock")
            ui.awaitContent(app.getString(R.string.editor_conflict))
            editorShot("conflict")
            assertEquals(newer.dashboard, display.draft!!.document)
            assertNull(display.draft!!.catalog)
            press("Choose devices")
            openList()
            val current = display.draft!!
            press("Select all matches")
            assertTrue(current.document.tiles.isNotEmpty())
            press("Cancel")
            ui.awaitContent("No tiles selected")
            assertNull(current.catalog)
            assertNull(display.draft)
            assertEquals(2, List(server.requestCount) { server.takeRequest() }.count { it.path == "$path/dashboard" })
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-port-night-mdpi", fontScale = 1.5f)
    fun editorLargeTypeReviewAndRemovalStayReachable() {
        setup()
        val name = "Outdoor temperature beside the greenhouse entrance"
        val initial = LayoutDocument(emptyList()).select(listOf(air), true)
        val room = publishedFeed(initial.copy(tiles = listOf(initial.tiles.single().copy(label = name))))
        server.enqueue(reply(room))
        open {
            ui.awaitContent(name)
            icon("Owner settings")
            pin()
            ui.awaitContent("Edit dashboard")
            tap("Edit dashboard")
            editorShot("narrow-review")
            press("Choose devices")
            openList()
            editorShot("narrow-list")
            press("Review tiles")
            ui.onNodeWithText(name).performScrollTo().performClick()
            editorShot("narrow-details")
            ui.onNodeWithText("Apply").assertIsDisplayed()
            ui.onNodeWithText("Remove tile").assertIsDisplayed().performClick()
            for (button in listOf("Save", "Save and lock", "Preview")) {
                ui.onNodeWithText(button).assertIsEnabled().assertIsDisplayed()
                    .assertHeightIsAtLeast(HavenTokens.Layout.TouchTarget)
            }
            editorShot("narrow-empty")
            press("Preview")
            ui.awaitContent("No tiles selected")
            icon("Back to editor")
            press("Cancel")
            ui.awaitContent(name)
            ui.waitUntil(3000) { server.requestCount == 4 }
        }
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-port-mdpi")
    fun editorLaterAddsExplicitControlAndBackgroundRelocks() {
        setup()
        val initial = LayoutDocument(emptyList()).select(listOf(desk), true)
        val room = publishedFeed(initial)
        server.enqueue(reply(room))
        Robolectric.buildActivity(ComponentActivity::class.java).use { window ->
            activity = window.setup().get()
            activity.setContent {
                HavenCoreTheme(dynamicColor = true) { KioskScreen(display, app.container.settings, activity.window) }
            }
            ui.awaitContent("Desk Lamp")
            icon("Owner settings")
            pin()
            ui.awaitContent("Edit dashboard")
            tap("Edit dashboard")
            press("Desk Lamp")
            ui.onNodeWithText("Allow control", substring = true).assertDoesNotExist()
            ui.onNodeWithText("Remove tile").assertDoesNotExist()
            icon("Cancel")
            press("Choose devices")
            openList()
            editorShot("portrait-picker")
            val draft = display.draft!!
            press("Review tiles")
            press("Desk Lamp")
            ui.onNodeWithText("Allow control · On and off").assertIsOff()
                .assertHeightIsAtLeast(HavenTokens.Layout.TouchTarget).performClick()
            press("Apply")
            assertEquals(listOf("power"), draft.document.access[desk.entity_id])
            editorShot("portrait-control")
            press("Preview")
            ui.onNodeWithText("Desk Lamp").assertHasNoClickAction().performTouchInput { click() }
            server.enqueue(reply(room))
            window.pause().resume()
            ui.awaitContent("Desk Lamp")
            ui.onNodeWithText("Back to editor").assertDoesNotExist()
            assertNull(draft.catalog)
            assertNull(display.draft)
            assertEquals(initial, display.state.room?.dashboard)
            ui.waitUntil(3000) { server.requestCount == 5 }
        }
    }

    @Test fun editorMigrationKeepsVisibleOrderAndLocalOptionsAndChecksThermostatGrant() {
        setup()
        val preferences = DisplayPreferences(dayLevel = 65, idleMinutes = 15)
        val saved = store.pairing()!!
        val legacy = kitchen.copy(entities = listOf(light.copy(controllable = false), heat.copy(controllable = false), weather))
        store.layout(saved, legacy)
        store.layout(saved, legacy, listOf(heat.entity_id, light.entity_id, weather.entity_id), preferences)
        server.enqueue(reply(legacy))
        open {
            ui.awaitContent(light.name)
            icon("Owner settings")
            pin()
            ui.awaitContent("Choose devices")
            ui.onNodeWithContentDescription("Remove Forecast from favorites").performScrollTo().performClick()
            tap("Save")
            ui.awaitContent(app.getString(R.string.display_saved))
            assertEquals(listOf(heat.entity_id, light.entity_id), display.state.order)
            tap("Choose devices")
            openList(inventory.copy(entities = inventory.entities +
                CatalogEntry(heat.entity_id, heat.name, true, listOf("target"))))
            press("Review tiles")
            press(heat.name)
            tap("Allow control · Set temperature")
            press("0")
            press("Apply")
            val document = display.draft!!.document
            assertEquals(listOf(heat.entity_id, light.entity_id), document.tiles.map { it.entity_id })
            assertEquals(listOf("target"), document.tiles.first().actions)
            assertTrue(document.tiles.last().actions.isEmpty())
            press("Preview")
            ui.onNodeWithContentDescription("Raise Underfloor heating by 0.5°C").assertIsNotEnabled()
                .performTouchInput { click() }
            press("Back to editor")
            assertEquals(3, server.requestCount)
            val published = legacy.copy(entities = listOf(heat, legacy.entities.first()), revision = 1, dashboard = document)
            server.enqueue(MockResponse().setBody(Json.encodeToString(Published(ID, ASSIGNMENT, 1, document))))
            server.enqueue(reply(published))
            press("Save and lock")
            ui.awaitContent(heat.name)
            awaitDisplay { display.draft == null }
            assertEquals(preferences, store.snapshot()!!.preferences)
            assertEquals(published, display.state.room)
            ui.waitUntil(3000) { server.requestCount == 6 }
        }
    }

    @Test fun editorOutageClearsAuthorityAndKeepsSelectionsOnlyForTheSameBase() {
        setup()
        val room = publishedFeed(LayoutDocument(emptyList()))
        server.enqueue(reply(room))
        open {
            ui.awaitContent("No tiles selected")
            icon("Owner settings")
            pin()
            ui.awaitContent("Edit dashboard")
            tap("Edit dashboard")
            press("Choose devices")
            openList()
            press(air.name)
            val draft = display.draft!!
            server.enqueue(MockResponse().setResponseCode(503))
            ui.runOnIdle { display.refresh() }
            ui.awaitContent("Retry")
            assertNull(draft.catalog)
            server.enqueue(reply(room))
            press("Retry")
            ui.awaitContent(app.getString(R.string.editor_needed))
            assertEquals(draft.document, display.draft!!.document)
            ui.onNodeWithText("Save and lock").assertIsNotEnabled()
            server.enqueue(reply(room.copy(revision = 2)))
            ui.runOnIdle { display.refresh() }
            ui.awaitContent(app.getString(R.string.editor_conflict))
            assertTrue(display.draft!!.document.tiles.isEmpty())
            ui.waitUntil(3000) { server.requestCount == 7 }
        }
    }

    @Test fun legacyOrderAndWakeDependenciesStayPrivate() {
        setup()
        val saved = store.pairing()!!
        val choices = DisplayPreferences(doorbell = "automation.porch", wakeWord = true, dayLevel = 35)
        val order = listOf(heat.entity_id, light.entity_id, weather.entity_id)
        store.layout(saved, kitchen)
        store.layout(saved, kitchen, order, choices)
        val legacy = kitchen.copy(entities = kitchen.entities.filter { it != light })
        server.enqueue(reply(legacy))
        val room = api.dashboard(saved)
        val state = DisplayState(Connection.Online, room, store.layout(saved, room),
            pairingId = ID, origin = origin, preferences = choices)
        val draft = OwnerDraft(state)
        assertEquals(listOf(heat.entity_id, weather.entity_id), draft.document.tiles.map { it.entity_id })
        assertEquals(listOf("target"), draft.document.tiles.first().actions)
        assertTrue(draft.document.tiles.last().actions.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { draft.publication(state) }
        assertTrue(OwnerDraft(state.copy(order = emptyList())).document.tiles.isEmpty())
        store.layout(saved, kitchen, emptyList())
        val published = kitchen.copy(revision = 1, dashboard = draft.document, entities = listOf(heat, weather))
        server.enqueue(reply(published))
        assertEquals(listOf(heat.entity_id, weather.entity_id), store.layout(saved, api.dashboard(saved)))
        assertEquals(1L, heat.command(published, 1)!!.revision)
        val restored = DisplayStore(folder.root, { key })
        assertEquals(choices, restored.snapshot()!!.preferences)
        assertThrows(IllegalStateException::class.java) { restored.layout(saved, kitchen) }
        assertTrue(restored.layout(saved, bedroom).isNotEmpty())
        assertEquals(DisplayPreferences(), restored.snapshot()!!.preferences)
    }

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-port-mdpi")
    fun editorRetryStaysUnlockedUntilThePairingIsRevoked() {
        setup()
        server.enqueue(reply())
        server.enqueue(MockResponse().setResponseCode(503))
        open {
            ui.awaitContent("Kitchen")
            icon("Owner settings")
            pin()
            ui.awaitContent("Choose devices")
            tap("Choose devices")
            ui.awaitContent(app.getString(R.string.editor_offline))
            ui.onNodeWithText("Retry").assertHeightIsAtLeast(HavenTokens.Layout.TouchTarget)
            editorShot("offline-phone")
            openList(retry = true)
            editorShot("picker-phone")
            val draft = display.draft!!
            server.enqueue(MockResponse().setResponseCode(401))
            ui.runOnIdle { display.refresh() }
            ui.awaitContent("Display access ended")
            assertNull(display.draft)
            assertNull(draft.catalog)
            assertNull(store.pairing())
            icon("Owner settings")
            ui.onNodeWithText("Unlock settings").assertIsDisplayed()
            ui.onNodeWithText("Pair this display").assertDoesNotExist()
        }
    }

    @Test fun editorTimeoutLocksAndReleasesAnOpenList() {
        setup()
        server.enqueue(reply())
        open {
            ui.awaitContent("Kitchen")
            icon("Owner settings")
            pin("999999")
            ui.awaitContent("Incorrect PIN. Try again.")
            assertNull(display.draft)
            assertEquals(1, server.requestCount)
            pin()
            ui.awaitContent("Choose devices")
            tap("Choose devices")
            openList()
            val draft = display.draft!!
            ui.mainClock.advanceTimeBy(301_000)
            ui.awaitContent("Touch to return")
            press("Touch to return")
            ui.awaitContent("Microphone and room audio off")
            assertNull(display.draft)
            assertNull(draft.catalog)
            assertTrue(runBlocking { runCatching { display.loadCatalog(draft) }.isFailure })
            icon("Owner settings")
            ui.onNodeWithText("Unlock settings").assertIsDisplayed()
            val requests = List(4) { server.takeRequest(3, TimeUnit.SECONDS)!! }
            assertEquals(listOf("GET", "POST", "POST", "DELETE"), requests.map { it.method })
            assertEquals("browse", requests.last().getHeader("X-Display-Editor"))
            assertTrue(requests.all { request ->
                request.getHeader("X-Setup-Code") == null && PIN !in request.path.orEmpty() &&
                    PIN !in request.body.clone().readUtf8() && request.headers.none { PIN in it.second }
            })
        }
    }

    @Test fun cancelDuringEditorExchangeReleasesLateSessionWithoutReadingCatalog() {
        setup()
        server.enqueue(reply())
        open {
            ui.awaitContent("Kitchen")
            icon("Owner settings")
            pin()
            ui.awaitContent("Choose devices")
            tap("Choose devices")
            ui.awaitContent(app.getString(R.string.editor_loading))
            ui.waitUntil(3000) { server.requestCount == 2 }
            val draft = display.draft!!
            press("Cancel")
            ui.awaitContent("Kitchen")
            assertNull(display.draft)
            server.enqueue(MockResponse().setBody("""{"editor":"late","expires_at":"2099-01-01T00:00:00Z"}"""))
            awaitDisplay { server.requestCount == 3 }
            val requests = List(3) { server.takeRequest(3, TimeUnit.SECONDS)!! }
            assertEquals(listOf(path, "$path/editor", "$path/editor"), requests.map { it.path })
            assertEquals("DELETE", requests.last().method)
            assertEquals("late", requests.last().getHeader("X-Display-Editor"))
            assertNull(draft.catalog)
        }
    }

    @Test fun editorRotationAndRelockDiscardAccess() {
        setup()
        server.enqueue(reply())
        editorReplies("first")
        server.enqueue(reply())
        Robolectric.buildActivity(ComponentActivity::class.java).use { window ->
            activity = window.setup().get()
            activity.setContent { HavenCoreTheme { KioskScreen(display, app.container.settings, activity.window) } }
            ui.awaitContent("Kitchen")
            icon("Owner settings")
            pin()
            ui.awaitContent("Arrange favorites")
            server.takeRequest()
            val draft = display.draft!!
            runBlocking { display.loadCatalog(draft) }
            val exchange = server.takeRequest()
            assertEquals("$path/editor", exchange.path)
            assertNull(exchange.getHeader("X-Setup-Code"))
            assertEquals("Bearer synthetic", exchange.getHeader("Authorization"))
            assertEquals(0L, exchange.bodySize)
            val catalog = server.takeRequest()
            assertEquals("$path/catalog", catalog.path)
            assertNull(catalog.getHeader("X-Setup-Code"))
            assertEquals("first", catalog.getHeader("X-Display-Editor"))
            assertEquals("Area", draft.catalog!!.areas["a"])
            assertNull(draft.catalog!!.entities.single().area_id)
            window.recreate()
            activity = window.get()
            activity.setContent { HavenCoreTheme { KioskScreen(display, app.container.settings, activity.window) } }
            ui.awaitContent("Kitchen")
            assertNull(draft.catalog)
            assertNull(display.draft)
            assertThrows(IllegalStateException::class.java) { display.publish(draft) }
            ui.onNodeWithText("Arrange favorites").assertDoesNotExist()
            val release = List(2) { server.takeRequest(3, TimeUnit.SECONDS)!! }.single { it.method == "DELETE" }
            assertEquals("$path/editor", release.path)
            assertEquals("first", release.getHeader("X-Display-Editor"))
            assertEquals("Bearer synthetic", release.getHeader("Authorization"))
        }
    }

    @Test fun lostPublicationReloadsEmptyDashboardAndRejectsStaleTap() {
        setup()
        val empty = kitchen.copy(revision = 1, dashboard = LayoutDocument(emptyList()), entities = emptyList())
        server.enqueue(reply())
        editorReplies()
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        server.enqueue(reply(empty))
        server.enqueue(MockResponse().setResponseCode(409))
        server.enqueue(reply(empty.copy(revision = 2)))
        server.enqueue(MockResponse().setResponseCode(401))
        open {
            ui.awaitContent(light.name)
            icon("Owner settings")
            pin()
            ui.awaitContent("Arrange favorites")
            val stale = display.draft!!
            runBlocking { display.loadCatalog(stale) }
            ui.runOnIdle {
                stale.document = empty.dashboard!!
                display.publish(stale)
                display.change(light.command(kitchen)!!)
            }
            awaitDisplay { it.room?.revision == 1L }
            assertEquals(PublicationOutcome.Confirmed, display.state.publication)
            assertTrue(display.state.favorites.isEmpty())
            assertNull(stale.catalog)
            ui.onNodeWithText("Arrange favorites").assertDoesNotExist()
            render("published-owner")
            ui.runOnIdle {
                assertThrows(IllegalStateException::class.java) { display.publish(stale) }
                display.publish(display.draft!!)
            }
            awaitDisplay { it.room?.revision == 2L }
            assertEquals(PublicationOutcome.Conflict, display.state.publication)
            tap("Cancel")
            ui.awaitContent("No tiles selected")
            render("published-empty")
            ui.runOnIdle { display.refresh() }
            awaitDisplay { it.connection == Connection.Revoked }
            assertNull(store.pairing())
            val requests = List(9) { server.takeRequest(3, TimeUnit.SECONDS)!! }.filterNot { it.method == "DELETE" }
            assertEquals(listOf("GET", "POST", "POST", "POST", "GET", "POST", "GET", "GET"),
                requests.map { it.method })
            assertEquals("$path/dashboard", requests[3].path)
            assertEquals("editor", requests[3].getHeader("X-Display-Editor"))
            assertNull(requests[5].getHeader("X-Display-Editor"))
        }
    }

    @Test @Config(qualifiers = "+night") fun publishedEmptyAtNight() {
        setup()
        server.enqueue(reply(kitchen.copy(revision = 2, dashboard = LayoutDocument(emptyList()), entities = emptyList())))
        open {
            ui.awaitContent("No tiles selected")
            render("published-empty-night")
            icon("Owner settings")
            pin()
            ui.awaitContent("Display and screensaver")
            render("published-owner-night")
            tap("Save and lock")
            ui.awaitContent("No tiles selected")
            assertNull(display.draft)
        }
    }

    @Test fun firstAssignmentRequiresProofAndReadsBackTheExactDocument() {
        setup()
        val state = DisplayState(Connection.Waiting, pairingId = ID, origin = origin)
        val saved = store.pairing()!!
        val draft = OwnerDraft(state)
        draft.area = kitchen.area_id
        val layout = OwnerDraft(DisplayState(Connection.Online, kitchen, listOf(light.entity_id))).document
        draft.document = layout
        assertThrows(IllegalStateException::class.java) { draft.publication(state) }
        editorReplies()
        val result = Published(ID, ASSIGNMENT, 1, layout)
        server.enqueue(MockResponse().setBody(Json.encodeToString(result)))
        val published = kitchen.copy(revision = 1, dashboard = layout, entities = listOf(light.copy(area_id = "kitchen")))
        server.enqueue(reply(published))
        runBlocking {
            draft.loadCatalog(api, saved, this)
            try {
                val request = draft.publication(state)
                assertNull(request.send(api, saved))
                assertEquals(PublicationOutcome.Confirmed, request.verify(api.dashboard(saved)))
                assertEquals(PublicationOutcome.Unconfirmed, request.verify(kitchen))
            } finally {
                draft.close()
            }
        }
        repeat(2) { server.takeRequest() }
        val post = server.takeRequest()
        assertEquals("editor", post.getHeader("X-Display-Editor"))
        assertEquals(Publication(null, kitchen.area_id, 0, layout),
            Json.decodeFromString<Publication>(post.body.readUtf8()))
        assertNull(server.takeRequest().getHeader("X-Display-Editor"))
    }

    @Test fun accessConflictReloadsAndCannotReplayAnOldTouch() {
        setup()
        val layout = OwnerDraft(DisplayState(Connection.Online, kitchen, listOf(light.entity_id))).document
        val room = kitchen.copy(revision = 5, dashboard = layout, entities = listOf(light.copy(area_id = "kitchen")))
        server.enqueue(reply(room))
        server.enqueue(MockResponse().setResponseCode(409))
        server.enqueue(reply(room.copy(revision = 6)))
        open {
            ui.awaitContent(light.name)
            ui.onNodeWithText(light.name).performClick()
            awaitDisplay { it.room?.revision == 6L }
            ui.runOnIdle { display.change(light.command(room)!!) }
            assertNull(display.state.pending)
            assertEquals(3, server.requestCount)
            assertEquals("GET", server.takeRequest().method)
            val post = server.takeRequest()
            assertEquals("POST", post.method)
            assertEquals(light.command(room), Json.decodeFromString<DisplayCommand>(post.body.readUtf8()))
            assertEquals("GET", server.takeRequest().method)
        }
    }

    @Test fun accessDenialAndExpiryEraseCatalogWithoutGrantingControl() {
        setup()
        val state = DisplayState(Connection.Online, kitchen.copy(entities = listOf(light.copy(controllable = false))),
            listOf(light.entity_id), pairingId = ID, origin = origin)
        val saved = store.pairing()!!
        val draft = OwnerDraft(state)
        assertTrue(draft.document.tiles.single().actions.isEmpty())
        editorReplies()
        server.enqueue(MockResponse().setResponseCode(403))
        server.enqueue(MockResponse().setBody("""{"editor":"expired","expires_at":"2000-01-01T00:00:00Z"}"""))
        runBlocking {
            draft.loadCatalog(api, saved, this)
            assertNotNull(draft.catalog)
            val denied = runCatching { draft.loadCatalog(api, saved, this) }.exceptionOrNull()
            assertEquals(403, (denied as RoomError).status)
            assertNull(draft.catalog)
            assertThrows(IllegalStateException::class.java) { draft.publication(state) }
            assertTrue(runCatching { draft.loadCatalog(api, saved, this) }.isFailure)
            assertNull(draft.catalog)
        }
        assertEquals(4, server.requestCount)
        server.enqueue(reply(state.room!!.copy(revision = 1, dashboard = draft.document, entities = listOf(light))))
        assertThrows(IllegalStateException::class.java) { api.dashboard(saved) }
        server.enqueue(reply(kitchen.copy(revision = 1, dashboard = LayoutDocument(emptyList()))))
        assertThrows(IllegalStateException::class.java) { api.dashboard(saved) }
    }

    @Test fun accessRejectedPublicationKeepsLegacyOrderAndOptIns() {
        configure(DisplayPreferences(wakeWord = true, audio = ReceiverOptions(enabled = true, limit = 22)))
        server.enqueue(reply(sources))
        editorReplies()
        server.enqueue(MockResponse().setResponseCode(403))
        server.enqueue(reply(sources))
        // The opted-in receiver can poll before the owner opens settings.
        val dashboard = server.dispatcher
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path == "/api/companion/pairing/receivers/receive")
                    MockResponse().setBody("""{"action":"idle"}""")
                else dashboard.dispatch(request)
        }
        open {
            ui.awaitContent(light.name)
            val before = display.state
            icon("Owner settings")
            pin()
            ui.awaitContent("Arrange favorites")
            val draft = display.draft!!
            runBlocking { display.loadCatalog(draft) }
            ui.runOnIdle {
                draft.document = LayoutDocument(emptyList())
                display.publish(draft)
            }
            awaitDisplay { it.publication == PublicationOutcome.Rejected }
            assertNull(draft.catalog)
            assertEquals(before.order, display.state.order)
            assertEquals(before.preferences, display.state.preferences)
            assertEquals(0L, display.state.room!!.revision)
            assertEquals(before.order, display.draft!!.document.tiles.map { it.entity_id })
        }
    }

    @Test fun accessRevokedWhileSearchingErasesThePairedDraft() {
        setup()
        server.enqueue(reply())
        editorReplies()
        server.enqueue(MockResponse().setResponseCode(401))
        open {
            ui.awaitContent(light.name)
            icon("Owner settings")
            pin()
            ui.awaitContent("Arrange favorites")
            val draft = display.draft!!
            runBlocking {
                display.loadCatalog(draft)
                val error = runCatching { display.loadCatalog(draft) }.exceptionOrNull()
                assertEquals(401, (error as RoomError).status)
            }
            awaitDisplay { it.connection == Connection.Revoked }
            assertNull(draft.catalog)
            assertNull(display.draft)
            assertNull(store.pairing())
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-port-night-mdpi", fontScale = 1.3f)
    fun publishedMissingSourceRequiresExplicitRemoval() {
        configure()
        server.enqueue(reply(sources.copy(revision = 1, entities = emptyList(), dashboard = LayoutDocument(emptyList()))))
        open {
            ui.awaitContent("No tiles selected")
            render("published-narrow")
            icon("Owner settings")
            pin()
            ui.awaitContent("Display and screensaver")
            tap("Display and screensaver")
            ui.onNodeWithText("Motion sensor").performScrollTo()
            ui.onAllNodesWithText("Unavailable").assertCountEquals(2)
            render("published-sources")
            tap("Motion sensor")
            ui.onNode(hasText("Off") and hasAnyAncestor(isPopup())).performScrollTo().performClick()
            tap("Save and lock")
            ui.awaitContent("No tiles selected")
            assertEquals(options.copy(motion = null), store.snapshot()!!.preferences)
        }
    }

    @Test fun day() = preview(kitchen, "day")
    @Test @Config(qualifiers = "+night") fun night() = preview(bedroom, "night")
    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-port-mdpi")
    fun portrait() = preview(kitchen, "portrait")
    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-port-mdpi")
    fun dynamicColor() = preview(kitchen, "dynamic", true)
    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-port-night-mdpi", fontScale = 1.3f)
    fun narrow() = preview(kitchen.copy(entities = kitchen.entities + light.copy(entity_id = "light.extra",
        name = "Reading lamp beside the dining room window", controllable = false)), "narrow")

    @Test fun independentEncryptedLayoutsAndThrottleSurviveRestart() {
        var time = 100L
        val dirs = listOf(folder.newFolder(), folder.newFolder())
        fun restore(i: Int) = DisplayStore(dirs[i], { key }, { time })
        val one = Pairing("https://home.example", ID, "Tablet", "private-credential")
        val two = Pairing(one.origin, UUID.randomUUID().toString(), "Tablet", "other")
        val bed = bedroom.copy(pairing_id = two.id)
        listOf(one to kitchen, two to bed).forEachIndexed { i, (saved, room) ->
            val disk = restore(i)
            disk.create(PIN)
            disk.replace(null, saved)
            val ids = disk.layout(saved, room)
            disk.layout(saved, room, ids.reversed().take(i + 1))
            assertFalse(dirs[i].walk().filter { it.isFile }.any {
                val text = it.readText()
                text.contains(saved.credential) || text.contains(PIN) || text.contains(saved.origin)
            })
        }
        assertEquals(listOf("automation.porch"), restore(0).layout(one, kitchen))
        assertEquals(listOf("weather.local", "light.cove"), restore(1).layout(two, bed))
        repeat(5) { restore(0).unlock("000000") }
        assertEquals(DisplayStore.Access.Wait, restore(0).unlock(PIN))
        time += 60_001
        assertEquals(DisplayStore.Access.Granted, restore(0).unlock(PIN))
        assertEquals(bedroom.entities.size, restore(0).layout(one, bedroom).size)
        assertThrows(IllegalStateException::class.java) { restore(0).layout(two, bed) }
        assertThrows(IllegalStateException::class.java) { restore(0).layout(one, kitchen, listOf(light.entity_id)) }
        dirs[0].resolve("display/settings").writeText("broken")
        assertTrue(restore(0).active.value)
        assertThrows(Exception::class.java) { restore(0).unlock(PIN) }
    }

    @Test fun ownerGrantsSpeedWithoutPowerAndPublishedFanChecksEveryWrite() {
        setup()
        val empty = LayoutDocument(emptyList())
        val fan = Reading("fan.den", "Ceiling Fan", "on", OLD, true, actions = listOf("speed"),
            speed = 33, speed_count = 3)
        val entry = CatalogEntry(fan.entity_id, fan.name, true, listOf("power", "speed"))
        val catalog = Catalog(mapOf("kitchen" to "Kitchen"), listOf(entry))
        server.enqueue(reply(publishedFeed(empty)))
        open {
            ui.awaitContent("No tiles selected")
            icon("Owner settings")
            pin()
            ui.awaitContent("Edit dashboard")
            tap("Edit dashboard")
            press("Choose devices")
            openList(catalog)
            press("Select all matches")
            press("Review tiles")
            press("Edit tile")
            val power = ui.onNodeWithText("Allow control · On and off")
            val speed = ui.onNodeWithText("Allow control · Fan speed")
            power.assertIsOff().performScrollTo().performClick()
            speed.assertIsOff().performScrollTo().performClick()
            power.assertIsOn().performClick()
            speed.assertIsOn()
            ui.runOnIdle { renderScreen("permissions", activity, "hc33") }
            press("Apply")
            val layout = display.draft!!.document
            assertEquals(listOf("speed"), layout.tiles.single().actions)
            val room = kitchen.copy(revision = 2, dashboard = layout, entities = listOf(fan))
            server.enqueue(MockResponse().setBody(Json.encodeToString(Published(ID, ASSIGNMENT, 2, layout))))
            server.enqueue(reply(room))
            press("Save and lock")
            awaitDisplay { it.room == room && display.draft == null }
            repeat(3) { server.takeRequest() }
            val post = server.takeRequest()
            assertEquals("$path/dashboard", post.path)
            assertEquals("browse", post.getHeader("X-Display-Editor"))
            assertEquals(layout, Json.decodeFromString<Publication>(post.body.readUtf8()).dashboard)
            assertEquals("GET", server.takeRequest().method)
            assertEquals("DELETE", server.takeRequest(3, TimeUnit.SECONDS)?.method)
            ui.onNodeWithText(fan.name).assertHasNoClickAction()
            val command = fan.levelCommand(room, 66)!!
            ui.runOnIdle {
                for (bad in listOf(command.copy(speed = 50), command.copy(power = false),
                    command.copy(speed = null, power = false), command.copy(expected_updated = NEW),
                    command.copy(revision = 1), command.copy(brightness = 66))) display.change(bad)
            }
            assertNull(display.state.pending)
            val actual = fan.copy(updated = NEW, speed = 66)
            server.enqueue(MockResponse().setBody(Json.encodeToString(DisplayResult("confirmed", actual))))
            icon("Fan speed for Ceiling Fan")
            icon("Increase Fan speed")
            press("Set to 66%")
            ui.awaitContent("Device confirmed the change.")
            ui.onNodeWithText("On · 66%").assertIsDisplayed()
            val change = server.takeRequest()
            assertEquals(path, change.path)
            assertNull(change.getHeader("X-Display-Editor"))
            assertEquals(command, Json.decodeFromString<DisplayCommand>(change.body.readUtf8()))
            server.enqueue(MockResponse().setResponseCode(503).addHeader("Retry-After", "0"))
            server.enqueue(reply(room.copy(entities = listOf(actual))))
            icon("Fan speed for Ceiling Fan")
            icon("Increase Fan speed")
            press("Set to 100%")
            ui.awaitContent("Room offline")
            press("Retry")
            ui.awaitContent(fan.name)
            assertEquals(9, server.requestCount)
            assertEquals(actual.levelCommand(room, 100), Json.decodeFromString<DisplayCommand>(server.takeRequest().body.readUtf8()))
            assertEquals("GET", server.takeRequest().method)
        }
    }

    @Test fun brightnessCannotGainPowerThroughAReadbackOrLostAuthorization() {
        setup()
        val row = light.copy(actions = listOf("brightness"))
        val tile = Tile(row.entity_id, mapOf("4" to Cell(0, 0, 1, 2)), listOf("brightness"))
        val room = kitchen.copy(entities = listOf(row), revision = 3, dashboard = LayoutDocument(listOf(tile)))
        val elevated = row.copy(actions = listOf("brightness", "power"), brightness = 66, updated = NEW)
        server.enqueue(reply(room.copy(entities = listOf(elevated))))
        assertThrows(IllegalStateException::class.java) { api.dashboard(store.pairing()!!) }
        server.enqueue(reply(room))
        server.enqueue(MockResponse().setBody(Json.encodeToString(DisplayResult("confirmed", elevated))))
        server.enqueue(reply(room))
        server.enqueue(MockResponse().setResponseCode(401))
        open {
            ui.awaitContent(row.name)
            icon("Brightness for Counter lights")
            icon("Increase Brightness")
            press("Set to 66%")
            ui.awaitContent("Room offline")
            ui.onNodeWithText(row.name).assertDoesNotExist()
            press("Retry")
            ui.awaitContent(row.name)
            icon("Brightness for Counter lights")
            icon("Decrease Brightness")
            press("Set to 64%")
            ui.awaitContent("Display access ended")
            assertNull(store.pairing())
            assertEquals(5, server.requestCount)
            repeat(2) { server.takeRequest() }
            assertEquals(row.levelCommand(room, 66), Json.decodeFromString<DisplayCommand>(server.takeRequest().body.readUtf8()))
            assertEquals("GET", server.takeRequest().method)
            assertEquals(row.levelCommand(room, 64), Json.decodeFromString<DisplayCommand>(server.takeRequest().body.readUtf8()))
        }
    }

    @Test fun publishedPreviewIsInertAndGridSendsOnlyExactStepsAfterReadback() {
        setup()
        val lamp = light.copy(device_name = "Kitchen Light 1")
        val floor = heat.copy(target = 21.25, step = .25)
        val room = kitchen.copy(entities = listOf(lamp, floor), revision = 8, dashboard = LayoutDocument(listOf(
            Tile(lamp.entity_id, mapOf("4" to Cell(0, 0, 1, 2)), listOf("power")),
            Tile(floor.entity_id, mapOf("4" to Cell(1, 0, 1, 2)), listOf("target"), label = "Floor", precision = 0),
        )))
        val results = listOf(
            DisplayResult("confirmed", light.copy(state = "off", updated = NEW, brightness = null)),
            DisplayResult("confirmed", floor.copy(target = 21.5, updated = NEW)),
            DisplayResult("changed", floor.copy(target = 22.0, updated = NEW)),
            DisplayResult("confirmed", floor.copy(target = 21.75, updated = NEW)),
        )
        var posts = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "GET") return reply(room)
                gate.await(10, TimeUnit.SECONDS)
                return MockResponse().setBody(Json.encodeToString(results[posts++]))
            }
        }
        open {
            ui.awaitContent("Kitchen Light 1")
            icon("Owner settings")
            pin()
            ui.awaitContent("Layout preview")
            tap("Layout preview")
            ui.awaitContent("Back to editor")
            ui.onNodeWithText("Kitchen Light 1").assertHasNoClickAction().performTouchInput { click() }
            ui.onNodeWithContentDescription("Raise Floor by 0.25°C").assertIsNotEnabled()
            ui.onNodeWithText("Back to editor").performClick()
            tap("Cancel")
            ui.awaitContent("Kitchen Light 1")
            assertEquals(1, server.requestCount)
            ui.onNodeWithText("Kitchen Light 1").assertIsOn().performClick()
            ui.awaitContent("Checking device…")
            ui.onNodeWithText("Kitchen Light 1").assertIsOn().assertIsNotEnabled()
            ui.onNodeWithContentDescription("Raise Floor by 0.25°C").assertIsNotEnabled()
            ui.runOnIdle { renderScreen("pending", activity, "hc30") }
            gate.countDown()
            ui.awaitContent("Device confirmed the change.")
            ui.onNodeWithText("Kitchen Light 1").assertIsOff()
            ui.onNodeWithText("Set to 21.25°C", substring = true).assertIsDisplayed()
            icon("Raise Floor by 0.25°C")
            awaitDisplay { it.room?.entities?.last()?.target == 21.5 }
            ui.onNodeWithText("Device confirmed the change.").assertIsDisplayed()
            icon("Lower Floor by 0.25°C")
            ui.awaitContent("Device changed. Check its latest reading.")
            ui.onNodeWithText("Set to 22°C", substring = true).assertIsDisplayed()
            icon("Lower Floor by 0.25°C")
            ui.awaitContent("Change unconfirmed. Check the device before trying again.")
            ui.runOnIdle { renderScreen("unconfirmed", activity, "hc30") }
            assertEquals(5, server.requestCount)
            assertEquals("GET", server.takeRequest().method)
            for (expected in listOf(lamp.command(room), floor.command(room, 1),
                results[1].entity.command(room, -1), results[2].entity.command(room, -1))) {
                val post = server.takeRequest()
                assertEquals("POST", post.method)
                assertEquals(expected, Json.decodeFromString<DisplayCommand>(post.body.readUtf8()))
            }
        }
    }

    @Test fun pendingReadbackAndNoReplayAfterLostResponse() {
        setup()
        var calls = 0
        val off = light.copy(state = "off", updated = NEW, brightness = null)
        val requests = java.util.concurrent.ConcurrentLinkedQueue<RecordedRequest>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                if (request.method == "GET") return reply()
                if (++calls > 1) return MockResponse().setResponseCode(503).addHeader("Retry-After", "0")
                gate.await(10, TimeUnit.SECONDS)
                return MockResponse().setBody(Json.encodeToString(DisplayResult("confirmed", off)))
            }
        }
        open {
            ui.awaitContent(light.name)
            ui.onNodeWithText(light.name).assertIsOn().performClick()
            ui.awaitContent("Checking device…")
            ui.onNodeWithText(light.name).assertIsOn().assertIsNotEnabled()
            ui.onNodeWithContentDescription("Start screensaver").assertDoesNotExist()
            render("checking")
            gate.countDown()
            ui.awaitContent("Device confirmed the change.")
            ui.onNodeWithText(light.name).assertIsOff()
            icon("Raise Underfloor heating by 0.5°C")
            ui.awaitContent("Room offline")
            ui.onNodeWithText(light.name).assertDoesNotExist()
            render("lost")
            ui.onNodeWithText("Retry").performClick()
            ui.awaitContent(light.name)
            ui.onNodeWithText(light.name).assertIsOn()
            val posts = requests.filter { it.method == "POST" }
            assertEquals(2, posts.size)
            assertEquals(light.command(ASSIGNMENT), Json.decodeFromString<DisplayCommand>(posts[0].body.readUtf8()))
            assertEquals(heat.command(ASSIGNMENT, 1), Json.decodeFromString<DisplayCommand>(posts[1].body.readUtf8()))
            assertTrue(requests.all { it.path == path && it.getHeader("Authorization") == "Bearer synthetic" })
        }
    }

    @Test fun staleOrMismatchedResponseCannotClaimSuccess() {
        val cmd = light.command(ASSIGNMENT)!!
        assertFalse(cmd.confirmedBy(DisplayResult("confirmed", light.copy(state = "off"))))
        assertFalse(cmd.confirmedBy(DisplayResult("confirmed", light.copy(updated = NEW))))
        assertNull(heat.copy(target = 25.0).command(ASSIGNMENT, 1))
        assertNull(heat.copy(step = null).command(ASSIGNMENT, 1))
        assertNull(light.copy(controllable = false).command(ASSIGNMENT))
        setup()
        server.enqueue(reply())
        server.enqueue(MockResponse().setBody(Json.encodeToString(DisplayResult("confirmed", light.copy(updated = NEW)))))
        server.enqueue(MockResponse().setResponseCode(401))
        open {
            ui.awaitContent(light.name)
            ui.onNodeWithText(light.name).performClick()
            ui.awaitContent("Change unconfirmed. Check the device before trying again.")
            ui.onNodeWithText(light.name).assertIsOn()
            icon("Refresh room")
            ui.awaitContent("Display access ended")
            assertNull(store.pairing())
            assertTrue(store.active.value)
            ui.onNodeWithText(light.name).assertDoesNotExist()
        }
    }

    private fun pin(code: String = PIN) {
        ui.onNode(hasSetTextAction()).performTextReplacement(code)
        tap("Unlock settings")
    }

    @Test fun ownerCanEditAndCancelAndBackgroundRelocks() {
        setup()
        repeat(3) { server.enqueue(reply()) }
        Robolectric.buildActivity(ComponentActivity::class.java).use { window ->
            activity = window.setup().get()
            activity.setContent { HavenCoreTheme { KioskScreen(display, app.container.settings, activity.window) } }
            ui.awaitContent("Kitchen")
            icon("Owner settings")
            pin("999999")
            ui.awaitContent("Incorrect PIN. Try again.")
            pin()
            ui.awaitContent("Arrange favorites")
            render("editor")
            icon("Move Dining table up")
            ui.onNodeWithContentDescription("Remove Humidity from favorites").performScrollTo().performClick()
            tap("Save and lock")
            ui.awaitContent("Microphone and room audio off")
            ui.waitForIdle()
            assertEquals(listOf("weather.local", "light.table", "light.counter"), display.state.order.take(3))
            ui.onNodeWithText("Humidity").assertDoesNotExist()
            icon("Owner settings")
            pin()
            ui.awaitContent("Arrange favorites")
            icon("Remove Counter lights from favorites")
            tap("Cancel")
            ui.onNodeWithText("Counter lights").assertExists()
            icon("Owner settings")
            pin()
            ui.awaitContent("Arrange favorites")
            window.pause().resume()
            ui.awaitContent("Counter lights")
            ui.onNodeWithText("Switch to Companion").assertDoesNotExist()
            window.recreate()
            activity = window.get()
            activity.setContent { HavenCoreTheme { KioskScreen(display, app.container.settings, activity.window) } }
            ui.awaitContent("Kitchen")
            ui.onNodeWithText("Humidity").assertDoesNotExist()
        }
    }

    @Test fun enrollmentWaitsForOwnerAndReassignmentReplacesOldRoom() {
        setup(false)
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"label":"Tablet","pairing_id":"$ID",
            "scopes":["identity","display"],"credential":"synthetic","paired_at":"$OLD"}"""))
        server.enqueue(MockResponse().setResponseCode(403))
        server.enqueue(reply())
        server.enqueue(reply(bedroom))
        open {
            ui.awaitContent("Ready for setup")
            icon("Owner settings")
            pin()
            ui.awaitContent("Pair this display")
            render("pair")
            listOf(origin, "Tablet", "invitation").forEachIndexed { i, text ->
                ui.onAllNodes(hasSetTextAction())[i].performTextReplacement(text)
            }
            tap("Pair with $origin")
            ui.awaitContent("Waiting for a room")
            val request = server.takeRequest()
            assertEquals("""{"label":"Tablet","reminders":false,"display":true}""", request.body.readUtf8())
            tap("Check access")
            ui.awaitContent("Arrange favorites")
            tap("Cancel")
            icon("Refresh room")
            ui.awaitContent("Bedroom")
            ui.onNodeWithText("Counter lights").assertDoesNotExist()
        }
    }

    @Test fun offlineTimerRetriesOnlyReadsAndReassignmentRejectsOldCommand() {
        setup()
        server.enqueue(reply())
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(reply(bedroom))
        open {
            ui.awaitContent("Kitchen")
            ui.onNodeWithText("Counter lights").performClick()
            ui.awaitContent("Room offline")
            shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.SECONDS)
            ui.awaitContent("Bedroom")
            display.change(light.command(ASSIGNMENT)!!)
            ui.waitForIdle()
            assertEquals(3, server.requestCount)
            assertEquals(listOf("GET", "POST", "GET"), List(3) { server.takeRequest().method })
        }
    }

    @Test fun interruptedPollCannotReplaceTheNewRoomsSavedOrder() {
        setup()
        val old = CountDownLatch(1)
        val sent = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (old.count == 0L) return reply(bedroom)
                old.countDown()
                gate.await(10, TimeUnit.SECONDS)
                sent.countDown()
                return reply()
            }
        }
        open {
            ui.waitUntil(5000) {
                shadowOf(Looper.getMainLooper()).idle()
                old.count == 0L
            }
            val next = Any()
            display.resume(next)
            ui.awaitContent("Bedroom")
            val saved = store.pairing()!!
            store.layout(saved, bedroom, listOf("light.bed"))
            gate.countDown()
            assertTrue(sent.await(5, TimeUnit.SECONDS))
            ui.waitUntil(5000) {
                ReflectionHelpers.getField<OkHttpClient>(api, "client").dispatcher.runningCallsCount() == 0
            }
            ui.waitForIdle()
            assertEquals(listOf("light.bed"), store.layout(saved, bedroom))
            ui.onNodeWithText("Kitchen").assertDoesNotExist()
            display.pause(next)
        }
    }

    @Test fun legacyWallStopsAtReviewBeforeAnyHistoryOrWake() {
        val settings = app.container.settings
        val preferences = ReflectionHelpers.getField<DataStore<Preferences>>(settings, "store")
        runBlocking {
            settings.update("https://home.example", "Wall")
            preferences.edit {
                it[booleanPreferencesKey("wall_display_enabled")] = true
                it.remove(booleanPreferencesKey("wall_reviewed"))
            }
        }
        try {
            Robolectric.buildActivity(MainActivity::class.java).use { window ->
                activity = window.setup().get()
                ui.awaitContent("Review wall display")
                ui.onNodeWithText("Conversations").assertDoesNotExist()
                ui.onNodeWithText("History").assertDoesNotExist()
                ui.onNodeWithText("Shared room display").performClick()
                ui.onNodeWithText("Set up Kiosk").assertIsDisplayed()
                render("legacy")
            }
        } finally {
            runBlocking {
                settings.setWallDisplayEnabled(false)
                settings.update("", "Tablet")
            }
        }
    }

    @Test fun settingsCreatesLockedRoleAndExitNeedsPinAndConfirmation() {
        val container = app.container
        val file = ReflectionHelpers.getField<ProtectedFile>(container.display, "file")
        ReflectionHelpers.setField(file, "key", { key })
        runBlocking {
            container.settings.update("", "Tablet")
            container.settings.setDefaultAssistantPromptSeen(true)
            container.settings.setWallDisplayEnabled(false)
        }
        val draft = container.reviewedDrafts.prepare("Old draft")
        Robolectric.buildActivity(MainActivity::class.java).use { window ->
            activity = window.setup().get()
            ui.awaitContent("Shared room display")
            tap("Shared room display")
            ui.onNodeWithText("Set up Kiosk").performScrollTo()
            render("settings")
            tap("Set up Kiosk")
            val fields = ui.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog()))
            fields[0].performTextReplacement(PIN)
            fields[1].performTextReplacement("000000")
            ui.onNodeWithText("Lock and start Kiosk").assertIsNotEnabled()
            fields[1].performTextReplacement(PIN)
            ui.onNodeWithText("Lock and start Kiosk").performClick()
            ui.waitUntil(5000) {
                shadowOf(Looper.getMainLooper()).idle()
                container.display.active.value && activity.isFinishing
            }
            assertNull(container.reviewedDrafts.take(draft))
        }
        Robolectric.buildActivity(MainActivity::class.java).use { window ->
            activity = window.setup().get()
            ui.awaitContent("Ready for setup")
            ui.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
            pin("000000")
            ui.awaitContent("Incorrect PIN. Try again.")
            ui.onNodeWithText("Switch to Companion").assertDoesNotExist()
            pin()
            ui.awaitContent("Switch to Companion")
            tap("Switch to Companion")
            assertTrue(container.display.active.value)
            tap("Switch to Companion")
            ui.waitUntil(5000) {
                shadowOf(Looper.getMainLooper()).idle()
                !container.display.active.value && activity.isFinishing
            }
        }
    }

    @Test fun mainActivityRejectsPrivateEntryPointsEvenWithWakeExtras() {
        val container = app.container
        val file = ReflectionHelpers.getField<ProtectedFile>(container.display, "file")
        ReflectionHelpers.setField(file, "key", { key })
        container.display.create(PIN)
        assertFalse(container.pushNotifier.notify(PushPayload(title = "Private")))
        val intent = Intent(app, MainActivity::class.java).putExtra(PushNotifier.EXTRA_SESSION_ID, "thread")
            .putExtra(MicrophoneForegroundService.EXTRA_KIOSK, true)
            .putExtra(MicrophoneForegroundService.EXTRA_CAPTURE_PATH, "untrusted")
        Robolectric.buildActivity(MainActivity::class.java, intent).use { window ->
            activity = window.setup().get()
            ui.awaitContent("Ready for setup")
            assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            window.newIntent(intent)
            window.recreate()
            ui.awaitContent("Ready for setup")
            ui.onNodeWithText("History").assertDoesNotExist()
            ui.onNodeWithText("Chat").assertDoesNotExist()
            Robolectric.buildActivity(ShareActivity::class.java).use { share ->
                assertTrue(share.create().get().isFinishing)
            }
        }
    }
    private val motion = Reading("binary_sensor.hall", "Hall motion", "off", OLD, kind = "motion",
        triggered = java.time.Instant.EPOCH.toString())
    private val bell = Reading("automation.bell", "Doorbell pressed", "on", OLD, triggered = motion.triggered)
    private val sources = kitchen.copy(entities = listOf(weather, light, motion, bell))
    private val options = DisplayPreferences(idleMinutes = 1, motion = motion.entity_id, doorbell = bell.entity_id)

    private fun configure(prefs: DisplayPreferences = options) {
        setup()
        val saved = store.pairing()!!
        store.layout(saved, sources)
        store.layout(saved, sources, listOf(weather.entity_id, light.entity_id), prefs)
    }

    @Test fun preferencesPersistAcrossRestartAndPinFailuresButNotReassignment() {
        val chosen = options.copy(wakeWord = true, hills = false, dayLevel = 60, nightLevel = 10,
            audio = ReceiverOptions(enabled = true, limit = 25))
        configure(chosen)
        val saved = store.pairing()!!
        store.unlock("123456")
        assertEquals(chosen, DisplayStore(folder.root, { key }).snapshot()!!.preferences)
        store.unlock(PIN)
        assertEquals(chosen, store.snapshot()!!.preferences)
        for (invalid in listOf(chosen.copy(motion = light.entity_id), chosen.copy(doorbell = "automation.other"),
            chosen.copy(dayStart = chosen.nightStart))) {
            assertThrows(IllegalStateException::class.java) { store.layout(saved, sources, emptyList(), invalid) }
        }
        assertEquals(chosen, store.snapshot()!!.preferences)
        store.layout(saved, bedroom)
        assertEquals(DisplayPreferences(), store.snapshot()!!.preferences)
        store.replace(saved.id, null)
        assertNull(store.snapshot())
    }

    @Test fun ownerChoosesScheduleBackgroundAndAuthorizedSourcesThenLocks() {
        setup()
        server.enqueue(reply(sources))
        open {
            ui.awaitContent("Kitchen")
            icon("Owner settings")
            pin()
            ui.awaitContent("Arrange favorites")
            tap("Display and screensaver")
            fun choose(title: String, item: String) {
                tap(title)
                ui.onNode(hasText(item) and hasAnyAncestor(isPopup())).performScrollTo().performClick()
            }
            tap("Start after")
            ui.onNodeWithText("1 min").performClick()
            choose("Background", "Plain")
            ui.onNodeWithText("Start after").performScrollTo()
            ui.runOnIdle { renderScreen("options", activity, "hc20") }
            choose("07:00", "22:00")
            ui.onNodeWithText("Save and lock").assertIsNotEnabled()
            ui.onNodeWithText("Choose different start times for day and night.").performScrollTo()
            ui.runOnIdle { renderScreen("times", activity, "hc20") }
            choose("Day · 70% from", "08:00")
            ui.onNodeWithContentDescription("Day").performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(80f) }
            ui.onNodeWithText("Wake with “Hey Selene”").assertIsOff()
                .assertHeightIsAtLeast(HavenTokens.Layout.TouchTarget)
            choose("Motion sensor", "Hall motion\nbinary_sensor.hall")
            choose("Doorbell automation", "Doorbell pressed\nautomation.bell")
            ui.runOnIdle { renderScreen("sources", activity, "hc20") }
            tap("Save and lock")
            ui.awaitContent("Microphone and room audio off")
            val stored = options.copy(hills = false, dayStart = 8, dayLevel = 80)
            assertEquals(stored, store.snapshot()!!.preferences)
            icon("Owner settings")
            pin()
            ui.awaitContent("Arrange favorites")
            tap("Display and screensaver")
            tap("Wake with “Hey Selene”")
            tap("Cancel")
            assertEquals(stored, store.snapshot()!!.preferences)
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-port-night-mdpi", fontScale = 1.3f)
    fun narrowOwnerOptionsScrollToLongNamesAndSave() {
        configure()
        val long = motion.copy(name = "Movement next to the downstairs hallway window")
        server.enqueue(reply(sources.copy(entities = sources.entities - motion + long)))
        open {
            ui.awaitContent("Kitchen")
            icon("Owner settings")
            pin()
            ui.awaitContent("Arrange favorites")
            tap("Display and screensaver")
            ui.onNodeWithText("Night · 20% from").performScrollTo()
            ui.runOnIdle { renderScreen("night-settings", activity, "hc20") }
            ui.onNodeWithText("Save and lock").performScrollTo().assertIsDisplayed()
                .assertHeightIsAtLeast(HavenTokens.Layout.TouchTarget)
            ui.onNodeWithText(long.name, substring = true).assertIsDisplayed()
            ui.runOnIdle { renderScreen("long-sources", activity, "hc20") }
            tap("Save and lock")
            ui.awaitContent("Microphone and room audio off")
            assertEquals(options, store.snapshot()!!.preferences)
        }
    }

    @Test fun optedInTabletUsesDisplayCredentialAndStopsWhenAssignmentChanges() {
        configure(options.copy(audio = ReceiverOptions(true, limit = 25, quietNights = false)))
        server.enqueue(reply(sources))
        server.enqueue(MockResponse().setBody("""{"action":"idle"}"""))
        open {
            ui.awaitContent("Ready for room audio")
            assertEquals(path, server.takeRequest().path)
            val poll = server.takeRequest()
            assertEquals("/api/companion/pairing/receivers/receive", poll.path)
            assertEquals("Bearer synthetic", poll.getHeader("Authorization"))
            val beat = ai.havencore.companion.net.HavenJson.decodeFromString<ReceiverBeat>(poll.body.readUtf8())
            assertEquals(sources.assignment, beat.assignment)
            assertEquals(25, beat.limit)
            assertFalse(beat.quiet)
            server.enqueue(reply(bedroom))
            icon("Refresh room")
            ui.awaitContent("Bedroom")
            ui.awaitContent("Microphone and room audio off")
            assertFalse(store.snapshot()!!.preferences.audio.enabled)
            assertEquals("GET", server.takeRequest().method)
            assertEquals(3, server.requestCount)
        }
    }

    @Test fun touchRestartsDeadlineAndFirstWakeTapDoesNotOperateLight() {
        configure()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = reply(sources)
        }
        open {
            ui.awaitContent("Kitchen")
            val level = activity.window.attributes.screenBrightness
            assertTrue(level == .7f || level == .2f)
            ui.mainClock.advanceTimeBy(45_000)
            ui.onNodeWithText("Kitchen").performTouchInput { click() }
            ui.waitForIdle()
            ui.onNodeWithText("Kitchen").assertIsDisplayed()
            ui.mainClock.advanceTimeBy(20_000)
            ui.onNodeWithText("Kitchen").assertIsDisplayed()
            ui.mainClock.advanceTimeBy(41_000)
            ui.onNodeWithText("Touch to return").assertIsDisplayed()
            ui.onNodeWithText(light.name).assertDoesNotExist()
            activity.sendBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED)
                .putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_AC)
                .putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_NOT_CHARGING))
            ui.waitForIdle()
            assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0)
            assertEquals(level / 2, activity.window.attributes.screenBrightness)
            ui.onNodeWithText("Touch to return").performTouchInput { click(percentOffset(.75f, .16f)) }
            ui.awaitContent("Kitchen")
            assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0)
            ui.onNodeWithText(light.name).assertIsOn()
            assertNull(display.state.pending)
            assertEquals(level, activity.window.attributes.screenBrightness)
            icon("Start screensaver")
            ui.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
            ui.onNodeWithText("Kitchen").assertIsDisplayed()
            repeat(server.requestCount) { assertEquals("GET", server.takeRequest().method) }
        }
    }

    @Test fun manualOnlyAndTimeZoneChangesApplyWithoutWakingOrUnlocking() {
        configure(options.copy(idleMinutes = 0))
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = reply(sources)
        }
        open {
            ui.awaitContent("Kitchen")
            ui.mainClock.advanceTimeBy(301_000)
            ui.onNodeWithText("Kitchen").assertIsDisplayed()
            icon("Start screensaver")
            val previous = java.util.TimeZone.getDefault()
            try {
                for ((hour, expected) in listOf(12 to .35f, 1 to .1f)) {
                    val offset = (hour - ZonedDateTime.now(java.time.ZoneOffset.UTC).hour + 12).mod(24) - 12
                    java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(java.time.ZoneOffset.ofHours(offset)))
                    activity.sendBroadcast(Intent(Intent.ACTION_TIMEZONE_CHANGED))
                    ui.waitForIdle()
                    ui.onNodeWithText("Touch to return").assertIsDisplayed()
                    assertEquals(expected, activity.window.attributes.screenBrightness)
                }
                ui.onNodeWithText("Touch to return").performClick()
                ui.awaitContent("Kitchen")
                assertEquals(.2f, activity.window.attributes.screenBrightness)
            } finally {
                java.util.TimeZone.setDefault(previous)
            }
            icon("Owner settings")
            pin()
            ui.awaitContent("Arrange favorites")
            ui.mainClock.advanceTimeBy(301_000)
            ui.awaitContent("Microphone and room audio off")
            icon("Owner settings")
            ui.onNodeWithText("Unlock settings").assertIsDisplayed()
        }
    }

    @Test fun optedInVoiceWakesOnlyOnlineIdleAndCancelsOnPauseAndActiveTurn() {
        configure(options.copy(wakeWord = true))
        repeat(3) { server.enqueue(reply(sources)) }
        val turn = mutableStateOf(false)
        val signals = kotlinx.coroutines.channels.Channel<Unit>(1)
        var listening = false
        Robolectric.buildActivity(ComponentActivity::class.java).use { window ->
            activity = window.setup().get()
            activity.setContent {
                HavenCoreTheme {
                    KioskScreen(display, app.container.settings, activity.window, turn.value) {
                        check(!listening)
                        listening = true
                        try { signals.receive() } finally { listening = false }
                    }
                }
            }
            ui.awaitContent("Kitchen")
            assertFalse(listening)
            icon("Start screensaver")
            ui.awaitContent("Say “Hey Selene” to return")
            assertTrue(listening)
            signals.trySend(Unit)
            ui.awaitContent("Kitchen")
            assertFalse(listening)
            ui.mainClock.advanceTimeBy(61_000)
            ui.awaitContent("Touch to return")
            ui.runOnIdle { turn.value = true }
            ui.awaitContent("Kitchen")
            assertFalse(listening)
            ui.onNodeWithContentDescription("Start screensaver").assertDoesNotExist()
            ui.mainClock.advanceTimeBy(70_000)
            ui.onNodeWithText("Kitchen").assertIsDisplayed()
            ui.runOnIdle { turn.value = false }
            ui.waitForIdle()
            ui.mainClock.advanceTimeBy(61_000)
            ui.awaitContent("Touch to return")
            window.pause()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(listening)
            assertEquals(-1f, activity.window.attributes.screenBrightness)
            window.resume()
            ui.awaitContent("Kitchen")
            assertFalse(listening)
        }
    }

    @Test fun deniedMicrophoneLeavesTouchAvailableAndNeverStartsPersonalCapture() {
        configure(options.copy(wakeWord = true))
        shadowOf(app).denyPermissions(android.Manifest.permission.RECORD_AUDIO)
        server.enqueue(reply(sources))
        open {
            ui.awaitContent("Kitchen")
            icon("Start screensaver")
            ui.awaitContent("Voice wake unavailable")
            ui.runOnIdle { renderScreen("denied", activity, "hc20") }
            ui.onNodeWithText("Touch to return").performClick()
            ui.awaitContent("Kitchen")
            assertEquals(1, server.requestCount)
            assertNull(shadowOf(activity).nextStartedActivity)
        }
    }

    @Test fun motionAndDoorbellWakeFromAuthorizedPollsAndOldEventsDoNotReplay() {
        configure()
        val event = java.time.Instant.now().minusSeconds(1).toString()
        val moving = sources.copy(entities = listOf(weather, light, motion.copy(state = "on", triggered = event), bell))
        val ringing = moving.copy(entities = moving.entities.dropLast(1) + bell.copy(triggered = event))
        server.enqueue(reply(sources))
        server.enqueue(reply(moving))
        server.enqueue(reply(ringing))
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(reply(ringing))
        server.enqueue(MockResponse().setResponseCode(401))
        open {
            ui.awaitContent("Kitchen")
            for (i in 1..2) {
                icon("Start screensaver")
                ui.onNodeWithText("Touch to return").assertIsDisplayed()
                ui.runOnIdle { display.refresh() }
                ui.awaitContent("Kitchen")
                ui.onNodeWithText("Hall motion").assertDoesNotExist()
            }
            icon("Start screensaver")
            ui.runOnIdle { display.refresh() }
            ui.awaitContent("Room offline")
            ui.onNodeWithText("Touch to return").assertIsDisplayed()
            ui.onNodeWithText("Sunny", substring = true).assertDoesNotExist()
            ui.runOnIdle { display.refresh() }
            ui.waitUntil(5000) {
                shadowOf(Looper.getMainLooper()).idle()
                display.state.room == ringing
            }
            ui.onNodeWithText("Touch to return").assertIsDisplayed()
            ui.runOnIdle { display.refresh() }
            ui.awaitContent("Display access ended")
            ui.onNodeWithText("Touch to return").assertDoesNotExist()
            assertEquals(-1f, activity.window.attributes.screenBrightness)
            assertNull(store.snapshot())
        }
    }

    @Test fun voiceOptInsAreIndependentAndScopedToAssignment() {
        configure()
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        server.enqueue(reply(sources))
        open {
            ui.awaitContent("Kitchen")
            ui.onNodeWithText("Ask Selene").assertDoesNotExist()
            icon("Owner settings")
            pin()
            ui.awaitContent("Arrange favorites")
            tap("Display and screensaver")
            ui.onNodeWithText("Show Selene").assertIsOff().assertHeightIsAtLeast(HavenTokens.Layout.TouchTarget)
            ui.onNodeWithText("Allow voice requests").assertIsOff()
            ui.onNodeWithText("Listen for one follow-up").assertDoesNotExist()
            tap("Show Selene")
            tap("Allow voice requests")
            ui.onNodeWithText("Ask with “Hey Selene”").assertIsOff()
            tap("Ask with “Hey Selene”")
            tap("Listen for one follow-up")
            ui.onNodeWithText("Selene in this room").performScrollTo()
            ui.runOnIdle { renderScreen("options", activity, "hc22") }
            tap("Allow voice requests")
            ui.onNodeWithText("Listen for one follow-up").assertDoesNotExist()
            tap("Allow voice requests")
            ui.onNodeWithText("Listen for one follow-up").assertIsOff()
            ui.onNodeWithText("Ask with “Hey Selene”").assertIsOff()
            tap("Save and lock")
            ui.awaitContent("Ask Selene")
            val stored = DisplayStore(folder.root, { key }).snapshot()!!
            assertEquals(options.copy(avatar = true, voice = true), stored.preferences)
            store.layout(stored.pairing, bedroom)
            assertEquals(DisplayPreferences(), store.snapshot()!!.preferences)
        }
    }

    private fun talking(prefs: DisplayPreferences, fake: FakeSpeech, board: Dashboard = kitchen, block: () -> Unit) {
        setup()
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        val saved = store.pairing()!!
        store.layout(saved, board)
        store.layout(saved, board, board.entities.map { it.entity_id }, prefs)
        server.enqueue(reply(board))
        if (prefs.audio.enabled) server.enqueue(MockResponse().setBody("""{"action":"idle"}"""))
        Robolectric.buildActivity(ComponentActivity::class.java).use { host ->
            activity = host.setup().get()
            activity.setContent {
                HavenCoreTheme {
                    KioskScreen(display, app.container.settings, activity.window, speech = { url, avatar ->
                        assertEquals(origin, url)
                        assertEquals(prefs.avatar, avatar)
                        fake
                    }) { fake.detect() }
                }
            }
            ui.awaitContent("Ask Selene")
            block()
        }
    }

    private fun shot(name: String) {
        ui.waitForIdle()
        ui.runOnIdle { renderScreen(name, activity, "hc23") }
    }

    private fun checkMoon(enabled: Boolean) {
        val moon = ui.onNodeWithTag("kioskMoon", useUnmergedTree = true)
        if (enabled) moon.assertIsDisplayed().assertHasNoClickAction() else moon.assertDoesNotExist()
        assertTrue((activity.window.decorView as ViewGroup).descendants.none { it is WebView })
    }

    private fun voiceWalk(name: String, avatar: Boolean) {
        val fake = FakeSpeech()
        talking(DisplayPreferences(idleMinutes = 1, voice = true, handsFree = true, avatar = avatar, followUp = true), fake) {
            val target = HavenTokens.Layout.TouchTarget
            ui.onNodeWithText("Ask Selene").assertIsDisplayed().assertHeightIsAtLeast(target)
            checkMoon(avatar)
            shot("$name-dashboard")
            icon("Start screensaver")
            ui.awaitContent("Say “Hey Selene” to ask")
            checkMoon(avatar)
            shot("$name-idle")
            assertTrue(fake.detecting)
            fake.wake.trySend(Unit)
            ui.awaitContent("Listening")
            assertFalse(fake.detecting)
            checkMoon(avatar)
            shot("$name-listening")
            fake.captured.trySend(true)
            ui.awaitContent("Thinking")
            checkMoon(avatar)
            shot("$name-thinking")
            fake.transcript.trySend("What is the temperature in Kitchen?")
            ui.awaitContent("Speaking")
            ui.onNodeWithText("The temperature is 20 degrees Celsius.").assertIsDisplayed()
            ui.onNodeWithText("Stop").assertHeightIsAtLeast(target).assertWidthIsAtLeast(target)
            checkMoon(avatar)
            shot("$name-reply")
            assertFalse(fake.detecting)
            assertFalse(fake.wake.trySend(Unit).isSuccess)
            assertEquals(listOf(false), fake.captures)
            fake.finished.trySend(Unit)
            ui.awaitContent("Selene")
            ui.mainClock.advanceTimeBy(400)
            shot("$name-answer")
            assertEquals(1, fake.captures.size)
            ui.mainClock.advanceTimeBy(400)
            ui.awaitContent("Listening for a follow-up")
            checkMoon(avatar)
            fake.captured.trySend(true)
            ui.awaitContent("Thinking")
            fake.transcript.trySend("temperature")
            ui.awaitContent("Speaking")
            fake.finished.trySend(Unit)
            ui.awaitContent("Selene")
            ui.mainClock.advanceTimeBy(5_100)
            ui.awaitContent("Ask Selene")
            checkMoon(avatar)
            assertEquals(listOf(false, true), fake.captures)
            assertTrue(fake.detecting)
            assertFalse(fake.focus)
            ui.mainClock.advanceTimeBy(60_200)
            ui.awaitContent("Touch to return")
            if (avatar) ui.onNodeWithTag("kioskMoon", useUnmergedTree = true).performTouchInput { click() }
            else ui.onNodeWithText("Touch to return").performClick()
            ui.awaitContent("Ask Selene")
            ui.onNodeWithText("Ask Selene").performClick()
            ui.awaitContent("Listening")
            fake.captured.trySend(true)
            ui.awaitContent("Thinking")
            fake.transcript.trySend("temperature")
            ui.awaitContent("Speaking")
            ui.onNodeWithText("Stop").performClick()
            ui.awaitContent("Ask Selene")
            checkMoon(avatar)
            ui.onNodeWithText("The temperature is 20 degrees Celsius.").assertDoesNotExist()
            assertFalse(fake.focus)
            assertTrue(fake.detecting)
            ui.mainClock.advanceTimeBy(1_000)
            assertEquals(listOf(false, true, false), fake.captures)
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun voiceDayWalk() = voiceWalk("day", false)

    @Test @Config(qualifiers = "+night")
    fun voiceNightWalkWithAvatar() = voiceWalk("night", true)

    @Test @Config(qualifiers = "+night")
    fun voiceNightWalk() = voiceWalk("dark", false)

    @Test fun voiceDayWalkWithAvatar() = voiceWalk("avatar", true)

    @Test fun voiceCancelsBeforeUploadOnBackAndOnPauseAndForgetsLateAnswers() {
        val fake = FakeSpeech()
        talking(DisplayPreferences(idleMinutes = 1, voice = true, handsFree = true), fake) {
            ui.onNodeWithText("Ask Selene").performClick()
            ui.awaitContent("Listening")
            ui.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
            ui.awaitContent("Ask Selene")
            assertFalse(fake.focus)
            assertFalse(fake.captured.trySend(true).isSuccess)
            ui.onNodeWithText("Ask Selene").performClick()
            ui.awaitContent("Listening")
            fake.captured.trySend(true)
            ui.awaitContent("Thinking")
            ui.runOnIdle { activity.lifecycle.let { (it as androidx.lifecycle.LifecycleRegistry)
                .handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_PAUSE) } }
            assertFalse(fake.focus)
            assertFalse(fake.transcript.trySend("temperature").isSuccess)
            assertTrue(fake.replies.isEmpty())
        }
    }

    @Test fun voiceStopsReceptionAndDropsReplyOnRevocation() {
        val fake = FakeSpeech()
        talking(DisplayPreferences(idleMinutes = 1, voice = true, avatar = true, audio = ReceiverOptions(true, quietNights = false)), fake) {
            ui.awaitContent("Ready for room audio")
            ui.onNodeWithText("Ask Selene").performClick()
            ui.awaitContent("Listening")
            fake.captured.trySend(true)
            ui.awaitContent("Thinking")
            fake.transcript.trySend("temperature")
            ui.awaitContent("Speaking")
            ui.mainClock.advanceTimeBy(6_000)
            assertEquals(2, server.requestCount)
            server.enqueue(MockResponse().setResponseCode(401))
            ui.runOnIdle { display.refresh() }
            ui.awaitContent("Display access ended")
            checkMoon(false)
            assertFalse(fake.focus)
            assertFalse(fake.finished.trySend(Unit).isSuccess)
            ui.onNodeWithText("temperature", substring = true).assertDoesNotExist()
            assertNull(store.snapshot())
        }
    }

    @Test fun voiceSilenceFocusLossAndSpeechFailureRecoverWithoutReplay() {
        val fake = FakeSpeech()
        talking(DisplayPreferences(idleMinutes = 1, voice = true, avatar = true), fake) {
            ui.onNodeWithText("Ask Selene").performClick()
            ui.awaitContent("Listening")
            fake.captured.trySend(false)
            ui.awaitContent("I didn’t hear a request.")
            assertFalse(fake.focus)
            assertTrue(fake.replies.isEmpty())
            ui.onNodeWithText("Ask again").performClick()
            ui.awaitContent("Listening")
            fake.captured.trySend(true)
            ui.awaitContent("Thinking")
            fake.fail = true
            fake.transcript.trySend("temperature")
            ui.awaitContent("Couldn’t play the reply.")
            ui.onNodeWithText("The temperature is 20 degrees Celsius.").assertIsDisplayed()
            checkMoon(true)
            shot("error")
            fake.fail = false
            ui.onNodeWithText("Ask again").performClick()
            ui.awaitContent("Listening")
            fake.captured.trySend(true)
            ui.awaitContent("Thinking")
            fake.transcript.trySend("read my personal chat")
            ui.awaitContent("Speaking")
            ui.onNodeWithText("personal", substring = true).assertDoesNotExist()
            assertEquals("Ask about the temperature or lights.", fake.replies.last())
            shot("concerned")
            ui.runOnIdle { fake.lostFocus() }
            ui.awaitContent("Ask Selene")
            assertFalse(fake.focus)
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun voiceTouchPermissionPreservesWakeOnlyAndNoFollowUp() {
        val fake = FakeSpeech()
        talking(DisplayPreferences(voice = true, wakeWord = true), fake) {
            assertFalse(fake.detecting)
            icon("Start screensaver")
            ui.awaitContent("Say “Hey Selene” to return")
            fake.wake.trySend(Unit)
            ui.awaitContent("Ask Selene")
            assertTrue(fake.captures.isEmpty())
            ui.onNodeWithText("Ask Selene").performClick()
            ui.awaitContent("Listening")
            fake.captured.trySend(true)
            ui.awaitContent("Thinking")
            fake.transcript.trySend("Temperature?")
            ui.awaitContent("Speaking")
            fake.finished.trySend(Unit)
            ui.awaitContent("Back to room")
            ui.mainClock.advanceTimeBy(5_200)
            ui.awaitContent("Ask Selene")
            assertEquals(listOf(false), fake.captures)
            assertFalse(fake.detecting)
        }
    }

    @Test fun voiceDetectionSuspendedDuringTypingAndPinEntry() {
        val fake = FakeSpeech()
        talking(DisplayPreferences(voice = true, handsFree = true), fake) {
            assertTrue(fake.detecting)
            ui.onNodeWithText("Room request").performClick()
            ui.waitForIdle()
            assertFalse(fake.detecting)
            ui.onNodeWithContentDescription("Close").performClick()
            ui.waitForIdle()
            assertTrue(fake.detecting)
            icon("Owner settings")
            ui.awaitContent("Owner PIN")
            assertFalse(fake.detecting)
            assertFalse(fake.wake.trySend(Unit).isSuccess)
            tap("Cancel")
            ui.awaitContent("Ask Selene")
            assertTrue(fake.detecting)
            assertTrue(fake.captures.isEmpty())
        }
    }

    private fun requestBoard(): Dashboard {
        val lamps = listOf(
            light.copy(area_id = "kitchen", area_name = "Kitchen"),
            light.copy(entity_id = "light.loft", area_id = "loft", area_name = "Loft"),
            light.copy(entity_id = "light.desk", name = "Work light"),
            light.copy(entity_id = "light.hall", name = "Hall", controllable = false),
        )
        val tiles = lamps.mapIndexed { index, row ->
            Tile(row.entity_id, mapOf("4" to Cell(index, 0, 1, 2)), row.liveActions,
                label = "Lamp".takeIf { index < 2 })
        }
        return kitchen.copy(entities = lamps, revision = 7, dashboard = LayoutDocument(tiles))
    }

    private fun say(text: String, board: Dashboard, vararg commands: DisplayCommand) {
        val result = DisplayReply(board.pairing_id, board.assignment, board.revision,
            text.takeIf { commands.isEmpty() }, commands.toList())
        server.enqueue(MockResponse().setBody(Json.encodeToString(result)))
    }

    private fun question(): DisplayQuestion {
        val request = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("POST", request.method)
        assertEquals("$path/conversation", request.path)
        assertEquals("Bearer synthetic", request.getHeader("Authorization"))
        assertNull(request.getHeader("X-Display-Editor"))
        assertEquals("no-store", request.getHeader("Cache-Control"))
        return Json.decodeFromString(request.body.readUtf8())
    }

    @Test fun voiceConversationContinuesByTapAndForgetsOnExit() {
        val fake = FakeSpeech()
        val board = kitchen.copy(voice_chat = true)
        talking(DisplayPreferences(voice = true, avatar = true), fake, board) {
            val first = "Why does the moon look bigger near the horizon?"
            val answer = "Your eyes compare it to familiar objects like trees and rooftops. " +
                "That makes the moon seem bigger, even though its size in the sky barely changes."
            say(answer, board)
            ui.onNodeWithText("Ask Selene").performClick()
            ui.awaitContent("Listening")
            shot("chat-listening")
            fake.captured.trySend(true)
            ui.awaitContent("Thinking")
            shot("chat-thinking")
            fake.transcript.trySend(first)
            ui.awaitContent("Speaking")
            assertEquals("GET", server.takeRequest().method)
            val sent = question()
            assertEquals(first, sent.question)
            assertTrue(sent.history.isEmpty())
            assertFalse(sent.online)
            assertEquals(board.entities.map { it.entity_id }, sent.selection)
            assertEquals(listOf(answer), fake.replies)
            shot("chat-speaking")
            fake.finished.trySend(Unit)
            ui.awaitContent("Reply")
            ui.onNodeWithText("Reply").assertIsDisplayed().assertHeightIsAtLeast(HavenTokens.Layout.TouchTarget)
            shot("chat-answer")
            say("Try comparing it to your little finger at arm’s length.", board)
            press("Reply")
            ui.awaitContent("Listening")
            fake.captured.trySend(true)
            ui.awaitContent("Thinking")
            fake.transcript.trySend("How can I check that?")
            ui.awaitContent("Speaking")
            val previous = question().history.single()
            assertEquals(first, previous.question)
            assertEquals(answer, previous.answer)
            press("Stop")
            ui.awaitContent("Ask Selene")
            say("Let us start fresh.", board)
            fake.ask("Hello again")
            assertTrue(question().history.isEmpty())
            fake.finished.trySend(Unit)
            ui.awaitContent("Reply")
            server.enqueue(reply(board))
            ui.mainClock.advanceTimeBy(15_500)
            ui.awaitContent("Ask Selene")
            assertFalse(fake.focus)
        }
    }

    @Test @Config(qualifiers = "+night")
    fun voiceConversationHandsFreeUntilSilence() {
        val fake = FakeSpeech()
        val board = requestBoard().copy(voice_chat = true)
        talking(DisplayPreferences(voice = true, onlineAnswers = true, followUp = true, keepListening = true), fake, board) {
            assertEquals(path, server.takeRequest().path)
            ui.onNodeWithText("Ask Selene").performClick()
            ui.awaitContent("Listening")
            for (i in 1..8) {
                say("Here is idea $i.", board)
                fake.captured.trySend(true)
                ui.awaitContent("Thinking")
                fake.transcript.trySend("Give me idea $i")
                ui.awaitContent("Speaking")
                val sent = question()
                assertTrue(sent.online)
                assertEquals((maxOf(1, i - 6) until i).map { "Give me idea $it" }, sent.history.map { it.question })
                fake.finished.trySend(Unit)
                ui.awaitContent("Selene")
                ui.mainClock.advanceTimeBy(900)
                ui.awaitContent("Listening for a follow-up")
            }
            shot("chat-follow")
            fake.captured.trySend(false)
            ui.awaitContent("Ask Selene")
            assertEquals(listOf(false) + List(8) { true }, fake.captures)
            assertFalse(fake.focus)
            assertEquals(9, server.requestCount)
        }
    }

    @Test @Config(qualifiers = "+night")
    fun voiceConversationReviewsNaturalRequestBeforeSendingAnyCommand() {
        val fake = FakeSpeech()
        val lamp = light.copy(area_id = "kitchen", actions = listOf("brightness"))
        val camera = Reading("camera.entry", "Entry", "idle", camera_mode = "snapshot_only")
        val layout = LayoutDocument(listOf(
            Tile(lamp.entity_id, mapOf("1" to Cell(0, 0, 1, 1)), lamp.liveActions),
            Tile(camera.entity_id, mapOf("1" to Cell(0, 1, 1, 2)), listOf("stream"))))
        val board = kitchen.copy(voice_chat = true, entities = listOf(lamp, camera), revision = 8, dashboard = layout)
        val command = lamp.levelCommand(board, 35)!!.copy(expected_area = "kitchen")
        talking(DisplayPreferences(voice = true, avatar = true, followUp = true, keepListening = true), fake, board) {
            say("", board, command)
            fake.ask("Could we make it a little darker in here?")
            assertEquals(path, server.takeRequest().path)
            assertEquals(listOf(lamp.entity_id), question().selection)
            assertEquals(listOf("Check the device and tap to confirm."), fake.replies)
            fake.finished.trySend(Unit)
            ui.awaitContent("Reply")
            ui.mainClock.advanceTimeBy(1_100)
            assertEquals(listOf(false), fake.captures)
            assertEquals(2, server.requestCount)
            shot("chat-review")
            server.enqueue(MockResponse().setBody(Json.encodeToString(
                DisplayResult("confirmed", lamp.copy(brightness = 35, updated = NEW)))))
            ui.onNodeWithText("35%", substring = true).performScrollTo().performClick()
            awaitDisplay { it.progress == RequestProgress(1, 1) }
            val sent = server.takeRequest()
            assertEquals(path, sent.path)
            assertEquals(command, Json.decodeFromString<DisplayCommand>(sent.body.readUtf8()))
        }
    }

    @Test fun voiceConversationRefusesUnknownCommandsAndNeverFallsBackAfterError() {
        val fake = FakeSpeech()
        val board = requestBoard().copy(voice_chat = true)
        talking(DisplayPreferences(voice = true), fake, board) {
            val command = light.command(board)!!.copy(expected_area = "kitchen")
            say("", board, command.copy(entity_id = "light.elsewhere"))
            ui.onNodeWithText("Ask Selene").performClick()
            ui.awaitContent("Listening")
            fake.captured.trySend(true)
            ui.awaitContent("Thinking")
            fake.transcript.trySend("Turn off the lights")
            val failure = app.getString(R.string.selene_chat_failed)
            ui.awaitContent(failure)
            shot("chat-error")
            server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "0"))
            press("Ask again")
            ui.awaitContent("Listening")
            fake.captured.trySend(true)
            ui.awaitContent("Thinking")
            fake.transcript.trySend("Turn off the lights")
            ui.awaitContent(failure)
            assertEquals(3, server.requestCount)
            assertTrue(fake.replies.isEmpty())
            assertEquals(path, server.takeRequest().path)
            repeat(2) { assertTrue(question().history.isEmpty()) }
        }
    }

    @Test fun voiceConversationOwnerOptInsRemainLocal() {
        configure()
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        server.enqueue(reply(sources.copy(voice_chat = true)))
        open {
            ui.awaitContent("Kitchen")
            icon("Owner settings")
            pin()
            ui.awaitContent("Arrange favorites")
            tap("Display and screensaver")
            tap("Allow voice requests")
            ui.onNodeWithText("Allow online lookups").assertIsOff()
            tap("Wait for a tap")
            tap("Keep listening until quiet")
            tap("Allow online lookups")
            ui.onNodeWithText("Selene in this room").performScrollTo()
            shot("chat-options")
            tap("Save and lock")
            ui.awaitContent("Ask Selene")
            val prefs = store.snapshot()!!.preferences
            assertTrue(prefs.onlineAnswers && prefs.followUp && prefs.keepListening)
        }
    }

    @Test fun voiceConversationRejectsLateAnswerAfterRevisionChange() {
        val fake = FakeSpeech()
        val board = requestBoard().copy(voice_chat = true)
        talking(DisplayPreferences(voice = true), fake, board) {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if (request.path == path) return reply(board.copy(revision = 8))
                    gate.await(5, TimeUnit.SECONDS)
                    return MockResponse().setBody(Json.encodeToString(DisplayReply(ID, ASSIGNMENT, 7, "Late answer")))
                }
            }
            press("Ask Selene")
            ui.awaitContent("Listening")
            fake.captured.trySend(true)
            ui.awaitContent("Thinking")
            fake.transcript.trySend("Any ideas for dinner?")
            awaitDisplay { server.requestCount == 2 }
            ui.runOnIdle { display.refresh() }
            awaitDisplay { it.room?.revision == 8L }
            ui.awaitContent("Ask Selene")
            gate.countDown()
            ui.mainClock.advanceTimeBy(800)
            ui.onNodeWithText("Late answer").assertDoesNotExist()
            assertFalse(fake.focus)
            assertTrue(fake.replies.isEmpty())
        }
    }

    private fun FakeSpeech.ask(text: String) {
        ui.onNodeWithText("Ask Selene").performClick()
        ui.awaitContent("Listening")
        assertTrue(captured.trySend(true).isSuccess)
        ui.awaitContent("Thinking")
        assertTrue(transcript.trySend(text).isSuccess)
        ui.awaitContent("Speaking")
    }

    @Test @Config(qualifiers = "+night") fun publishedRequestVoiceRemovalCancelsChoicesAndFollowUp() {
        val fake = FakeSpeech()
        val board = requestBoard()
        talking(DisplayPreferences(voice = true, avatar = true, followUp = true), fake, board) {
            fake.ask("Turn off Lamp")
            ui.awaitContent("Which device do you mean?")
            ui.onNodeWithText("light.counter").assertExists()
            ui.onNodeWithText("light.loft").assertExists()
            ui.runOnIdle { renderScreen("voice-choice", activity, "hc34") }
            assertEquals(listOf("Which device do you mean?"), fake.replies)
            assertEquals(1, server.requestCount)
            server.enqueue(reply(board.copy(revision = 8, entities = emptyList(), dashboard = LayoutDocument(emptyList()))))
            ui.runOnIdle { display.refresh() }
            ui.awaitContent("No tiles selected")
            ui.onNodeWithText("light.loft").assertDoesNotExist()
            assertFalse(fake.focus)
            assertFalse(fake.finished.trySend(Unit).isSuccess)
            ui.mainClock.advanceTimeBy(1200)
            assertEquals(listOf(false), fake.captures)
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun publishedRequestVoiceBulkRequiresConfirmationAndNewerReports() {
        val fake = FakeSpeech()
        val board = requestBoard()
        talking(DisplayPreferences(voice = true, followUp = true), fake, board) {
            fake.ask("Turn off all lights")
            fake.finished.trySend(Unit)
            ui.awaitContent("Selene")
            ui.mainClock.advanceTimeBy(1000)
            assertEquals(listOf(false), fake.captures)
            assertEquals(1, server.requestCount)
            val expected = app.reviewRequest("Turn off all lights", board).commands
            for (row in board.entities.take(3)) {
                val result = DisplayResult("confirmed", row.copy(state = "off", updated = NEW))
                server.enqueue(MockResponse().setBody(Json.encodeToString(result)))
            }
            tap("Turn off selected devices (3)")
            awaitDisplay { it.progress == RequestProgress(3, 3) }
            ui.awaitContent("All 3 changes confirmed.")
            assertFalse(fake.focus)
            assertEquals("GET", server.takeRequest().method)
            for (command in expected) {
                val post = server.takeRequest()
                assertEquals(path, post.path)
                assertEquals("POST", post.method)
                assertEquals(command, Json.decodeFromString<DisplayCommand>(post.body.readUtf8()))
            }
            assertEquals(4, server.requestCount)
        }
    }

    @Test fun publishedRequestTypedAndSpokenUseTheSameRestrictedAction() {
        val fake = FakeSpeech()
        val board = requestBoard()
        talking(DisplayPreferences(voice = true, avatar = true), fake, board) {
            val text = "Turn off Lamp in Loft"
            val confirm = "Turn off · Lamp · Counter lights · Loft"
            fake.ask(text)
            ui.onNodeWithText(confirm).assertExists()
            ui.onNodeWithText("Stop").performClick()
            assertEquals(1, server.requestCount)
            icon("Room request")
            ui.onNode(hasSetTextAction()).performTextInput(text)
            ui.onNodeWithText("light.counter").assertDoesNotExist()
            assertEquals(1, server.requestCount)
            val loft = board.entities[1]
            server.enqueue(MockResponse().setBody(Json.encodeToString(
                DisplayResult("confirmed", loft.copy(state = "off", updated = NEW)))))
            tap(confirm)
            awaitDisplay { it.progress == RequestProgress(1, 1) }
            assertEquals("GET", server.takeRequest().method)
            val post = server.takeRequest()
            assertEquals(path, post.path)
            assertEquals(loft.command(board)!!.copy(expected_area = "loft"),
                Json.decodeFromString<DisplayCommand>(post.body.readUtf8()))
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun publishedRequestFailedReadbackStopsRemainingWrites() {
        setup()
        val board = requestBoard()
        server.enqueue(reply(board))
        server.enqueue(MockResponse().setBody(Json.encodeToString(
            DisplayResult("confirmed", light.copy(state = "off", updated = OLD)))))
        server.enqueue(reply(board))
        open {
            awaitDisplay { it.room == board }
            ui.runOnIdle { display.changeAll(app.reviewRequest("Turn off all lights", board).commands) }
            awaitDisplay { it.progress == RequestProgress(3) && it.pending == null }
            assertEquals(R.string.display_unconfirmed, display.state.notice)
            ui.runOnIdle { display.refresh() }
            awaitDisplay { it.room == board && it.progress == null }
            assertEquals(3, server.requestCount)
            assertEquals(listOf("GET", "POST", "GET"), List(3) { server.takeRequest().method })
        }
    }

    @Test fun publishedRequestStopsOnConflictAndReloadsWithoutReplay() {
        setup()
        val board = requestBoard()
        val commands = app.reviewRequest("Turn off all lights", board).commands
        server.enqueue(reply(board))
        server.enqueue(MockResponse().setBody(Json.encodeToString(
            DisplayResult("confirmed", light.copy(state = "off", updated = NEW)))))
        server.enqueue(MockResponse().setResponseCode(409))
        server.enqueue(reply(board.copy(revision = 8, entities = emptyList(), dashboard = LayoutDocument(emptyList()))))
        open {
            awaitDisplay { it.room == board }
            ui.runOnIdle {
                display.changeAll(commands + commands.last())
                display.changeAll(commands.dropLast(1) + commands.last().copy(expected_area = "wrong"))
                assertNull(display.state.pending)
                display.changeAll(commands)
                display.changeAll(commands)
            }
            awaitDisplay { it.room?.revision == 8L }
            assertEquals(RequestProgress(3, 1), display.state.progress)
            assertEquals(4, server.requestCount)
            assertEquals(listOf("GET", "POST", "POST", "GET"), List(4) { server.takeRequest().method })
            ui.onNodeWithContentDescription("Room request").assertDoesNotExist()
            assertTrue(display.state.favorites.isEmpty())
        }
    }

    @Test fun voiceLightRequestNeedsOneExactTapAndDeviceReport() {
        val fake = FakeSpeech()
        talking(DisplayPreferences(idleMinutes = 1, voice = true, avatar = true), fake) {
            ui.onNodeWithText("Ask Selene").performClick()
            ui.awaitContent("Listening")
            fake.captured.trySend(true)
            ui.awaitContent("Thinking")
            fake.transcript.trySend("Turn off the lights.")
            ui.awaitContent("Tap a light to confirm.")
            shot("review")
            assertEquals(1, server.requestCount)
            server.enqueue(MockResponse().setBody(Json.encodeToString(DisplayResult("confirmed",
                light.copy(state = "off", updated = NEW)))))
            ui.onNodeWithText("light.counter").performClick()
            ui.awaitContent("Device confirmed the change.")
            assertFalse(fake.focus)
            assertEquals(path, server.takeRequest().path)
            val change = server.takeRequest()
            assertEquals("POST", change.method)
            assertEquals(light.command(ASSIGNMENT), Json.decodeFromString<DisplayCommand>(change.body.readUtf8()))
            assertEquals(2, server.requestCount)
        }
    }
}
