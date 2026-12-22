package ai.havencore.companion

import ai.havencore.companion.audio.ClipPlayer
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.kiosk.*
import ai.havencore.companion.ui.theme.HavenCoreTheme
import ai.havencore.companion.ui.theme.HavenTokens
import android.Manifest
import android.app.KeyguardManager
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private fun id() = UUID.randomUUID().toString()
private fun event(kind: AlertKind, text: String, at: Instant = Instant.now(), ttl: Long = 45) =
    RoomAlert(id(), kind, text, kind == AlertKind.Doorbell, at.toString(), at.plusSeconds(ttl).toString())

class AlertPolicyTest {
    private val options = DisplayPreferences(alerts = true)
    private val now = Instant.parse("2026-12-20T07:00:01Z")
    private val ring = event(AlertKind.Doorbell, "Front door", now)

    @Test fun noNightBacklogAndBothEndsOfTheSchedule() {
        assertFalse(options.allowAlerts(22))
        assertTrue(options.allowAlerts(7))
        assertFalse(options.copy(dayStart = 17, nightStart = 4).allowAlerts(16))
        assertTrue(options.copy(dayStart = 17, nightStart = 4).allowAlerts(23))
        assertFalse(ring.eligible(now, ZoneOffset.UTC, DisplayPreferences()))
        assertFalse(DisplayPreferences(alertCamera = true).valid())
        val night = event(AlertKind.Security, "Gate", now.minusSeconds(5))
        assertFalse(night.eligible(now, ZoneOffset.UTC, options))
        assertTrue(night.eligible(now, ZoneOffset.UTC, options.copy(quietAlerts = false)))
        assertFalse(ring.eligible(now, ZoneOffset.ofHours(-1), options))
    }

    @Test fun cameraMessagesHaveTheirOwnOptInAndRespectNightHours() {
        val public = event(AlertKind.Camera, "Camera activity", now).copy(delivery = id())
        assertFalse(public.eligible(now, ZoneOffset.UTC, options.copy(alertCamera = true)))
        val active = DisplayPreferences(cameraAlerts = true)
        assertTrue(public.eligible(now, ZoneOffset.UTC, active))
        assertFalse(ring.eligible(now, ZoneOffset.UTC, active))
        assertFalse(public.eligible(now.plusSeconds(45), ZoneOffset.UTC, active))
        assertFalse(public.eligible(now, ZoneOffset.ofHours(-1), active))
        assertFalse(public.copy(triggered_at = now.minusSeconds(2).toString(),
            expires_at = now.plusSeconds(1).toString()).eligible(now, ZoneOffset.UTC, active))
    }

    @Test fun oldDoorbellPollCannotWakeTwiceOrBypassQuietHours() {
        val source = Reading("automation.entry", "Ring", "on", triggered = now.toString(), alert_source = true)
        val room = Dashboard("tablet", "assignment", "k", "Kitchen", listOf(source))
        val previous = room.copy(entities = listOf(source.copy(triggered = now.minusSeconds(60).toString())))
        val wake = options.copy(doorbell = source.entity_id)
        assertTrue(room.shouldWake(previous, wake.copy(alerts = false), now))
        assertFalse(room.shouldWake(previous, wake, now))
    }

    @Test fun expiryMalformedDataAndPriority() {
        val latest = event(AlertKind.Security, "Side", now.plusSeconds(1))
        val first = event(AlertKind.Security, "Gate", now)
        val reminder = event(AlertKind.Reminder, "Bins", now)
        val invalid = listOf(ring.copy(id = "../camera"), ring.copy(expires_at = "bad"),
            ring.copy(triggered_at = now.plusSeconds(6).toString()), reminder.copy(camera = true),
            ring.copy(expires_at = now.plusSeconds(46).toString()), ring.copy(message = " "),
            ring.copy(message = "bad\ntext"), ring.copy(expires_at = now.plusSeconds(2).toString()))
        val result = (invalid + listOf(reminder, ring, first, latest))
            .prioritized(now.plusSeconds(2), ZoneOffset.UTC, options)
        assertEquals(listOf(latest, first, ring, reminder), result)
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w1120dp-h700dp-land-mdpi")
class RoomAlertsTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val key = KeyGenerator.getInstance("AES").generateKey()
    private val server = MockWebServer()
    private val room = Dashboard(id(), id(), "k", "Kitchen",
        listOf(Reading("sensor.table", "Dining table", "20", unit = "°C")), alerts = true, alert_camera = true)
    private val path = "/api/companion/pairing/display"
    private val feed = "$path/${room.assignment}/alerts"
    private val public = "$path/${room.assignment}/camera-alerts"
    private val optedIn = DisplayPreferences(quietAlerts = false, cameraAlerts = true, publicPreviews = true)
    @Volatile private var publicItems = "[]"
    @Volatile private var publicEnabled = false
    private val prefs = DisplayPreferences(alerts = true, quietAlerts = false, alertCamera = true)
    private val fake = FakeSpeech()
    private var playing = false
    private var starts = 0
    private val clip = object : ClipPlayer {
        override suspend fun prepare(bytes: ByteArray, ended: (Boolean) -> Unit) = Unit
        override fun start(level: Int) { playing = true; starts++ }
        override fun volume(level: Int) = Unit
        override fun release() { playing = false }
    }
    private lateinit var activity: ComponentActivity
    private lateinit var store: DisplayStore
    private val requests = ConcurrentLinkedQueue<RecordedRequest>()
    @Volatile private var appearance: Appearance? = null
    @Volatile private var events = listOf<RoomAlert>()
    @Volatile private var denied = false
    @Volatile private var badFrame = false
    @Volatile private var foreign = false
    @Volatile private var audio = "idle"
    @Volatile private var holdFrames = false
    private val release = CountDownLatch(1)

    @After fun close() {
        release.countDown()
        server.shutdown()
    }

    private fun open(options: DisplayPreferences = prefs, dynamic: Boolean = false, block: () -> Unit) {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val host = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        val assigned = room.copy(management = options.managementGrant,
            camera_alerts = publicEnabled, camera_previews = publicEnabled)
        val jpeg = syntheticDoorway()
        val play = id()
        server.useHttps(host.sslSocketFactory(), false)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                val url = request.path!!
                if (holdFrames && url.endsWith("/frame")) release.await(8, TimeUnit.SECONDS)
                if (denied) return MockResponse().setResponseCode(401)
                return when {
                    url == path -> MockResponse().setBody(Json.encodeToString(assigned))
                    url == "$path/report" -> MockResponse().setBody(Json.encodeToString(
                        DisplayUpdate(room.pairing_id, room.assignment, checkNotNull(assigned.management), appearance)))
                    url == public -> MockResponse().setBody("""{"schema_version":1,
                        "pairing_id":"${if (foreign) id() else room.pairing_id}","assignment":"${room.assignment}",
                        "items":$publicItems}""")
                    url.startsWith(public) && request.method == "DELETE" -> MockResponse().setResponseCode(204)
                    url == feed -> MockResponse().setBody(Json.encodeToString(
                        AlertFeed(room.pairing_id, if (foreign) id() else room.assignment, events)))
                    url.endsWith("/frame") -> if (badFrame) MockResponse().setResponseCode(410) else
                        MockResponse().setHeader("Content-Type", "image/jpeg").setBody(okio.Buffer().write(jpeg))
                    url.endsWith("/dismiss") -> MockResponse().setBody("{}") // Keep stale responses in flight.
                    url.endsWith("/receive") -> MockResponse().setBody(Json.encodeToString(
                        if (audio == "idle") ReceiverAction("idle") else ReceiverAction(audio, play, 25)))
                    url.contains("/fetch?") -> MockResponse().setHeader("Content-Type", "audio/wav").setBody("clip")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        val api = PairingApi(OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager))
        val saved = Pairing(server.url("/").toString().trimEnd('/'), room.pairing_id, "Tablet", "synthetic")
        store = DisplayStore(folder.root, { key })
        store.create("017391")
        store.replace(null, saved)
        store.layout(saved, assigned)
        store.layout(saved, assigned, room.entities.map { it.entity_id }, options)
        val display = DisplayController(store, api)
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        Robolectric.buildActivity(ComponentActivity::class.java).use { hostActivity ->
            activity = hostActivity.setup().get()
            activity.setContent {
                HavenCoreTheme(dynamicColor = dynamic) {
                    KioskScreen(display, app.container.settings, activity.window,
                        speech = { _, _ -> fake }, player = { clip }) { fake.detect() }
                }
            }
            ui.awaitContent("Kitchen")
            block()
        }
        assertTrue(requests.all { it.getHeader("Authorization") == "Bearer synthetic" })
        assertTrue(requests.none { it.path!!.contains("/cameras") || it.path!!.contains("/reminders") })
    }

    private fun tap(text: String) = ui.onNodeWithText(text).assertIsDisplayed().performClick()
    private fun choose(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()
    private fun icon(label: String) = ui.onNodeWithContentDescription(label).performClick()
    private fun shot(name: String) {
        ui.waitForIdle()
        ui.runOnIdle { renderScreen(name, activity, "hc24") }
    }
    private fun waitFor(check: () -> Boolean) {
        ui.waitUntil(8_000) {
            shadowOf(Looper.getMainLooper()).idle()
            check()
        }
        ui.waitForIdle()
    }
    private fun poll(vararg current: RoomAlert) {
        events = current.toList()
        val count = requests.count { it.path == feed }
        ui.mainClock.advanceTimeBy(2_200)
        waitFor { requests.count { it.path == feed } > count }
    }
    private fun frames() = requests.count { it.path!!.endsWith("/frame") }

    private fun cameraEvent(delivery: String, stable: String = id(), preview: Boolean = true, ttl: Long = 45): String {
        val start = Instant.now()
        return """[{"id":"$stable","delivery_id":"$delivery","observed_at":"$start",
            "expires_at":"${start.plusSeconds(ttl)}","message":"Camera activity","preview":$preview}]"""
    }

    @Test fun cameraOptInsRequireOwnerAndNeverInheritDoorbellConsent() {
        publicEnabled = true
        open(prefs) {
            ui.mainClock.advanceTimeBy(2_500)
            assertTrue(requests.none { it.path == public })
            icon("Owner settings")
            ui.onNode(hasSetTextAction()).performTextReplacement("017391")
            choose("Unlock settings")
            ui.awaitContent("Arrange favorites")
            choose("Display and screensaver")
            val enable = "Show camera activity for this room"
            val preview = "Allow public camera snapshots"
            ui.onNodeWithText(enable).performScrollTo().assertIsOff()
            choose(enable)
            ui.onNodeWithText(preview).performScrollTo().assertIsOff()
            choose(preview)
            ui.onNodeWithText("Anyone here can tap to see", substring = true).performScrollTo()
            shot("public-settings")
            choose("Save and lock")
            ui.awaitContent("Dining table")
            val saved = store.snapshot()!!
            assertTrue(saved.preferences.cameraAlerts && saved.preferences.publicPreviews)
            store.layout(saved.pairing, room.copy(camera_alerts = true))
            assertFalse(store.snapshot()!!.preferences.publicPreviews)
            store.layout(saved.pairing, room.copy(assignment = id()))
            assertFalse(store.snapshot()!!.preferences.cameraAlerts)
        }
    }

    @Test @Config(qualifiers = "+night")
    fun cameraPreviewIsSilentTapOnlyAndDoesNotFollowReplacementOrDismissal() {
        publicEnabled = true
        open(optedIn) {
            val stable = id()
            val delivery = id()
            publicItems = cameraEvent(delivery, stable)
            ui.mainClock.advanceTimeBy(2_300)
            ui.awaitContent("Camera activity")
            shot("public-message")
            assertEquals(0, frames())
            tap("View camera")
            ui.awaitContent("Refreshing snapshots · Capture time unknown")
            assertFalse(playing || fake.focus)
            assertEquals("$public/$delivery/frame", requests.first { it.path!!.endsWith("/frame") }.path)
            shot("public-preview")
            val replacement = id()
            publicItems = cameraEvent(replacement, stable, preview = false)
            ui.mainClock.advanceTimeBy(2_300)
            waitFor { ui.onAllNodesWithText("Hide camera").fetchSemanticsNodes().isEmpty() }
            ui.onNodeWithContentDescription("Camera view for Camera activity").assertDoesNotExist()
            ui.onNodeWithText("View camera").assertDoesNotExist()
            tap("Dismiss")
            waitFor { requests.any { it.path == "$public/$replacement" && it.method == "DELETE" } }
            ui.mainClock.advanceTimeBy(2_300)
            ui.onNodeWithText("Camera activity").assertDoesNotExist()
            assertTrue(requests.all { it.path == path || it.path!!.startsWith(public) })
        }
    }

    @Test fun unrelatedTabletPrivateFieldsAndExpiryAreRejected() {
        publicEnabled = true
        open(optedIn.copy(publicPreviews = false), dynamic = true) {
            foreign = true
            publicItems = cameraEvent(id())
            ui.mainClock.advanceTimeBy(2_300)
            ui.awaitContent("Household alerts unavailable. Checking again automatically.")
            ui.onNodeWithText("Camera activity").assertDoesNotExist()
            foreign = false
            publicItems = cameraEvent(id()).replace("{", """{"visit_id":"private",""")
            ui.mainClock.advanceTimeBy(5_300)
            ui.onNodeWithText("Camera activity").assertDoesNotExist()
            publicItems = cameraEvent(id(), ttl = 3)
            ui.mainClock.advanceTimeBy(5_300)
            ui.awaitContent("Camera activity")
            ui.onNodeWithText("View camera").assertDoesNotExist()
            publicItems = "[]"
            ui.mainClock.advanceTimeBy(3_200)
            ui.onNodeWithText("Camera activity").assertDoesNotExist()
            assertEquals(0, frames())
        }
    }

    @Test fun publicPreviewExpiresDuringAnOutstandingRefresh() {
        publicEnabled = true
        open(optedIn, dynamic = true) {
            publicItems = cameraEvent(id(), ttl = 8)
            ui.mainClock.advanceTimeBy(2_300)
            ui.awaitContent("Camera activity")
            tap("View camera")
            ui.awaitContent("Refreshing snapshots · Capture time unknown")
            shot("public-day")
            holdFrames = true
            ui.mainClock.advanceTimeBy(2_300)
            waitFor { frames() >= 2 }
            ui.mainClock.advanceTimeBy(6_500)
            release.countDown()
            ui.waitForIdle()
            ui.onNodeWithContentDescription("Camera view for Camera activity").assertDoesNotExist()
        }
    }

    @Test fun lockCancelsPendingPublicImage() {
        publicEnabled = true
        open(optedIn) {
            holdFrames = true
            publicItems = cameraEvent(id())
            ui.mainClock.advanceTimeBy(2_300)
            ui.awaitContent("Camera activity")
            tap("View camera")
            waitFor { frames() > 0 }
            val lock = shadowOf(app.getSystemService(KeyguardManager::class.java))
            lock.setKeyguardLocked(true)
            ui.mainClock.advanceTimeBy(600)
            release.countDown()
            ui.waitForIdle()
            ui.onNodeWithText("Camera activity").assertDoesNotExist()
            ui.onNodeWithContentDescription("Camera view for Camera activity").assertDoesNotExist()
            lock.setKeyguardLocked(false)
        }
    }

    @Test fun clockWakePriorityDismissAndReturnWithoutReopening() = open {
        icon("Start screensaver")
        ui.awaitContent("Touch to return")
        val dim = activity.window.attributes.screenBrightness
        val bell = event(AlertKind.Doorbell, "Front door")
        val gate = event(AlertKind.Security, "Garden gate opened")
        val bin = event(AlertKind.Reminder, "Take out the recycling")
        poll(bell, bin, gate)
        ui.awaitContent(gate.message)
        assertEquals(dim * 2, activity.window.attributes.screenBrightness)
        ui.onNodeWithText("2 alerts waiting").assertIsDisplayed()
        ui.onNodeWithText("View camera").assertDoesNotExist()
        shot("security")
        tap("Dismiss")
        ui.awaitContent(bell.message)
        assertEquals(0, frames())
        ui.onNodeWithText("1 alert waiting").assertIsDisplayed()
        ui.onNodeWithText("View camera").assertHeightIsAtLeast(HavenTokens.Layout.TouchTarget)
        shot("bell")
        tap("View camera")
        ui.awaitContent("Refreshing snapshots · Capture time unknown")
        shot("camera")
        assertEquals("$feed/${bell.id}/frame", requests.first { it.path!!.endsWith("/frame") }.path)
        ui.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        ui.awaitContent(bin.message)
        ui.onNodeWithContentDescription("Camera view for Front door").assertDoesNotExist()
        shot("reminder")
        tap("Dismiss")
        ui.awaitContent("Touch to return")
        waitFor { requests.count { it.method == "POST" } == 3 }
        poll(bell, bin, gate)
        ui.onNodeWithText("Touch to return").assertIsDisplayed()
        assertEquals(dim, activity.window.attributes.screenBrightness)
    }

    @Test fun pinProtectsBothOptInsAndChangingAssignmentResetsThem() = open(DisplayPreferences()) {
        assertEquals(1, requests.size)
        icon("Owner settings")
        ui.onNode(hasSetTextAction()).performTextReplacement("017391")
        choose("Unlock settings")
        ui.awaitContent("Arrange favorites")
        choose("Display and screensaver")
        choose("Show alerts for this room")
        ui.onNodeWithText("Pause alerts at night").assertIsOn()
        choose("Allow camera previews")
        ui.onNodeWithText("Allow camera previews").assertIsOn()
        ui.onNodeWithText("Anyone here", substring = true).performScrollTo()
        shot("settings")
        choose("Save and lock")
        ui.awaitContent("Dining table")
        val saved = DisplayStore(folder.root, { key }).snapshot()!!
        assertTrue(saved.preferences.alerts && saved.preferences.alertCamera && saved.preferences.quietAlerts)
        store.layout(saved.pairing, room.copy(assignment = id()))
        assertEquals(DisplayPreferences(), store.snapshot()!!.preferences)
    }

    @Test fun expiryWithoutNetworkAndNoCameraOptIn() = open(prefs.copy(alertCamera = false)) {
        val bell = event(AlertKind.Doorbell, "Front door", ttl = 6)
        poll(bell)
        ui.awaitContent(bell.message)
        ui.onNodeWithText("View camera").assertDoesNotExist()
        ui.mainClock.advanceTimeBy(6_100)
        ui.awaitContent("Dining table")
        assertEquals(0, frames())
    }

    @Test fun failClosedOnMismatchedAssignmentAndRevocation() = open {
        val bell = event(AlertKind.Doorbell, "Front door")
        foreign = true
        poll(bell)
        ui.awaitContent("Household alerts unavailable. Checking again automatically.")
        ui.onNodeWithText(bell.message).assertDoesNotExist()
        foreign = false
        ui.mainClock.advanceTimeBy(5_200)
        ui.awaitContent(bell.message)
        tap("View camera")
        ui.awaitContent("Refreshing snapshots · Capture time unknown")
        denied = true
        ui.mainClock.advanceTimeBy(2_200)
        ui.awaitContent("Display access ended")
        ui.onNodeWithText(bell.message).assertDoesNotExist()
        ui.onNodeWithContentDescription("Camera view for Front door").assertDoesNotExist()
        assertNull(store.pairing())
    }

    @Test fun doorbellStopsIncomingPlaybackWhileReminderWaits() =
        open(prefs.copy(audio = ReceiverOptions(true, quietNights = false))) {
            ui.awaitContent("Ready for room audio")
            audio = "fetch"
            ui.mainClock.advanceTimeBy(2_100)
            ui.awaitContent("Loading audio…")
            waitFor { requests.any { it.path!!.contains("/fetch?") } }
            audio = "play"
            ui.mainClock.advanceTimeBy(1_000)
            ui.awaitContent("Playing")
            assertTrue(playing)
            val bin = event(AlertKind.Reminder, "Recycling")
            poll(bin)
            ui.onNodeWithText(bin.message).assertDoesNotExist()
            val bell = event(AlertKind.Doorbell, "Front door")
            poll(bell, bin)
            ui.awaitContent(bell.message)
            assertFalse(playing)
            audio = "idle"
            tap("Dismiss")
            ui.awaitContent(bin.message)
            tap("Dismiss")
            ui.awaitContent("Ready for room audio")
            assertEquals(1, starts)
        }

    @Test @Config(qualifiers = "+night")
    fun doorbellAlongsideSpeechSuppressesFollowUpAndSecurityStopsListening() =
        open(prefs.copy(voice = true, handsFree = true, followUp = true, avatar = true)) {
            tap("Ask Selene")
            ui.awaitContent("Listening")
            fake.captured.trySend(true)
            ui.awaitContent("Thinking")
            fake.transcript.trySend("temperature")
            ui.awaitContent("Speaking")
            val bell = event(AlertKind.Doorbell, "Front door")
            poll(bell)
            ui.awaitContent("Stop reply")
            tap("View camera")
            ui.awaitContent("Refreshing snapshots · Capture time unknown")
            assertTrue(fake.focus)
            shot("reply")
            fake.finished.trySend(Unit)
            ui.waitForIdle()
            ui.mainClock.advanceTimeBy(1_000)
            assertFalse(fake.focus || fake.detecting)
            assertEquals(listOf(false), fake.captures)
            shot("night")
            tap("Dismiss")
            ui.awaitContent("Ask Selene")
            tap("Ask Selene")
            ui.awaitContent("Listening")
            poll(event(AlertKind.Security, "Gate open"))
            ui.awaitContent("Gate open")
            assertFalse(fake.focus || fake.detecting)
            assertFalse(fake.captured.trySend(true).isSuccess)
            tap("Dismiss")
            ui.awaitContent("Ask Selene")
            assertTrue(fake.detecting)
        }

    @Test @Config(qualifiers = "+night")
    fun remoteChangesDuringIdleVoiceAndCameraKeepLocalSessions() {
        val local = prefs.copy(voice = true, handsFree = true, avatar = true, managementGrant = id())
        open(local) {
            fun adjust(level: Int) {
                val change = local.appearance().copy(day_level = level, night_level = level)
                appearance = change
                shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.SECONDS)
                waitFor { store.snapshot()?.preferences == change.applyTo(local) }
            }
            icon("Start screensaver")
            ui.awaitContent("Touch to return")
            adjust(30)
            ui.onNodeWithText("Touch to return").assertIsDisplayed()
            assertTrue(fake.wake.trySend(Unit).isSuccess)
            ui.awaitContent("Listening")
            fake.captured.trySend(true)
            ui.awaitContent("Thinking")
            fake.transcript.trySend("temperature")
            ui.awaitContent("Speaking")
            adjust(35)
            assertTrue(fake.focus)
            ui.onNodeWithText("Speaking").assertIsDisplayed()
            poll(event(AlertKind.Doorbell, "Front door"))
            ui.awaitContent("View camera")
            tap("View camera")
            ui.awaitContent("Refreshing snapshots · Capture time unknown")
            adjust(40)
            ui.onNodeWithText("Stop reply").assertIsDisplayed()
            ui.onNodeWithContentDescription("Camera view for Front door").assertIsDisplayed()
            assertTrue(fake.focus)
            tap("Stop reply")
            tap("Dismiss")
            ui.awaitContent("Ask Selene")
            assertEquals(1, fake.captures.size)
            assertEquals(1, fake.replies.size)
        }
    }

    @Test fun stopReplyKeepsDoorbellAndExpiryClosesCamera() = open(prefs.copy(voice = true, followUp = true)) {
        tap("Ask Selene")
        ui.awaitContent("Listening")
        fake.captured.trySend(true)
        ui.awaitContent("Thinking")
        fake.transcript.trySend("temperature")
        ui.awaitContent("Speaking")
        val bell = event(AlertKind.Doorbell, "Front door", ttl = 8)
        poll(bell)
        ui.awaitContent("Stop reply")
        tap("Stop reply")
        ui.onNodeWithText("Stop reply").assertDoesNotExist()
        assertFalse(fake.focus)
        tap("View camera")
        ui.awaitContent("Refreshing snapshots · Capture time unknown")
        // Leave the old occurrence in the feed, even as the tablet's deadline passes.
        ui.mainClock.advanceTimeBy(8_100)
        ui.awaitContent("Ask Selene")
        ui.onNodeWithContentDescription("Camera view for Front door").assertDoesNotExist()
        assertEquals(listOf(false), fake.captures)
    }

    @Test fun securityReplacesPendingFrameAndRequiresAFreshTapOnReturn() = open {
        val bell = event(AlertKind.Doorbell, "Front door")
        poll(bell)
        ui.awaitContent(bell.message)
        holdFrames = true
        tap("View camera")
        ui.awaitContent("Getting camera view…")
        waitFor { frames() == 1 }
        shot("loading")
        val alert = event(AlertKind.Security, "Gate open")
        poll(alert, bell)
        ui.awaitContent(alert.message)
        release.countDown()
        ui.onNodeWithText("Hide camera").assertDoesNotExist()
        tap("Dismiss")
        ui.awaitContent("View camera")
        ui.onNodeWithContentDescription("Camera view for Front door").assertDoesNotExist()
        assertEquals(1, frames())
    }

    @Test fun newFrameFailureDropsImageAndPauseDropsPreview() = open {
        val bell = event(AlertKind.Doorbell, "Front door")
        poll(bell)
        ui.awaitContent(bell.message)
        tap("View camera")
        ui.awaitContent("Refreshing snapshots · Capture time unknown")
        badFrame = true
        ui.mainClock.advanceTimeBy(2_200)
        ui.awaitContent("Camera unavailable. Check access or try again.")
        ui.onNodeWithContentDescription("Camera view for Front door").assertDoesNotExist()
        // The error banner can appear one composition before the retry control.
        ui.awaitContent("View camera")
        shot("failure")
        badFrame = false
        tap("View camera")
        ui.awaitContent("Refreshing snapshots · Capture time unknown")
        tap("Hide camera")
        ui.onNodeWithContentDescription("Camera view for Front door").assertDoesNotExist()
        tap("View camera")
        ui.awaitContent("Refreshing snapshots · Capture time unknown")
        ui.runOnIdle { (activity.lifecycle as LifecycleRegistry).handleLifecycleEvent(Lifecycle.Event.ON_PAUSE) }
        ui.waitForIdle()
        val count = frames()
        ui.mainClock.advanceTimeBy(6_000)
        assertEquals(count, frames())
        ui.runOnIdle { (activity.lifecycle as LifecycleRegistry).handleLifecycleEvent(Lifecycle.Event.ON_RESUME) }
        ui.awaitContent("View camera")
        ui.onNodeWithContentDescription("Camera view for Front door").assertDoesNotExist()
        assertEquals(count, frames())
    }

    private fun preview(name: String, dynamic: Boolean = false) = open(dynamic = dynamic) {
        val bell = event(AlertKind.Doorbell, "Side entrance by the garden")
        poll(bell)
        ui.awaitContent(bell.message)
        shot("$name-bell")
        tap("View camera")
        ui.awaitContent("Refreshing snapshots · Capture time unknown")
        ui.onNodeWithContentDescription("Camera view for ${bell.message}").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Dismiss").assertIsDisplayed().assertHeightIsAtLeast(HavenTokens.Layout.TouchTarget)
        shot("$name-camera")
        tap("Dismiss")
        ui.awaitContent("Dining table")
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-port-mdpi")
    fun portrait() = preview("portrait")

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-port-mdpi")
    fun dynamicColor() = preview("dynamic", true)

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-port-night-mdpi", fontScale = 1.3f)
    fun largeText() = preview("narrow")
}
