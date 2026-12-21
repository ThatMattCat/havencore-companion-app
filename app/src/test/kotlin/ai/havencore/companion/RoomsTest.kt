package ai.havencore.companion

import ai.havencore.companion.net.TodayApi
import ai.havencore.companion.pairing.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h840dp-mdpi")
class RoomsTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val settings get() = app.container.settings
    private val server = MockWebServer()
    private val url get() = server.url("/").toString().trimEnd('/')
    private val pairingId = "c482f11a-605b-4e11-b5d0-06fc90728569"
    private val path = "/api/companion/pairing/home"
    private val requests = ConcurrentLinkedQueue<RecordedRequest>()
    private val posts get() = requests.filter { it.method == "POST" }
    private val gate = CountDownLatch(1)
    @Volatile private var delay = false
    @Volatile private var failure = 0
    @Volatile private var areas = true
    @Volatile private var empty = false
    @Volatile private var long = false
    @Volatile private var outcome = "confirmed"
    @Volatile private var level = 35
    private val lamp get() = if (long) "Reading lamp beside the downstairs window" else "Reading lamp"

    private fun revision(seconds: Int) = Instant.parse("2026-12-20T09:10:00Z").plusSeconds(seconds.toLong()).toString()

    private fun light() = HomeEntity("light.reading", lamp, "on", "den", "Den", revision(level),
        "2026-12-20T09:10:00Z", controllable = true, power_control = true, dimmable = true, brightness_pct = level)

    private fun inventory(): String {
        val rows = listOf(light(),
            HomeEntity("fan.ceiling", "Ceiling fan", "off", "den", "Den", "v1", controllable = true, power_control = true, speed_control = true, speed_count = 3),
            HomeEntity("switch.outlet", "Desk outlet", "unavailable", "den", "Den", "v1", controllable = true),
            HomeEntity("climate.thermostat", "Thermostat", "heat_cool", "den", "Den"),
            HomeEntity("sensor.air", "Air temperature", "21", "kit", "Kitchen", unit = "°C"),
            HomeEntity("light.rack", "Shelf light", "off", "kit", "Kitchen", "v1"),
            HomeEntity("switch.plug", "Wall socket", "unknown", "kit", "Kitchen"),
            HomeEntity("scene.movie", "Movie night", "unknown"),
            HomeEntity("automation.quiet", "Quiet hours", "off"))
        val entities = when {
            empty -> emptyList()
            !areas -> rows.map { it.copy(area_id = null, area = null) }
            else -> rows
        }
        return Json.encodeToString(RoomInventory.serializer(), RoomInventory(areas, entities, "den".takeIf { areas }))
    }

    @Before fun setup() {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val host = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        val client = OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
        val key = KeyGenerator.getInstance("AES").generateKey()
        server.useHttps(host.sslSocketFactory(), false)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                if (request.path == "/api/ha/entities/summary") return MockResponse().setBody(
                    """{"domains":[{"domain":"light","active":1,"total":2}]}""")
                if (request.path != path) return MockResponse().setResponseCode(404)
                if (request.getHeader("Authorization") != "Bearer synthetic") return MockResponse().setResponseCode(401)
                if (delay) gate.await(15, TimeUnit.SECONDS)
                if (failure != 0) return MockResponse().setResponseCode(failure)
                    .addHeader("Retry-After", "0").addHeader("Location", "$url/leak")
                if (request.method == "GET") return MockResponse().setBody(inventory())
                return MockResponse().setBody(Json.encodeToString(HomeResult.serializer(), HomeResult(outcome, light())))
            }
        }
        server.start()
        val store = PairingStore(folder.root) { key }
        store.save(Pairing(url, pairingId, "Phone", "synthetic"))
        ReflectionHelpers.setField(app.container, "todayApi", TodayApi(client.build()))
        ReflectionHelpers.setField(app.container, "pairing", PairingController(store, PairingApi(client)))
        runBlocking {
            settings.update(url, "Phone")
            settings.setDefaultAssistantPromptSeen(true)
            settings.setWallDisplayEnabled(false)
            settings.setDynamicColor(false)
        }
    }

    @After fun close() {
        gate.countDown()
        server.shutdown()
        assertTrue(requests.none { it.path != path && it.path != "/api/companion/pairing/memory/count" &&
            it.path != "/api/companion/pairing/automations" && it.getHeader("Authorization") != null })
        assertTrue(requests.none { it.path == "/leak" })
    }

    private fun tap(text: String) = ui.onNodeWithText(text).performClick()
    private fun icon(text: String) = ui.onNodeWithContentDescription(text).performClick()
    private fun await(text: String) = ui.awaitContent(text)
    private fun find(text: String) = ui.onNode(hasSetTextAction()).performTextReplacement(text)
    private fun tab(title: String) = ui.onNode(hasText(title) and isSelectable()).performClick()
    private fun ActivityScenario<MainActivity>.render(name: String) {
        ui.waitForIdle()
        onActivity { renderScreen(name, it, "hc12") }
        Snapshot.sendApplyNotifications()
    }

    private fun sheet(name: String, title: String = "Reported state") {
        val root = ui.onNodeWithText(title).fetchSemanticsNode().root as androidx.compose.ui.platform.ViewRootForTest
        ui.runOnIdle { renderView(name, root.view, "hc12") }
    }

    private fun open(block: ActivityScenario<MainActivity>.() -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Devices")
            tab("Devices")
            it.block()
        }
    }

    @Test fun requestUsesPairedRoomUnlessUserSpecifiesAnotherRoom() = open {
        await(lamp)
        icon("Room request")
        tap("What’s the temperature?")
        await(app.getString(R.string.request_none))
        ui.onNode(hasSetTextAction() and hasText("What’s the temperature?"))
            .performTextReplacement("What is the temperature in Kitchen?")
        await("Kitchen · Air temperature")
        sheet("request", "Kitchen · Air temperature")
        assertTrue(posts.isEmpty())
        icon("Clear request")
        tap("Turn off the lights")
        await("Turn off · Reading lamp")
        assertTrue(posts.isEmpty())
        tap("Turn off · Reading lamp")
        ui.waitUntil(5000) { posts.isNotEmpty() }
        assertEquals(HomeCommand("light.reading", revision(35), "off", expected_area = "den", local_room = true),
            Json.decodeFromString<HomeCommand>(posts.single().body.readUtf8()))
    }

    @Test fun roomFilterFavoriteAndConfirmedBrightness() = open {
        await(lamp)
        render("light")
        tap("Rooms")
        await("Filter by room")
        sheet("rooms", "Filter by room")
        ui.onAllNodesWithText("Den").onLast().performClick()
        ui.onNodeWithText("Kitchen").assertDoesNotExist()
        icon("Add Reading lamp to favorites")
        tap("Favorites")
        await(lamp)
        ui.onNodeWithText("Desk outlet").assertDoesNotExist()
        assertEquals(setOf("light.reading"), runBlocking { settings.favorites(pairingId).first() })
        assertTrue(runBlocking { settings.favorites("different").first() }.isEmpty())
        find("reading")
        recreate()
        await(lamp)
        ui.onNodeWithText("reading").assert(hasSetTextAction())
        ui.onNodeWithContentDescription("Remove Reading lamp from favorites").assertExists()
        tap(lamp)
        await("Brightness")
        ui.onNodeWithContentDescription("Brightness").performSemanticsAction(SemanticsActions.SetProgress) { it(60f) }
        await("Set to 60%")
        assertTrue(posts.isEmpty())
        sheet("adjust")
        delay = true
        level = 60
        tap("Set to 60%")
        await("Checking the change to Reading lamp…")
        ui.onNodeWithText("Turn off").assertIsNotEnabled()
        sheet("pending")
        recreate()
        await("Checking the change to Reading lamp…")
        gate.countDown()
        await("Confirmed · Reading lamp · On · 60%")
        sheet("confirmed")
        assertEquals(HomeCommand("light.reading", revision(35), "on", brightness_pct = 60),
            Json.decodeFromString<HomeCommand>(posts.single().body.readUtf8()))
        icon("Close")
        await("Lights · On · 60%")
        icon("Remove Reading lamp from favorites")
        await("No favorites yet")
        render("favorites")
    }

    @Test @Config(qualifiers = "+night")
    fun darkTypesAndReportedMismatch() = open {
        await(lamp)
        render("dark")
        tap("Types")
        await("Filter by type")
        sheet("types", "Filter by type")
        tap("Lights")
        await("Shelf light")
        ui.onNodeWithText("Desk outlet").assertDoesNotExist()
        tap("Shelf light")
        await("View only")
        ui.onNodeWithText("Turn on").assertDoesNotExist()
        icon("Close")
        tap(lamp)
        await("Brightness")
        sheet("dark-control")
        level = 25
        tap("Turn off")
        await("Change not confirmed. Reading lamp reports On · 25%.")
        sheet("mismatch")
        outcome = "changed"
        tap("Turn off")
        await(app.getString(R.string.room_changed, lamp))
        assertEquals(2, posts.size)
    }

    @Test fun failedWriteOnlyRetriesReadAndRevocationHidesState() = open {
        await(lamp)
        tap(lamp)
        await("Turn off")
        failure = 503
        tap("Turn off")
        await("Refresh")
        sheet("uncertain")
        ui.onNodeWithText("Turn off").assertIsNotEnabled()
        failure = 0
        tap("Refresh")
        await("Turn off")
        ui.waitUntil(5000) { ui.onAllNodes(hasText("Turn off") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, posts.size)
        failure = 403
        tap("Turn off")
        await(app.getString(R.string.room_denied))
        ui.onNodeWithText(lamp).assertDoesNotExist()
        render("denied")
        failure = 401
        tap("Retry")
        await(app.getString(R.string.room_revoked))
        assertEquals(2, posts.size)
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.3f)
    fun narrowLongLabelsAndUnavailable() {
        long = true
        open {
            await(lamp)
            render("narrow")
            tap(lamp)
            await("Brightness")
            sheet("large-text")
            icon("Close")
            find("outlet")
            tap("Desk outlet")
            await("Unavailable")
            ui.onNodeWithText("Turn on").assertDoesNotExist()
            sheet("unavailable")
            icon("Close")
            find("heat_cool")
            await("No matches")
            find("thermostat")
            await("Climate · heat_cool")
            assertTrue(posts.isEmpty())
        }
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun tabletAndPartialInventory() = open {
        await(lamp)
        render("tablet")
        find("kit")
        await("Sensors · 21 °C")
        await("Switches · Unknown")
        find("automation.")
        tap("Quiet hours")
        await("Never triggered")
        icon("Close")
        find("scene.")
        tap("Movie night")
        await("View only")
        icon("Close")
        find("")
        areas = false
        icon("Refresh")
        await(app.getString(R.string.room_partial))
        ui.onNodeWithText("Rooms").assertDoesNotExist()
        render("partial")
        empty = true
        areas = true
        icon("Refresh")
        await("No entities reported")
        render("empty")
        assertTrue(posts.isEmpty())
    }

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun offlineRecoveryAndFanCancel() {
        runBlocking { settings.setDynamicColor(true) }
        open {
            await(lamp)
            render("dynamic")
            tap("Ceiling fan")
            await("Fan speed")
            await("Turn on at 66%")
            sheet("fan")
            icon("Close")
            failure = 502
            icon("Refresh")
            await("Refresh")
            render("stale")
            tap(lamp)
            await("Turn off")
            ui.onNodeWithText("Turn off").assertIsNotEnabled()
            failure = 0
            ui.onAllNodesWithText("Refresh").onLast().performClick()
            await("Turn off")
            ui.waitUntil(5000) { ui.onAllNodes(hasText("Turn off") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            assertTrue(posts.isEmpty())
        }
    }

    @Test fun evidenceMustBeNewAndMatchTheTargetAndLevel() {
        val command = HomeCommand("light.reading", revision(10), "on", brightness_pct = 35)
        assertTrue(command.confirmedBy(HomeResult("confirmed", light())))
        for (invalid in listOf(light().copy(updated = revision(5)), light().copy(updated = revision(10)),
            light().copy(entity_id = "light.rack"), light().copy(state = "off"),
            light().copy(brightness_pct = 34), light().copy(brightness_pct = null))) {
            assertFalse(command.confirmedBy(HomeResult("confirmed", invalid)))
        }
        assertFalse(command.confirmedBy(HomeResult("unconfirmed", light())))
    }

    @Test fun pairedWallDisplayNeverFetchesRooms() {
        runBlocking { settings.setWallDisplayEnabled(true) }
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Conversations")
            ui.onNodeWithText("Devices").assertDoesNotExist()
            assertTrue(requests.none { it.path == path })
        }
    }

    @Test fun noRoomRequestAtDifferentOrigin() {
        runBlocking { settings.update("http://localhost:1", "Other") }
        open {
            await(app.getString(R.string.room_origin))
            assertTrue(requests.none { it.path == path })
        }
    }

    @Test fun unconfiguredAndRedirect() {
        failure = 503
        open {
            await(app.getString(R.string.room_config))
            failure = 302
            tap("Retry")
            await(app.getString(R.string.room_offline))
            failure = 0
            tap("Retry")
            await(lamp)
        }
    }
}
