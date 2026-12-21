package ai.havencore.companion

import ai.havencore.companion.data.ServerConfig
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.kiosk.*
import ai.havencore.companion.ui.settings.DisplayManagement
import ai.havencore.companion.ui.settings.PairingCard
import ai.havencore.companion.ui.theme.HavenCoreTheme
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.wakeword.WakeWordAutostart
import android.content.Intent
import android.os.BatteryManager
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import kotlinx.coroutines.awaitCancellation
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h844dp-mdpi")
class DisplayManagementTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val key = KeyGenerator.getInstance("AES").generateKey()
    private val server = MockWebServer()
    private val origin get() = server.url("/").toString().trimEnd('/')
    private lateinit var api: PairingApi
    private lateinit var phone: PairingController
    private lateinit var activity: ComponentActivity
    private val phoneId = UUID.randomUUID().toString()
    private val style = Appearance(5, true, 70, 20)
    private val first = ManagedDisplay(
        "10000000-0000-0000-0000-0000a23da32c", UUID.randomUUID().toString(), UUID.randomUUID().toString(),
        UUID.randomUUID().toString(), "Kitchen", "kitchen", "2026-12-20T10:42:00Z", 84, true, true, style, null,
    )
    private val second = first.copy(label = "Garden room", area_id = "garden", online = false, battery = 31,
        charging = false, last_contact = "2026-12-20T08:16:00Z", pairing_id = "20000000-0000-0000-0000-0000123a741f", grant_id = UUID.randomUUID().toString())
    private val third = first.copy(label = "Hall", area_id = "hall", online = false, battery = null, charging = null,
        last_contact = null, reported = null, pairing_id = "30000000-0000-0000-0000-0000341dd5bb",
        grant_id = UUID.randomUUID().toString())
    private val room = Dashboard(first.pairing_id, first.assignment, first.area_id, first.label, listOf(
        Reading("light.a", "Side lights", "on"), Reading("light.b", "Ceiling", "on")), management = first.grant_id)
    private val path = "/api/companion/pairing/display"
    private val requests = ConcurrentLinkedQueue<RecordedRequest>()
    private val writes get() = requests.filter { it.method == "POST" }
    @Volatile private var inventory = listOf(first, second, third)
    @Volatile private var status = 200
    @Volatile private var postStatus = 202
    @Volatile private var update = DisplayUpdate(first.pairing_id, room.assignment, first.grant_id, null)

    @Before fun setup() {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val host = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        server.useHttps(host.sslSocketFactory(), false)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                if (status != 200) return MockResponse().setResponseCode(status).setBody("private")
                return when (request.path) {
                    path -> MockResponse().setBody(Json.encodeToString(room))
                    "$path/report" -> MockResponse().setBody(Json.encodeToString(update))
                    "${path}s" -> MockResponse().setBody(Json.encodeToString(inventory))
                    "${path}s/${first.pairing_id}" -> {
                        if (postStatus == 202) {
                            val edit = Json.decodeFromString<DisplayEdit>(request.body.clone().readUtf8())
                            inventory = listOf(first.copy(pending = edit.settings), second)
                        }
                        MockResponse().setResponseCode(postStatus).addHeader("Retry-After", "0")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        api = PairingApi(OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager))
        val store = PairingStore(folder.root) { key }
        store.save(Pairing(origin, phoneId, "Personal", "phone"))
        phone = PairingController(store, api)
    }

    @After fun stop() = server.shutdown()

    private fun tap(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()
    private fun render(name: String) {
        ui.waitForIdle()
        ui.runOnIdle { renderScreen(name, activity, "hc25") }
    }

    private fun tick() = shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.SECONDS)
    private fun refresh() = ui.onNodeWithContentDescription("Refresh displays").performClick()

    private fun open(dynamic: Boolean = false, walk: () -> Unit) {
        Robolectric.buildActivity(ComponentActivity::class.java).use { host ->
            activity = host.setup().get()
            ui.waitUntil(5000) { !phone.state.value.busy }
            activity.setContent { HavenCoreTheme(dynamicColor = dynamic) { DisplayManagement(phone, origin, phoneId) {} } }
            walk()
        }
    }

    @Test fun entryFromPairedSettingsAndReturn() {
        Robolectric.buildActivity(ComponentActivity::class.java).use { host ->
            activity = host.setup().get()
            activity.setContent { HavenCoreTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    PairingCard(phone, ServerConfig(origin, "Phone"))
                }
            } }
            ui.awaitContent("Room displays")
            render("entry")
            tap("Room displays")
            ui.awaitContent("Garden room")
            ui.onNodeWithContentDescription("Back").performClick()
            ui.onNodeWithText("Garden room").assertDoesNotExist()
        }
    }

    @Test fun onlyChosenDisplayAndReceiptAfterReport() = open {
        ui.awaitContent("Kitchen")
        render("list")
        tap("Kitchen")
        ui.onNodeWithText("Send to Kitchen").assertIsNotEnabled().assertHeightIsAtLeast(Layout.TouchTarget)
        render("edit")
        tap("Rolling hills")
        ui.onNodeWithText("Plain").performClick()
        render("ready")
        tap("Send to Kitchen")
        ui.awaitContent("Requested settings")
        render("queued")
        val edit = Json.decodeFromString<DisplayEdit>(writes.single().body.readUtf8())
        assertEquals(DisplayEdit(first.assignment, first.grant_id, first.revision, style.copy(hills = false)), edit)
        assertEquals("${path}s/${first.pairing_id}", writes.single().path)
        assertTrue(requests.all { it.getHeader("Authorization") == "Bearer phone" })
        inventory = listOf(first.copy(reported = edit.settings, revision = UUID.randomUUID().toString()))
        refresh()
        ui.awaitContent("Tablet confirmed these settings.")
        ui.onNodeWithText("Send to Kitchen").assertIsNotEnabled()
        status = 401
        refresh()
        ui.awaitContent("Can’t check displays")
        ui.onNodeWithText("Kitchen").assertDoesNotExist()
        ui.onNodeWithText("private").assertDoesNotExist()
        assertEquals(1, writes.size)
    }

    @Test @Config(qualifiers = "+night")
    fun nightStaleAndSetup() = open {
        ui.awaitContent("Kitchen")
        render("night")
        tap("Garden room")
        ui.onNodeWithText("Last reported settings").assertExists()
        ui.onNodeWithText("Send to Garden room").assertDoesNotExist()
        render("stale")
        ui.onNodeWithContentDescription("Back").performClick()
        tap("Hall")
        render("setup")
        ui.onNodeWithText("Send to Hall").assertDoesNotExist()
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h640dp-night-mdpi", fontScale = 1.35f)
    fun narrowLargeTextLongLabel() {
        val name = "Kitchen by the breakfast table and garden doors"
        inventory = listOf(first.copy(label = name, charging = false))
        open {
            ui.awaitContent(name)
            tap(name)
            render("narrow")
            ui.onNodeWithText("Send to $name").performScrollTo().assertIsDisplayed()
            render("narrow-bottom")
        }
    }

    @Test @Config(qualifiers = "en-rUS-w480dp-h940dp-mdpi")
    fun dynamicAndNoReplayOnLostResponse() = open(dynamic = true) {
        ui.awaitContent("Kitchen")
        tap("Kitchen")
        render("dynamic")
        postStatus = 503
        tap("5 min")
        ui.onNodeWithText("15 min").performClick()
        tap("Send to Kitchen")
        ui.awaitContent("Delivery uncertain. Check the reported settings before trying again.")
        refresh()
        ui.waitForIdle()
        assertEquals(1, writes.size)
    }

    @Test @Config(qualifiers = "+night")
    fun rotationPreservesOnlyUnsentChangesForTheSameRevision() {
        Robolectric.buildActivity(ComponentActivity::class.java).use { host ->
            fun show() {
                activity = host.get()
                activity.setContent { HavenCoreTheme { DisplayManagement(phone, origin, phoneId) {} } }
            }
            ui.waitUntil(5000) { !phone.state.value.busy }
            host.setup()
            show()
            ui.awaitContent("Kitchen")
            tap("Kitchen")
            tap("5 min")
            ui.onNodeWithText("30 min").performClick()
            host.recreate()
            show()
            ui.awaitContent("30 min")
            ui.onNodeWithText("Send to Kitchen").assertIsEnabled()
            render("night-edit")
            inventory = listOf(first.copy(revision = UUID.randomUUID().toString(), reported = style.copy(idle_minutes = 1)))
            refresh()
            ui.awaitContent("1 min")
            ui.onNodeWithText("Send to Kitchen").assertIsNotEnabled()
            assertTrue(writes.isEmpty())
        }
    }

    @Test fun recoveryEmptyThenOfflineThenFresh() {
        inventory = emptyList()
        open {
            ui.awaitContent("No displays assigned")
            render("empty")
            status = 503
            refresh()
            ui.awaitContent("Can’t check displays")
            render("offline")
            status = 200
            inventory = listOf(first)
            ui.onNodeWithText("Retry").performClick()
            ui.awaitContent("Kitchen")
            assertTrue(writes.isEmpty())
        }
    }

    private fun newStore() = DisplayStore(folder.root, { key })
    private fun prepare(prefs: DisplayPreferences): DisplayStore {
        val store = newStore()
        store.create("017391")
        val tablet = Pairing(origin, first.pairing_id, "Tablet", "tablet")
        store.replace(null, tablet)
        store.layout(tablet, room)
        store.layout(tablet, room, listOf("light.b"), prefs)
        return store
    }

    @Test @Config(qualifiers = "en-rUS-w1120dp-h700dp-land-mdpi")
    fun localConsentPowerAndRemoteChangesPreserveOptIns() {
        val initial = DisplayPreferences(avatar = true, wakeWord = true, quietAlerts = true, nightStart = 20)
        val store = prepare(initial)
        val display = DisplayController(store, api)
        val change = style.copy(hills = false, day_level = 55, idle_minutes = 1)
        update = update.copy(pending = change)
        Robolectric.buildActivity(ComponentActivity::class.java).use { host ->
            activity = host.setup().get()
            activity.setContent { HavenCoreTheme { KioskScreen(display, app.container.settings, activity.window) } }
            ui.awaitContent("Kitchen")
            assertEquals(initial, store.snapshot()!!.preferences)
            val empty = Json.decodeFromString<DisplayReport>(writes.single().body.readUtf8())
            assertNull(empty.reported)
            assertNull(empty.battery)
            assertNull(empty.charging)
            activity.sendBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED)
                .putExtra(BatteryManager.EXTRA_LEVEL, 81).putExtra(BatteryManager.EXTRA_SCALE, 100)
                .putExtra(BatteryManager.EXTRA_PLUGGED, 1)
                .putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING))
            ui.onNodeWithContentDescription("Owner settings").performClick()
            ui.onNode(hasSetTextAction()).performTextReplacement("017391")
            tap("Unlock settings")
            ui.awaitContent("Display and screensaver")
            tap("Display and screensaver")
            ui.onNodeWithText("Allow remote management").assertIsOff()
            tap("Allow remote management")
            render("consent")
            tap("Save and lock")
            ui.awaitContent("Kitchen")
            waitFor { display.state.preferences.dayLevel == 55 }
            val expected = change.applyTo(initial.copy(managementGrant = first.grant_id))
            assertEquals(expected, newStore().snapshot()!!.preferences)
            assertEquals(listOf("light.b"), display.state.order)
            val power = Json.decodeFromString<DisplayReport>(writes.last().body.readUtf8())
            assertEquals(DisplayReport(first.assignment, first.grant_id, 81, true, style), power)
            assertTrue(requests.all { it.getHeader("Authorization") == "Bearer tablet" })
            activity.sendBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED)
                .putExtra(BatteryManager.EXTRA_LEVEL, 157).putExtra(BatteryManager.EXTRA_SCALE, 200)
                .putExtra(BatteryManager.EXTRA_PLUGGED, 0)
                .putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING))
            ui.waitForIdle()
            update = update.copy(pending = null)
            val count = writes.size
            tick()
            waitFor { writes.size > count }
            val unplugged = Json.decodeFromString<DisplayReport>(writes.last().body.readUtf8())
            assertEquals(DisplayReport(first.assignment, first.grant_id, 78, false, change), unplugged)
        }
    }

    private fun waitFor(done: () -> Boolean) = ui.waitUntil(8000) {
        shadowOf(Looper.getMainLooper()).idle()
        done()
    }

    @Test fun mismatchedResponseLateEditAndRevocation() {
        val prefs = DisplayPreferences(managementGrant = first.grant_id)
        val store = prepare(prefs)
        val tablet = store.pairing()!!
        for (bad in listOf(update.copy(pairing_id = second.pairing_id), update.copy(assignment = phoneId),
            update.copy(grant_id = third.grant_id))) {
            update = bad.copy(pending = style)
            assertTrue(runCatching { runBlocking { api.reportDisplay(tablet, room, prefs, PowerReading()) } }.isFailure)
        }
        val disabled = prefs.copy(managementGrant = null)
        store.layout(tablet, room, emptyList(), disabled)
        assertTrue(runCatching { store.applyRemote(tablet, room, prefs, style.copy(hills = false)) }.isFailure)
        assertEquals(disabled, newStore().snapshot()!!.preferences)
        assertTrue(runCatching { style.copy(day_level = 9) }.isFailure)
        assertTrue(runCatching { style.copy(idle_minutes = 2) }.isFailure)
    }

    @Test fun bootStartupGateSkipsLegacyServiceAndColdLaunchReturnsToLockedRoom() {
        val container = app.container
        val file = ReflectionHelpers.getField<ProtectedFile>(container.display, "file")
        ReflectionHelpers.setField(file, "key", { key })
        container.display.create("017391")
        container.display.replace(null, Pairing(origin, first.pairing_id, "Tablet", "tablet"))
        val cold = DisplayStore(app.noBackupFilesDir, { key })
        assertTrue(cold.active.value)
        val dashboard = DisplayController(cold, api)
        ReflectionHelpers.setField(container, "dashboard\$delegate", lazyOf(dashboard))
        runBlocking {
            container.settings.setWallDisplayEnabled(true)
            try {
                // Both BOOT_COMPLETED and application startup call this hook.
                WakeWordAutostart.maybeStart(app)
                assertNull(shadowOf(app).nextStartedService)
                assertTrue(requests.isEmpty())
            } finally {
                container.settings.setWallDisplayEnabled(false)
            }
        }
        Robolectric.buildActivity(MainActivity::class.java).use { host ->
            activity = host.setup().get()
            ui.awaitContent("Kitchen")
            ui.onNodeWithText("History").assertDoesNotExist()
            ui.onNodeWithContentDescription("Owner settings").performClick()
            ui.awaitContent("Unlock settings")
            ui.onNodeWithText("Switch to Companion").assertDoesNotExist()
        }
    }

    @Test fun coldStartAndNetworkReturnRestartOnlyForegroundListener() {
        val prefs = DisplayPreferences(voice = true, handsFree = true, avatar = true, managementGrant = first.grant_id)
        prepare(prefs)
        val restored = newStore()
        assertTrue(restored.active.value)
        val display = DisplayController(restored, api)
        var active = 0
        var starts = 0
        status = 503
        Robolectric.buildActivity(ComponentActivity::class.java).use { host ->
            activity = host.setup().get()
            activity.setContent { HavenCoreTheme {
                KioskScreen(display, app.container.settings, activity.window) {
                    starts++
                    active++
                    try { awaitCancellation() } finally { active-- }
                }
            } }
            ui.awaitContent("Room offline")
            assertEquals(0, starts)
            status = 200
            tick()
            ui.awaitContent("Kitchen")
            ui.waitForIdle()
            assertEquals(1, active)
            update = update.copy(pending = style.copy(night_level = 15))
            tick()
            waitFor { display.state.preferences.nightLevel == 15 }
            ui.waitForIdle()
            assertEquals(1, starts)
            status = 503
            tick()
            ui.awaitContent("Room offline")
            assertEquals(0, active)
            status = 200
            tick()
            ui.awaitContent("Kitchen")
            ui.waitForIdle()
            assertEquals(1, active)
            host.pause()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(0, active)
            status = 503
            host.resume()
            ui.awaitContent("Room offline")
            assertEquals(2, starts)
            status = 200
            tick()
            ui.awaitContent("Kitchen")
            ui.waitForIdle()
            assertEquals(3, starts)
            status = 401
            tick()
            waitFor { display.state.connection == Connection.Revoked }
            assertNull(restored.snapshot())
            ui.waitForIdle()
            assertEquals(0, active)
        }
    }
}
