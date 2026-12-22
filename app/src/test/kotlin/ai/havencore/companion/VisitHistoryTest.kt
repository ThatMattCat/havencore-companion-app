package ai.havencore.companion

import ai.havencore.companion.net.TodayApi
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.today.prepareVisit
import ai.havencore.companion.ui.today.VisitClip
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.media3.common.Player
import org.robolectric.Robolectric
import android.app.KeyguardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Looper
import android.view.WindowManager
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.Lifecycle
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h840dp-mdpi")
class VisitHistoryTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val settings get() = app.container.settings
    private val lock get() = shadowOf(app.getSystemService(KeyguardManager::class.java))
    private val server = MockWebServer()
    private val url get() = server.url("/").toString().trimEnd('/')
    private val root = "/api/companion/pairing/visits"
    private val requests = ConcurrentLinkedQueue<RecordedRequest>()
    private val paths get() = requests.mapNotNull { it.path }.filter { it.startsWith(root) }
    private fun id(n: Int) = "c482f11a-605b-4e11-b5d0-${n.toString().padStart(12, '0')}"
    private val visit = id(1)
    private val peer = id(2)
    private val cursor = id(3)
    private val member = id(4)
    private val first = id(5)
    private val photo = id(6)
    private val clip = id(7)
    private val start = "2026-12-20T15:20:00+00:00"
    private val last = "2026-12-20T15:20:02Z"
    private val list = "$root?camera=entry&limit=50"
    private val item = "$root/$visit?camera=entry"
    private val linked = "$root/$peer?camera=drive"
    private val imagePath = "$root/$visit/evidence/$photo?camera=entry"
    private val clipPath = "$root/$visit/evidence/$clip?camera=entry"
    private val long = "very_long_synthetic_camera_name_by_the_back_gate"
    private val route = "Open drive via arrival"
    private val title = "Person · Knock · Coverage gap"
    private val access = """{"schema_version":1,"visit_cameras":["entry","drive","$long"],
        "clip_cameras":["entry"],"sound_cameras":["entry"],"people":true}"""
    private val summary = """"camera":"entry","visit_id":"$visit","started_at":"$start","last_at":"$last",
        "labels":["person","knock","coverage"]"""
    private val entry = """{"schema_version":1,"items":[{$summary,"revision":null}],"next":"$cursor"}"""
    private val older = """{"schema_version":1,"items":[{"camera":"entry","visit_id":"$peer",
        "started_at":"$start","last_at":"$last","labels":["animal"]}],"next":null}"""
    private val empty = """{"schema_version":1,"items":[],"next":null}"""
    private val link = """{"route_id":"arrival","travel_ms":3400,"uncertainty_ms":200,
        "departure":{"camera":"entry","visit_id":"$visit","observation_id":"$first","line":"gate","direction":"negative_to_positive"},
        "arrival":{"camera":"drive","visit_id":"$peer","observation_id":"${id(8)}","line":"path","direction":"positive_to_negative"}}"""
    private val other = """{"schema_version":1,"camera":"drive","visit_id":"$peer","started_at":"$start","last_at":"$last",
        "labels":["vehicle"],"links":[$link],"evidence":[],"observations":[{"id":"${id(8)}","member_id":"${id(9)}",
        "observed_at":"$last","kind":"object","label":"vehicle","validity":"current",
        "spatial":[{"kind":"crossing","line":"path","at_ms":13,"direction":"positive_to_negative"}]}]}"""
    private val details = """{"schema_version":1,$summary,"observations":[
        {"id":"$first","member_id":"$member","observed_at":"$start","kind":"object","label":"person","validity":"current",
        "spatial":[{"kind":"crossing","line":"gate","at_ms":11,"direction":"negative_to_positive"}],
        "face":{"outcome":"unmatched","quality":0.83}},
        {"id":"${id(10)}","member_id":"${id(11)}","observed_at":"$last","kind":"sound","label":"knock","score":0.91,"validity":"late"},
        {"id":"${id(12)}","member_id":"${id(13)}","observed_at":"$last","kind":"gap","label":"coverage","validity":"gap"}],
        "links":[$link],"evidence":[
        {"evidence_id":"$clip","member_id":"$member","kind":"clip","start_at":"$start","end_at":"$last","expires_at":"2099-01-01T00:00:00Z"},
        {"evidence_id":"$photo","member_id":"$member","observation_id":"$first","kind":"thumbnail","expires_at":"2099-01-01T00:00:00Z"}]}"""
    private val mp4 by lazy { javaClass.getResourceAsStream("/visit.mp4")!!.use { it.readBytes() } }
    @Volatile private var permissions = access
    @Volatile private var timeline = entry
    @Volatile private var response = details
    @Volatile private var destination = other
    @Volatile private var revoke = 0
    @Volatile private var mediaStatus = 200
    @Volatile private var hold = false
    @Volatile private var stale = false
    private val gate = CountDownLatch(1)
    private lateinit var api: VisitApi

    @Before fun setup() {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val host = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        val client = OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
        val bytes = syntheticDoorway()
        val png = Buffer()
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size).compress(Bitmap.CompressFormat.PNG, 100, png.outputStream())
        server.useHttps(host.sslSocketFactory(), false)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                val path = request.path!!
                if (!path.startsWith(root)) return MockResponse().setResponseCode(404)
                if (revoke != 0) return MockResponse().setResponseCode(revoke)
                if (path == imagePath || path == clipPath) {
                    if (hold) gate.await(15, TimeUnit.SECONDS)
                    return MockResponse().setResponseCode(mediaStatus).addHeader("Location", "$url/leak")
                        .setHeader("Content-Type", if (path == imagePath) "image/png" else "video/mp4")
                        .setBody(if (path == imagePath) png.clone() else Buffer().write(mp4))
                }
                val json = when (path) {
                    "$root/access" -> permissions
                    list -> timeline
                    "$list&after=$cursor" -> if (stale) return MockResponse().setResponseCode(400) else older
                    "$root?camera=drive&limit=50", "$root?camera=$long&limit=50" -> empty
                    item -> response
                    linked -> destination
                    else -> return MockResponse().setResponseCode(404)
                }
                return MockResponse().setBody(json).setHeader("Content-Type", "application/json")
            }
        }
        server.start()
        val key = KeyGenerator.getInstance("AES").generateKey()
        val store = PairingStore(folder.root) { key }
        val saved = Pairing(url, id(99), "Phone", "synthetic")
        store.save(saved)
        val pairing = PairingApi(client)
        api = pairing.visits(saved)
        ReflectionHelpers.setField(app.container, "todayApi", TodayApi(client.build()))
        ReflectionHelpers.setField(app.container, "pairing", PairingController(store, pairing))
        runBlocking {
            settings.update(url, "Phone")
            settings.setDefaultAssistantPromptSeen(true)
            settings.setWallDisplayEnabled(false)
            settings.setDynamicColor(false)
        }
    }

    @After fun close() {
        gate.countDown()
        lock.setKeyguardLocked(false)
        server.shutdown()
        assertTrue(requests.none { it.path == "/leak" || it.path!!.contains("camera-visits") ||
            it.path!!.contains("/pairing/display") || it.path!!.contains("/pairing/detections") })
        assertTrue(requests.filter { it.path!!.startsWith(root) }.all {
            it.method == "GET" && it.requestUrl!!.isHttps && it.getHeader("Authorization") == "Bearer synthetic" &&
                it.getHeader("Cache-Control") == "no-store" && it.getHeader("Range") == null
        })
    }

    private fun await(text: String) {
        try {
            ui.awaitContent(text)
        } catch (e: ComposeTimeoutException) {
            val roots = ui.onAllNodes(isRoot())
            val trees = roots.fetchSemanticsNodes().indices.joinToString { roots[it].printToString() }
            throw AssertionError("Waiting for $text. Requests $paths. $trees", e)
        }
    }
    private fun tap(text: String) {
        await(text)
        ui.onAllNodesWithText(text).onLast().performClick()
        ui.waitForIdle()
    }
    private fun open(walk: ActivityScenario<MainActivity>.() -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val more = (hasText("More") or hasContentDescription("More")) and isSelectable()
            ui.waitUntil(8000) {
                shadowOf(Looper.getMainLooper()).idle()
                ui.onAllNodes(more).fetchSemanticsNodes().isNotEmpty()
            }
            ui.onNode(more).performClick()
            ui.onNode(hasSetTextAction()).performTextReplacement("visits")
            assertTrue(paths.isEmpty())
            tap("Camera visits")
            scenario.walk()
        }
    }
    private fun ActivityScenario<MainActivity>.render(name: String) {
        ui.waitForIdle()
        onActivity { renderScreen(name, it, "visits") }
    }
    private fun sheet(name: String) {
        ui.waitForIdle()
        val node = ui.onNodeWithText("Visit details").fetchSemanticsNode()
        ui.runOnIdle { renderView(name, (node.root as ViewRootForTest).view, "visits") }
    }
    private fun showImage() {
        tap(title)
        tap("View thumbnail")
        await("Close media")
        ui.waitUntil(8000) {
            shadowOf(Looper.getMainLooper()).idle()
            ui.onAllNodesWithContentDescription("View thumbnail").fetchSemanticsNodes().isNotEmpty()
        }
    }
    private fun cleared() {
        ui.onNodeWithContentDescription("View thumbnail").assertDoesNotExist()
        for (text in listOf("View thumbnail", "Visit details", "entry", title, "Close media"))
            ui.onNodeWithText(text).assertDoesNotExist()
    }

    @Test fun pagesAreBoundToTheSelectedCamera() = open {
        await(title)
        render("history")
        onActivity { assertTrue(it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) }
        tap("Older visits")
        await("Animal")
        assertTrue("$list&after=$cursor" in paths)
        tap("Newer visits")
        await(title)
        tap("entry")
        tap("drive")
        await("No visits on this camera")
        render("empty")
        assertTrue("$root?camera=drive&limit=50" in paths)
        assertTrue(paths.none { "/evidence/" in it })
    }

    @Test fun checksLinkAgainAndNeverTransfersIdentity() = open {
        tap(title)
        await(route)
        sheet("detail")
        tap(route)
        await("Vehicle 1")
        assertEquals(listOf(item, item, linked), paths.filter { it == item || it == linked })
        ui.onNodeWithText("Unmatched face").assertDoesNotExist()
        sheet("peer")
    }

    @Test fun linkWithdrawnAtDestinationClearsBothViews() = open {
        tap(title)
        await(route)
        destination = other.replace(link, "")
        tap(route)
        await(app.getString(R.string.visit_missing))
        cleared()
        assertTrue(linked in paths)
        ui.onNodeWithText("Vehicle 1").assertDoesNotExist()
    }

    @Test fun staleLinkCannotOpenPeer() = open {
        tap(title)
        await(route)
        response = details.replace(link, "")
        tap(route)
        await(app.getString(R.string.visit_missing))
        cleared()
        assertFalse(linked in paths)
    }

    @Test @Config(qualifiers = "+night")
    fun withdrawalStopsVisiblePhoto() = open {
        showImage()
        sheet("image")
        assertEquals(1, paths.count { it == imagePath })
        revoke = 403
        ui.mainClock.advanceTimeBy(11_000)
        await(app.getString(R.string.visit_denied))
        cleared()
        render("revoked")
    }

    @Test fun lostClipGrantResetsPageBeforeTransfer() = open {
        tap(title)
        await("Play silent clip")
        permissions = access.replace(""""clip_cameras":["entry"]""", """"clip_cameras":[]""")
        tap("Play silent clip")
        await(app.getString(R.string.visit_changed))
        cleared()
        assertFalse(clipPath in paths)
    }

    @Test fun revokedDuringClipRead() = open {
        mediaStatus = 401
        tap(title)
        tap("Play silent clip")
        await(app.getString(R.string.room_revoked))
        cleared()
    }

    @Test fun staleCursorAndServiceFailureRestartAtAccess() = open {
        stale = true
        tap("Older visits")
        await(app.getString(R.string.visit_changed))
        cleared()
        revoke = 503
        tap("Refresh")
        await(app.getString(R.string.vis_offline))
        cleared()
        revoke = 0
        tap("Refresh")
        await(title)
        assertEquals(1, paths.count { it.contains("after=") })
    }

    @Test fun keyguardBlocksInitialRequestsAndClearsOpenMedia() {
        lock.setKeyguardLocked(true)
        open {
            await(app.getString(R.string.visit_locked))
            assertTrue(paths.isEmpty())
            lock.setKeyguardLocked(false)
            tap("Refresh")
            showImage()
            lock.setKeyguardLocked(true)
            ui.mainClock.advanceTimeBy(600)
            await(app.getString(R.string.visit_locked))
            cleared()
        }
    }

    @Test fun pauseCancelsLateClipAndResumeDoesNotReplay() = open {
        hold = true
        tap(title)
        tap("Play silent clip")
        ui.waitUntil(5000) { shadowOf(Looper.getMainLooper()).idle(); clipPath in paths }
        moveToState(Lifecycle.State.STARTED)
        gate.countDown()
        moveToState(Lifecycle.State.RESUMED)
        await(title)
        ui.onNodeWithText("Visit details").assertDoesNotExist()
        assertEquals(1, paths.count { it == clipPath })
    }

    @Test fun expiredEvidenceIsNeverRequested() = open {
        response = details.replace("2099-", "2001-")
        tap(title)
        tap("Play silent clip")
        await(app.getString(R.string.visit_media_missing))
        assertFalse(clipPath in paths)
        await("Sequence")
    }

    @Test fun localForgetDiscardsVisibleView() = open {
        showImage()
        app.container.pairing.forget()
        await(app.getString(R.string.vis_pair))
        cleared()
    }

    @Test fun switchingToWallDropsVisit() = open {
        showImage()
        runBlocking { settings.setWallDisplayEnabled(true) }
        await("Conversations")
        cleared()
    }

    @Test fun mismatchedOriginNeverContactsPairedHost() {
        runBlocking { settings.update("http://localhost:1", "Other") }
        open {
            await(app.getString(R.string.vis_pair))
            assertTrue(paths.isEmpty())
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.5f)
    fun largeTextAndExpiredPhotoKeepSequenceReadable() = open {
        await(title)
        render("narrow")
        mediaStatus = 404
        tap(title)
        tap("View thumbnail")
        await(app.getString(R.string.visit_media_missing))
        sheet("unavailable")
        val sequence = ui.onAllNodes(hasScrollToIndexAction()).onLast()
        for (name in listOf("Person 1", "Sound · Knock", "Received late", "Coverage gap")) {
            sequence.performScrollToNode(hasText(name))
            ui.onNodeWithText(name).assertIsDisplayed()
        }
        sheet("gap")
    }

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun longCameraDynamicColorAndRotation() {
        runBlocking { settings.setDynamicColor(true) }
        open {
            tap("entry")
            tap(long)
            await("No visits on this camera")
            render("long")
            tap(long)
            tap("entry")
            showImage()
            recreate()
            await(title)
            ui.onNodeWithText("Close media").assertDoesNotExist()
            assertEquals(1, paths.count { it == imagePath })
        }
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun unsupportedClipShowsTextInsteadOfBlankPlayback() = open {
        tap(title)
        tap("Play silent clip")
        await(app.getString(R.string.visit_unsupported))
        sheet("unsupported")
        await("Sequence")
        assertEquals(1, paths.count { it == clipPath })
    }

    @Test fun malformedAndOutOfScopeResponsesFailClosed() = runBlocking {
        val current = api.access()
        suspend fun rejected(block: suspend () -> Unit) {
            assertTrue(runCatching { block() }.isFailure)
        }
        permissions = access.replace("\"schema_version\":1", "\"schema_version\":2")
        rejected { api.access() }
        rejected { api.page(current, "hall", null) }
        rejected { api.page(current, "entry", "../access") }
        rejected { api.detail(current, "entry", "../access") }
        assertEquals(2, paths.size)
        timeline = entry.replace("entry", "drive")
        rejected { api.page(current, "entry", null) }
        timeline = entry
        rejected { api.page(current.copy(sound_cameras = emptyList()), "entry", null) }
        rejected { api.detail(current.copy(people = false), "entry", visit) }
        rejected { api.detail(current.copy(clip_cameras = emptyList()), "entry", visit) }
        rejected { api.detail(current.copy(visit_cameras = listOf("entry")), "entry", visit) }
        val detail = api.detail(current, "entry", visit)
        val file = detail.evidence.first()
        for (status in listOf(206, 302, 416)) {
            mediaStatus = status
            rejected { api.evidence(current, detail, file) }
        }
    }

    @Test @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun simulatedFirstFrameAllowsPauseReplayAndReleasesOnInterruption() {
        val media = VisitMedia.Clip(mp4)
        lateinit var player: ExoPlayer
        lateinit var events: Player.Listener
        var closed = false
        Robolectric.buildActivity(ComponentActivity::class.java).use { window ->
            window.setup().get().setContent {
                VisitClip(media, dismiss = { closed = true }, prepare = { output, data, listener ->
                    assertSame(media, data)
                    player = output
                    events = listener
                    listener.onRenderedFirstFrame()
                }) { fail("Unexpected playback failure") }
            }
            tap("Pause clip")
            assertFalse(player.playWhenReady)
            tap("Resume clip")
            assertTrue(player.playWhenReady)
            ui.runOnIdle { events.onPlaybackStateChanged(Player.STATE_ENDED) }
            tap("Replay clip")
            assertTrue(player.playWhenReady)
            window.pause()
            assertTrue(closed)
            assertTrue(player.isReleased)
        }
    }

    @Test @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun media3ParsesSyntheticRgbClipWithAudioDisabled() {
        val data = runBlocking {
            val grants = api.access()
            val detail = api.detail(grants, "entry", visit)
            api.evidence(grants, detail, detail.evidence.first()) as VisitMedia.Clip
        }
        assertArrayEquals(mp4, data.bytes)
        val player = ExoPlayer.Builder(app).setUsePlatformDiagnostics(false).build()
        try {
            player.prepareVisit(data)
            ui.waitUntil(8000) {
                shadowOf(Looper.getMainLooper()).idle()
                player.currentTracks.groups.isNotEmpty()
            }
            val track = player.currentTracks.groups.single()
            assertEquals(C.TRACK_TYPE_VIDEO, track.type)
            val format = track.getTrackFormat(0)
            assertEquals("video/avc", format.sampleMimeType)
            assertEquals("avc1.F4000B", format.codecs)
            assertEquals(240, format.width)
            assertEquals(128, format.height)
            assertEquals(2000L, player.duration)
            assertEquals(0f, player.volume)
            assertTrue(C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)
        } finally {
            player.release()
        }
    }
}
