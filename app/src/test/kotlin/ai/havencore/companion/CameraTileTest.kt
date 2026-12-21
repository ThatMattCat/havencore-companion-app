package ai.havencore.companion

import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.kiosk.*
import ai.havencore.companion.ui.theme.HavenCoreTheme
import ai.havencore.companion.ui.theme.HavenTokens.Layout.TouchTarget
import android.media.AudioManager
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat
import android.os.Looper
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowMediaCodecList
import org.robolectric.shadows.ShadowDialog
import java.io.IOException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w1120dp-h700dp-land-mdpi")
class CameraTileTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val host = CameraServer()
    private val key = KeyGenerator.getInstance("AES").generateKey()
    private val store by lazy { DisplayStore(folder.root, { key }) }
    private lateinit var controller: DisplayController
    private lateinit var activity: ComponentActivity
    private val videos = mutableListOf<TestVideo>()
    private val playing get() = videos.filter { !it.released }
    private val speech = FakeSpeech()

    private class TestVideo(val index: Int) : CameraDecoder {
        var released = false
        var frozen = false
        var silent = true
        override var hasAudio by mutableStateOf(true)
        override fun setMuted(muted: Boolean) { check(!released); silent = muted }
        lateinit var fail: (IOException) -> Unit
        override val lastFrame get() = SystemClock.elapsedRealtime() - if (frozen) 13_000 else 0
        override fun start(stream: CameraStream, failure: (IOException) -> Unit) { fail = failure }
        @Composable override fun Output(modifier: Modifier) {
            Panorama(modifier.testTag("frame-$index"), MaterialTheme.colorScheme.background, index % 2 == 0, false)
        }
        override fun close() { check(!released && silent); released = true }
    }

    @After fun close() = host.close()

    private fun open(options: DisplayPreferences = consent, dynamic: Boolean = false, media3: Boolean = false,
                     walk: (ActivityController<ComponentActivity>) -> Unit) {
        store.create("123456")
        store.replace(null, host.saved)
        val order = store.layout(host.saved, host.dashboard)
        store.layout(host.saved, host.dashboard, order, options)
        controller = DisplayController(store, host.api, decoder = {
            if (media3) HlsCameraDecoder(it) else TestVideo(videos.size).also(videos::add)
        })
        Robolectric.buildActivity(ComponentActivity::class.java).use { window ->
            activity = window.setup().get()
            activity.setContent {
                HavenCoreTheme(dynamicColor = dynamic) {
                    KioskScreen(controller, app.container.settings, activity.window,
                        speech = { _, _ -> speech }, listen = { speech.detect() })
                }
            }
            ui.awaitContent(if (order.isEmpty()) "No tiles selected" else "Devices")
            walk(window)
        }
        assertTrue(playing.isEmpty())
    }

    private fun waitFor(condition: () -> Boolean) {
        ui.waitUntil(10_000) {
            shadowOf(Looper.getMainLooper()).idle()
            ui.mainClock.advanceTimeBy(32)
            condition()
        }
        ui.waitForIdle()
    }

    private fun shot(name: String) {
        ui.waitForIdle()
        ui.runOnIdle { renderScreen(name, activity, "hc36") }
    }

    private fun icon(title: String) = ui.onNodeWithContentDescription(title).performClick()
    private fun tap(title: String) = ui.onNodeWithText(title).performScrollTo().performClick()
    private fun owner() {
        icon("Owner settings")
        ui.onNode(hasSetTextAction()).performTextReplacement("123456")
        tap("Unlock settings")
        ui.awaitContent("Edit dashboard")
    }

    @Test fun alertAndVoiceInterruptVideoAndOnlyCurrentGrantsResumeAfterOutage() {
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        val manager = UUID.randomUUID().toString()
        val local = consent.copy(voice = true, handsFree = true, followUp = true,
            alerts = true, quietAlerts = false, managementGrant = manager,
            audio = ReceiverOptions(enabled = true, quietNights = false))
        val room = cameraRoom.copy(alerts = true, alert_camera = true, management = manager)
        host.dashboard = room
        val alertId = UUID.randomUUID().toString()
        val alerts = "$displayPath/${room.assignment}/alerts"
        val feed = AtomicReference(emptyList<RoomAlert>())
        val appearance = local.appearance().copy(day_level = 55)
        host.override = { request ->
            when (request.path) {
                "$displayPath/report" -> MockResponse().setBody(Json.encodeToString(
                    DisplayUpdate(room.pairing_id, room.assignment, manager, appearance)))
                alerts -> MockResponse().setBody(Json.encodeToString(
                    AlertFeed(room.pairing_id, room.assignment, feed.get())))
                "$alerts/$alertId/dismiss" -> MockResponse().setBody("""{"dismissed":"$alertId"}""")
                "/api/companion/pairing/receivers/receive" -> MockResponse().setBody("""{"action":"idle"}""")
                else -> null
            }
        }
        open(local) {
            ui.awaitContent("Ready for room audio")
            waitFor { playing.size == 2 && speech.detecting }
            assertEquals(appearance.applyTo(local), controller.state.preferences)
            assertTrue(speech.wake.trySend(Unit).isSuccess)
            ui.awaitContent("Listening")
            assertTrue(playing.isEmpty())
            val now = Instant.now()
            feed.set(listOf(RoomAlert(alertId, AlertKind.Security, "Check gate",
                true, now.toString(), now.plusSeconds(45).toString())))
            ui.mainClock.advanceTimeBy(2_100)
            ui.awaitContent("Check gate")
            assertFalse(speech.focus || speech.detecting)
            assertFalse(speech.captured.trySend(true).isSuccess)
            ui.onNodeWithText("View camera").assertDoesNotExist()
            feed.set(emptyList())
            ui.onNodeWithText("Dismiss").performClick()
            waitFor { playing.size == 2 && speech.detecting && host.requests.any { it.path == "$alerts/$alertId/dismiss" } }

            val normal = host.override
            host.override = { if (it.path == displayPath) MockResponse().setResponseCode(502) else normal(it) }
            icon("Refresh room")
            ui.awaitContent("Room offline")
            assertFalse(speech.detecting)
            assertTrue(playing.isEmpty())
            val openings = host.opened.values.count { it == gate.entity_id }
            // The owner removed and reselected Gate while Yard stayed published.
            host.dashboard = room.copy(revision = room.revision + 2, entities = listOf(
                room.entities.first().copy(stream_since_revision = 1),
                room.entities.last().copy(stream_since_revision = room.revision + 2),
            ))
            host.override = normal
            tap("Retry")
            ui.awaitContent("Ready for room audio")
            waitFor { speech.detecting && playing.size == 1 }
            val expected = appearance.applyTo(local).copy(liveCameras = setOf(yard.entity_id))
            assertEquals(expected, controller.state.preferences)
            assertEquals(expected, DisplayStore(folder.root, { key }).snapshot()!!.preferences)
            ui.onNodeWithText("Off in Owner settings").assertIsDisplayed()
            ui.onNodeWithContentDescription("Pause Courtyard").assertIsDisplayed()
            assertEquals(openings, host.opened.values.count { it == gate.entity_id })
            ui.runOnIdle { renderScreen("recovered", activity, "hc37") }
            assertEquals(listOf(false), speech.captures)
            assertTrue(host.requests.none { it.path!!.endsWith("/frame") ||
                it.path == displayPath && it.method == "POST" })
        }
    }

    @Test fun cameraSoundSuspendsWakeDetectionAndTouchMutesBeforeListening() {
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        open(consent.copy(voice = true, handsFree = true)) {
            waitFor { playing.size == 2 && speech.detecting }
            icon("Unmute Courtyard")
            ui.awaitContent(app.getString(R.string.camera_voice_paused))
            waitFor { !speech.detecting }
            assertFalse(speech.wake.trySend(Unit).isSuccess)
            shot("hands-free-paused")
            icon("Mute Courtyard")
            waitFor { speech.detecting }
            icon("Unmute Courtyard")
            waitFor { !speech.detecting }
            ui.onNodeWithText("Ask Selene").performClick()
            ui.awaitContent("Listening")
            assertTrue(playing.isEmpty() && videos.all { it.silent })
            assertNull(controller.cameraAudio.audible)
        }
    }

    @Test fun twoFeedsSurviveUnrelatedUpdatesExpansionReusesOneAndPauseClearsFrames() {
        val sensor = Reading("sensor.hall", "Hall temperature", "21", unit = "°C")
        val doc = cameraDoc.select(listOf(CatalogEntry(sensor.entity_id, sensor.name, true, emptyList())), true)
        host.dashboard = cameraRoom.copy(entities = cameraRoom.entities + sensor, dashboard = doc)
        open { window ->
            waitFor { playing.size == 2 }
            val original = playing
            ui.onAllNodesWithText("Live · Muted").assertCountEquals(2)
            ui.onNodeWithContentDescription("Pause Courtyard").assertWidthIsAtLeast(TouchTarget).assertHeightIsAtLeast(TouchTarget)
            shot("day")
            assertTrue(app.requestTiles(host.dashboard).all { it.kind != TileKind.Camera })
            val state = controller.state
            assertTrue(app.roomAnswer("Check Courtyard", state).review!!.items.isEmpty())
            assertTrue(app.reviewRequest("Turn on Garden Gate", host.dashboard).commands.isEmpty())
            host.dashboard = host.dashboard.copy(entities = cameraRoom.entities + sensor.copy(state = "24"))
            icon("Refresh room")
            ui.awaitContent("24°C")
            assertEquals(original, playing)
            icon("Unmute Courtyard")
            ui.awaitContent("Live · Unmuted")
            shot("sound")
            icon("Expand Courtyard")
            waitFor { playing.size == 1 }
            assertTrue(playing.single() in original)
            assertEquals(2, host.opened.size)
            ui.runOnIdle { renderView("expanded", ShadowDialog.getLatestDialog().window!!.decorView, "hc36") }
            val yardVideo = playing.single()
            assertFalse(yardVideo.silent)
            ui.onNodeWithContentDescription("Mute Courtyard").assertIsDisplayed()
            icon("Return to dashboard")
            waitFor { playing.size == 2 }
            assertFalse(yardVideo.released)
            assertFalse(yardVideo.silent)
            icon("Pause Courtyard")
            ui.awaitContent("Paused")
            assertTrue(yardVideo.released)
            ui.onNodeWithTag("frame-${yardVideo.index}").assertDoesNotExist()
            ui.onNodeWithText("Readings").performClick()
            ui.waitForIdle()
            assertTrue(playing.isEmpty())
            ui.onNodeWithText("All").performClick()
            ui.awaitContent("Paused")
            icon("Play Courtyard")
            waitFor { playing.size == 2 }
            assertTrue(playing.all { it.silent })
            icon("Start screensaver")
            ui.awaitContent("Touch to return")
            assertTrue(playing.isEmpty())
            ui.onNodeWithText("Touch to return").performTouchInput { click() }
            waitFor { playing.size == 2 }
            window.pause()
            assertTrue(playing.isEmpty())
            window.resume()
            waitFor { playing.size == 2 }
            owner()
            assertTrue(playing.isEmpty())
            shot("consent")
            ui.onNodeWithText(yard.entity_id).assertIsOn().performClick()
            tap("Save and lock")
            ui.awaitContent("Off in Owner settings")
            waitFor { playing.size == 1 }
            assertEquals(setOf(gate.entity_id), store.snapshot()!!.preferences.liveCameras)
        }
        waitFor { host.requests.count { it.method == "DELETE" } == host.opened.size }
        assertTrue(host.requests.all { it.path == displayPath || it.path!!.startsWith(streamPath) })
    }

    @Test fun soundIsExclusiveAndFocusLossRetryAndBackgroundAllReturnToMuted() = open { window ->
        val manager = shadowOf(app.getSystemService(AudioManager::class.java))
        waitFor { playing.size == 2 }
        assertTrue(playing.all { it.silent })
        assertNull(manager.lastAudioFocusRequest)
        ui.onNodeWithContentDescription("Unmute Courtyard")
            .assertWidthIsAtLeast(TouchTarget).assertHeightIsAtLeast(TouchTarget)
        manager.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        icon("Unmute Courtyard")
        ui.awaitContent("Live · Audio busy")
        assertTrue(playing.all { it.silent })
        manager.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        icon("Unmute Courtyard")
        val first = playing.single { !it.silent }
        val previous = manager.lastAudioFocusRequest
        icon("Unmute Garden Gate")
        assertTrue(first.silent)
        assertSame(previous.audioFocusRequest, manager.lastAbandonedAudioFocusRequest)
        assertEquals(1, playing.count { !it.silent })
        val current = manager.lastAudioFocusRequest
        assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, current.durationHint)
        current.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        current.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        ui.waitForIdle()
        assertTrue(playing.all { it.silent })
        icon("Unmute Garden Gate")
        current.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        assertEquals(1, playing.count { !it.silent })
        icon("Mute Garden Gate")
        assertTrue(playing.all { it.silent })
        icon("Unmute Courtyard")
        first.fail(StreamError(502))
        ui.awaitContent("Stream stalled")
        assertTrue(first.released && first.silent)
        icon("Retry Courtyard")
        waitFor { playing.size == 2 }
        assertTrue(playing.all { it.silent })
        icon("Unmute Courtyard")
        window.pause()
        assertNull(controller.cameraAudio.audible)
        window.resume()
        waitFor { playing.size == 2 }
        assertTrue(playing.all { it.silent })
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-port-mdpi", fontScale = 1.5f)
    fun narrowViewRemovesSoundControlsWhenTrackIsLost() {
        host.dashboard = cameraRoom.copy(entities = listOf(
            cameraRoom.entities.first().copy(name = "Courtyard beside the greenhouse"), cameraRoom.entities.last()))
        open(dynamic = true) {
            val title = "Courtyard beside the greenhouse"
            waitFor { ui.onAllNodesWithContentDescription("Unmute $title").fetchSemanticsNodes().isNotEmpty() }
            icon("Unmute $title")
            ui.awaitContent("Live · Unmuted")
            shot("narrow-sound")
            val video = playing.single { !it.silent }
            video.hasAudio = false
            shadowOf(Looper.getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS)
            ui.awaitContent("Live")
            assertTrue(video.silent)
            ui.onNodeWithContentDescription("Mute $title").assertDoesNotExist()
            ui.onNodeWithContentDescription("Unmute $title").assertDoesNotExist()
            shot("video-only")
        }
    }

    @Test @Config(qualifiers = "+night")
    fun interruptedFeedDoesNotTakeDownItsNeighborAndRemovalClearsAccess() = open {
        waitFor { playing.size == 2 }
        shot("night")
        playing.first().frozen = true
        shadowOf(Looper.getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS)
        ui.awaitContent("Stream stalled")
        assertEquals(1, playing.size)
        shot("stalled")
        ui.onNode(hasContentDescription("Retry ", substring = true)).performClick()
        waitFor { playing.size == 2 }
        playing.first().fail(StreamError(403))
        ui.awaitContent("Access lost")
        assertEquals(1, playing.size)
        host.dashboard = cameraRoom.copy(revision = 4, entities = emptyList(), dashboard = LayoutDocument(emptyList()))
        playing.single().fail(StreamError(409))
        waitFor { controller.state.room?.revision == 4L }
        assertTrue(playing.isEmpty())
        assertTrue(store.snapshot()!!.preferences.liveCameras.isEmpty())
        ui.onNodeWithText(yard.name).assertDoesNotExist()
    }

    @Test fun ownerStagesOnlyConfirmedCamerasAndPreviewNeverStreams() {
        host.dashboard = cameraRoom.copy(dashboard = LayoutDocument(emptyList()), entities = emptyList())
        open(DisplayPreferences()) {
            owner()
            tap("Edit dashboard")
            ui.onNodeWithText("Choose devices").performClick()
            ui.awaitContent("Cameras")
            ui.onNodeWithText("Cameras").performClick()
            ui.awaitContent("Front step")
            shot("picker")
            ui.onNodeWithText("Front step").assertIsNotEnabled()
            ui.onNodeWithText("Select all matches").assertDoesNotExist()
            ui.onNodeWithText(yard.name).performClick()
            ui.runOnIdle { renderView("confirm", ShadowDialog.getLatestDialog().window!!.decorView, "hc36") }
            ui.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
            assertTrue(controller.draft!!.document.tiles.isEmpty())
            ui.onNodeWithText(gate.name).performClick()
            ui.onNodeWithText("Add live view").performClick()
            waitFor { controller.draft!!.document.tiles.size == 1 }
            ui.onNodeWithText(gate.name).assertIsOn()
            icon("Choose devices")
            ui.onNodeWithText("Review tiles").performClick()
            ui.onNodeWithText("Preview").performClick()
            ui.awaitContent("Hidden in preview")
            shot("preview")
            ui.onNodeWithText("Back to editor").performClick()
            ui.onNodeWithText("Save").performClick()
            ui.awaitContent("Dashboard saved. Owner settings are still unlocked.")
            shot("saved-unlocked")
            assertTrue(host.opened.isEmpty())
            assertEquals(mapOf(gate.entity_id to listOf("stream")), host.dashboard.dashboard!!.access)
            val publish = host.requests.single { it.path == "$displayPath/dashboard" }
            assertEquals("test", publish.getHeader("X-Display-Editor"))
            assertEquals(1, host.requests.count { it.path == "$displayPath/cameras/select" })
            ui.onNodeWithText(gate.entity_id).assertIsOff().performClick()
            tap("Save")
            ui.awaitContent("Settings saved. You can keep editing or lock the display.")
            assertTrue(playing.isEmpty())
            tap("Edit dashboard")
            ui.onNodeWithText("Choose devices").performClick()
            ui.awaitContent("Cameras")
            assertEquals(2, host.requests.count { it.path == "$displayPath/editor" && it.method == "POST" })
            ui.onNodeWithText("Cancel").performClick()
            waitFor { playing.size == 1 }
            assertNull(controller.draft)
            assertTrue(host.requests.all {
                it.getHeader("X-Setup-Code") == null && "123456" !in it.body.clone().readUtf8() &&
                    it.headers.none { header -> "123456" in header.second }
            })
            assertEquals(listOf(gate.entity_id), host.opened.values.toList())
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-port-mdpi", fontScale = 1.5f)
    fun narrowSnapshotAndLongNameAreExplicitWithoutStartingEitherSource() {
        host.dashboard = cameraRoom.copy(entities = listOf(
            cameraRoom.entities.first().copy(camera_mode = "snapshot_only", name = "Courtyard beside the greenhouse"),
            cameraRoom.entities.last().copy(camera_mode = "unavailable", state = "unavailable")))
        open(dynamic = true) {
            ui.awaitContent("Snapshot only")
            ui.onNodeWithText("Unavailable").performScrollTo()
            shot("narrow")
            assertTrue(host.opened.isEmpty())
        }
    }

    @Test fun closingWhileOpeningReleasesTheLateReceiptWithoutAttachingAPlayer() {
        val ready = CountDownLatch(1)
        host.override = { if (it.path == streamPath) ready.await(5, TimeUnit.SECONDS); null }
        open(DisplayPreferences(liveCameras = setOf(yard.entity_id))) {
            waitFor { host.requests.any { it.path == streamPath } }
            shot("connecting")
            icon("Start screensaver")
            ui.awaitContent("Touch to return")
            ready.countDown()
            waitFor { host.requests.any { it.method == "DELETE" } }
            assertTrue(videos.isEmpty())
        }
    }

    @Test @Config(qualifiers = "en-rUS-w420dp-h880dp-port-mdpi")
    fun scrollStopsHiddenFeedAndReleasesTheOldSurface() {
        val cells = mapOf(yard.entity_id to Cell(0, 0, 2, 2), gate.entity_id to Cell(0, 12, 2, 3))
        host.dashboard = cameraRoom.copy(dashboard = cameraDoc.withGrid(2, cells))
        open {
            waitFor { playing.size == 1 }
            val first = playing.single()
            assertEquals(listOf(yard.entity_id), host.opened.values.toList())
            icon("Pause Courtyard")
            shot("paused")
            icon("Play Courtyard")
            waitFor { playing.size == 1 }
            val second = playing.single()
            ui.onNodeWithContentDescription("Pause Garden Gate").performScrollTo()
            waitFor { host.opened.containsValue(gate.entity_id) && playing.size == 1 }
            assertTrue(first.released && second.released)
            shot("portrait")
        }
    }

    @Test fun expiredSessionDropsThePlayerBeforeRenewalAndRevocationClearsPairing() {
        val short = UUID.randomUUID()
        host.override = { request ->
            if (request.path == streamPath && host.requests.count { it.path == streamPath } == 1) {
                MockResponse().setBody("""{"stream_id":"$short","expires_at":"${Instant.now().plusSeconds(3)}"}""")
            } else null
        }
        open(DisplayPreferences(liveCameras = setOf(yard.entity_id))) {
            waitFor { playing.size == 1 }
            val first = playing.single()
            icon("Unmute Courtyard")
            assertFalse(first.silent)
            shadowOf(Looper.getMainLooper()).idleFor(3100, TimeUnit.MILLISECONDS)
            waitFor { first.released && playing.size == 1 }
            assertTrue(playing.single().silent)
            waitFor { host.requests.any { it.method == "DELETE" && it.path == "$streamPath/$short" } }
            playing.single().fail(StreamError(401))
            waitFor { controller.state.connection == Connection.Revoked }
            assertTrue(playing.isEmpty())
            assertNull(store.pairing())
        }
    }

    @Test fun incompatibleAndSnapshotOnlyResponsesNeverFallBackToStills() {
        host.override = { request ->
            if (request.path == streamPath) {
                val mode = if (yard.entity_id in request.body.clone().readUtf8()) "snapshot_only" else "unsupported"
                MockResponse().setResponseCode(422).setBody("""{"detail":"$mode"}""")
            } else null
        }
        open {
            ui.awaitContent("Snapshot only")
            ui.awaitContent("No compatible live stream")
            assertTrue(videos.isEmpty())
            assertTrue(host.requests.all { it.path == displayPath || it.path == streamPath })
        }
    }

    @Test @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun media3FindsMuxedAacWhileMutedAndOnlyEnablesItOnDemand() {
        val aac = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder()
            .setMediaFormat(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 16000, 1))
            .setProfileLevels(arrayOf(CodecProfileLevel().apply { profile = CodecProfileLevel.AACObjectLC }))
            .build()
        ShadowMediaCodecList.addCodec(MediaCodecInfoBuilder.newBuilder().setName("c2.android.aac.decoder")
            .setCapabilities(aac).setIsSoftwareOnly(true).build())
        MediaCodecUtil.clearDecoderInfoCache()
        try {
            host.stream().use { stream ->
                stream.open()
                val player = ExoPlayer.Builder(app).setUsePlatformDiagnostics(false).build()
                HlsCameraDecoder(player).use { video ->
                    video.start(stream) { throw AssertionError(it) }
                    player.pause()
                    ui.waitUntil(5_000) {
                        shadowOf(Looper.getMainLooper()).idle()
                        video.hasAudio
                    }
                    fun checkMuted(muted: Boolean) {
                        assertEquals(if (muted) 0f else 1f, player.volume)
                        assertEquals(muted, C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)
                    }
                    checkMuted(true)
                    video.setMuted(false)
                    checkMuted(false)
                    video.setMuted(true)
                    checkMuted(true)
                }
            }
        } finally {
            ShadowMediaCodecList.reset()
            MediaCodecUtil.clearDecoderInfoCache()
        }
    }

    @Test fun media3RequestsBothSyntheticHlsSourcesThroughThePairedTransport() = open(media3 = true) {
        waitFor { host.requests.filter { it.path!!.endsWith(".m4s") }.map { it.path!!.substringBeforeLast('/') }.distinct().size == 2 }
        icon("Start screensaver")
        waitFor { host.requests.count { it.method == "DELETE" } == 2 }
        assertTrue(host.requests.all { it.getHeader("Authorization") == "Bearer synthetic" })
    }
}
