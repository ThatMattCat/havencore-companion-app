package ai.havencore.companion

import ai.havencore.companion.audio.ClipPlayer
import ai.havencore.companion.audio.RoomReceiver
import ai.havencore.companion.net.HavenJson
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.kiosk.*
import ai.havencore.companion.ui.theme.HavenCoreTheme
import ai.havencore.companion.ui.theme.HavenTokens
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import java.time.ZonedDateTime
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w1120dp-h700dp-land-mdpi")
class RoomAudioTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    private val options = ReceiverOptions(true)
    private val uid = UUID.randomUUID().toString()
    private val pid = UUID.randomUUID().toString()
    private val session = UUID.randomUUID().toString()
    private val assignment = UUID.randomUUID().toString()
    private val fetch = ReceiverAction("fetch", pid, 30)
    private val play = fetch.copy(action = "play")
    private val idle = ReceiverAction("idle")
    private var hour = 10
    private var starts = 0
    private var releases = 0
    private var gain = -1
    private var finish: ((Boolean) -> Unit)? = null
    private val receiver = RoomReceiver(object : ClipPlayer {
        override suspend fun prepare(bytes: ByteArray, ended: (Boolean) -> Unit) {
            assertArrayEquals("sample".toByteArray(), bytes)
            finish = ended
        }
        override fun start(level: Int) { starts++; gain = level }
        override fun release() { releases++ }
        override fun volume(level: Int) { gain = level }
    }) { hour }
    private val reports = mutableListOf<ReceiverBeat>()
    private var action = fetch
    private val transport = object : ReceiverTransport {
        override suspend fun poll(beat: ReceiverBeat): ReceiverAction {
            reports.add(beat)
            return action
        }
        override suspend fun fetch(id: String, session: String): ByteArray {
            assertEquals(pid, id)
            return "sample".toByteArray()
        }
    }

    private fun step(next: ReceiverAction) {
        action = next
        runBlocking { receiver.step(transport, session, assignment, options) }
    }

    @Test fun volumeReadbackAndStopRequireAuthorizedStart() {
        step(fetch)
        assertEquals(0, starts)
        assertEquals(assignment, reports.single().assignment)
        step(play)
        assertEquals("ready", reports.last().state)
        assertEquals(30, gain)
        receiver.setLevel(90)
        assertEquals(30, gain)
        receiver.setLevel(15)
        step(play)
        assertEquals(15, reports.last().volume)
        assertEquals(1, starts)
        step(idle)
        assertFalse(receiver.active)
        step(idle)
        assertEquals("stopped", reports.last().state)
        assertEquals(1, starts)
    }

    @Test fun quietBoundariesAndRevocationDuringDownload() {
        assertTrue(options.quiet(22) && options.quiet(0) && options.quiet(6))
        assertFalse(options.quiet(7) || options.quiet(21) || options.copy(quietNights = false).quiet(0))
        step(fetch)
        hour = 22
        step(idle)
        assertTrue(reports.last().quiet)
        assertEquals("stopped", reports.last().state)
        assertEquals(0, starts)
        hour = 8
        step(fetch)
        step(idle)
        assertEquals(0, starts)
        assertFalse(receiver.active)
    }

    @Test fun stopAndFocusLossDoNotResume() {
        step(fetch)
        receiver.stop()
        step(idle)
        assertEquals(0, starts)
        step(fetch)
        step(play)
        finish!!(false)
        step(idle)
        assertEquals("failed", reports.last().state)
        assertFalse(receiver.active)
        assertEquals(1, starts)
        assertThrows(IllegalStateException::class.java) { step(fetch.copy(volume = 36)) }
        assertThrows(IllegalStateException::class.java) { step(play) }
    }

    @Test fun lostConnectionReleasesPlayback() = runBlocking {
        val lost = CompletableDeferred<Unit>()
        val api = object : ReceiverTransport by transport {
            override suspend fun poll(beat: ReceiverBeat): ReceiverAction = when (beat.state) {
                "idle" -> fetch
                "ready" -> play
                else -> { lost.complete(Unit); throw java.io.IOException() }
            }
        }
        val job = launch { receiver.run(api, null, options) }
        withTimeout(5_000) {
            lost.await()
            while (receiver.active) yield()
        }
        assertEquals(1, starts)
        assertFalse(receiver.active)
        assertTrue(releases > 0)
        assertEquals(R.string.audio_offline, receiver.status)
        job.cancelAndJoin()
    }

    @Test fun httpsPollAndSingleUseFetchBoundToSession() {
        MockWebServer().use { server ->
            val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
            val host = HandshakeCertificates.Builder().heldCertificate(cert).build()
            val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
            server.useHttps(host.sslSocketFactory(), false)
            server.start()
            val api = PairingApi(OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager))
                .roomAudio(Pairing(server.url("/").toString().trimEnd('/'), uid, "Test", "synthetic"))
            val path = "/api/companion/pairing/receivers"
            server.enqueue(MockResponse().setBody(HavenJson.encodeToString(fetch)))
            server.enqueue(MockResponse().setHeader("Content-Type", "audio/wav").setBody("sample"))
            server.enqueue(MockResponse().setResponseCode(401))
            runBlocking {
                receiver.step(api, session, assignment, options)
                assertTrue(runCatching { receiver.step(api, session, assignment, options) }.isFailure)
            }
            assertEquals(0, starts)
            val first = server.takeRequest()
            assertEquals("$path/receive", first.path)
            assertEquals("Bearer synthetic", first.getHeader("Authorization"))
            assertEquals(assignment, HavenJson.decodeFromString<ReceiverBeat>(first.body.readUtf8()).assignment)
            assertEquals("$path/$pid/fetch?session=$session", server.takeRequest().path)
            assertEquals(3, server.requestCount)
        }
    }

    private val lamp = Reading("light.desk", "Desk lamp", "off", "2026-12-20T09:00:00Z", true)
    private val room = Dashboard(uid, assignment, "den", "Den", listOf(lamp,
        lamp.copy(entity_id = "light.floor", name = "Floor lamp"),
        Reading("sensor.air", "Temperature", "21", unit = "°C"),
        Reading("sensor.window", "Humidity", "54", unit = "%"),
        Reading("weather.local", "Forecast", "sunny", current = 18.0, unit = "°C")))
    private val targets = room.entities.mapNotNull { it.requestTarget(room) }

    @Test fun explicitAbsentAndDuplicateRoomNamesDoNotGuess() {
        val other = targets.first().copy(area = "kitchen", room = "Kitchen", id = "light.bench")
        val all = targets + other
        val on = RoomRequest.parse("turn on the lights")!!
        assertEquals(2, on.choices("den", all).size)
        assertEquals(3, on.choices(null, all).size)
        assertEquals(listOf(other), RoomRequest.parse("Turn on lights in Kitchen")!!.choices("den", all))
        assertTrue(RoomRequest.parse("turn on lights in hall")!!.choices("den", all).isEmpty())
        assertEquals(3, on.copy(destination = "Den").choices("den", targets + other.copy(room = "Den")).size)
        assertEquals("21 °C", RoomRequest.parse("what's the temperature?")!!.choices("den", all).single().temperature)
        assertNull(lamp.copy(controllable = false).requestTarget(room))
        assertNull(RoomRequest.parse("turn on the lights and unlock the door"))
    }

    private fun dashboard(name: String) {
        step(fetch)
        step(play)
        val state = DisplayState(Connection.Online, room, room.entities.map { it.entity_id })
        var change: DisplayCommand? = null
        Robolectric.buildActivity(ComponentActivity::class.java).use { window ->
            val activity = window.setup().get()
            activity.setContent {
                HavenCoreTheme {
                    RoomDashboard(state, {}, {}, { change = it },
                        ZonedDateTime.parse("2026-12-20T08:42:00Z"), receiver) {}
                }
            }
            val size = HavenTokens.Layout.TouchTarget
            ui.onNodeWithContentDescription("Stop room audio").assertWidthIsAtLeast(size).assertHeightIsAtLeast(size)
            ui.onNodeWithContentDescription("Lower clip volume").performClick()
            ui.onNodeWithText("25%").assertIsDisplayed()
            ui.runOnIdle { renderScreen(name, activity, "hc21") }
            ui.onNodeWithContentDescription("Stop room audio").performClick()
            ui.onNode((hasContentDescription("Room request") or hasText("Room request")) and hasClickAction()).assertHeightIsAtLeast(size).performClick()
            ui.onNodeWithText("Turn on the lights").performClick()
            ui.onNodeWithText("Which device?").assertExists()
            val root = ui.onNodeWithText("Which device?").fetchSemanticsNode().root as ViewRootForTest
            ui.runOnIdle { renderView("$name-request", root.view, "hc21") }
            assertNull(change)
            ui.onNodeWithText("Turn on · Floor lamp").performScrollTo().performClick()
            assertEquals("light.floor", change!!.entity_id)
            assertEquals(assignment, change!!.assignment)
        }
    }

    @Test fun dayControls() = dashboard("day")
    @Test @Config(qualifiers = "+night") fun nightControls() = dashboard("night")
    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-port-night-mdpi", fontScale = 1.3f)
    fun narrowControls() = dashboard("narrow")

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-port-mdpi")
    fun localOptInAndQuietHours() {
        val pref = mutableStateOf(ReceiverOptions())
        Robolectric.buildActivity(ComponentActivity::class.java).use { window ->
            val activity = window.setup().get()
            activity.setContent {
                HavenCoreTheme(dynamicColor = true) {
                    Surface(Modifier.fillMaxSize()) {
                        Column(Modifier.padding(HavenTokens.Spacing.lg),
                            verticalArrangement = Arrangement.spacedBy(HavenTokens.Spacing.md)) {
                            ReceiverSettings(pref.value) { pref.value = it }
                        }
                    }
                }
            }
            ui.onNodeWithText("Receive room audio").assertIsOff().performClick()
            ui.onNodeWithText("Quiet from 10 PM to 7 AM").assertIsOn()
            ui.runOnIdle { renderScreen("dynamic", activity, "hc21") }
            ui.onNodeWithText("Quiet from 10 PM to 7 AM").performClick()
            assertFalse(pref.value.quietNights)
            ui.onNodeWithText("Receive room audio").performClick()
            assertFalse(pref.value.enabled)
        }
    }
}
