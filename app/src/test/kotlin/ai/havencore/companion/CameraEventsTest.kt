package ai.havencore.companion

import ai.havencore.companion.net.TodayApi
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.today.EventPlayer
import ai.havencore.companion.ui.today.EventStillColor
import ai.havencore.companion.ui.today.EventSubjectColors
import ai.havencore.companion.ui.today.EventPlayers
import ai.havencore.companion.ui.today.EventZoom
import android.app.KeyguardManager
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.IntSize
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.KeyGenerator
import kotlin.math.abs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import okio.GzipSink
import okio.buffer
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/** Hand-written events on two invented cameras. The pictures are the drawn doorway from
 * VisitorsTest and no video is generated: the screen plays through a stand-in player, and
 * the clip reader is checked against plain numbered bytes. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h840dp-mdpi")
class CameraEventsTest {
    private class Stand(val clip: EventClip, val start: Long, play: Boolean, val failure: (EventError) -> Unit) : EventPlayer {
        override var ready by mutableStateOf(true)
        override var buffering by mutableStateOf(false)
        override var playing by mutableStateOf(play)
        override var ended by mutableStateOf(false)
        override var duration by mutableStateOf(31_000L)
        override var ratio by mutableStateOf(32f / 9)
        override var position = start
        var closed = false
        override fun play() { playing = true }
        override fun pause() { playing = false }
        override fun seek(position: Long) { this.position = position }
        @Composable override fun Output(zoom: EventZoom, modifier: Modifier) = Box(modifier.testTag("picture"))
        override fun close() {
            closed = true
            clip.close()
        }
    }

    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val settings get() = app.container.settings
    private val server = MockWebServer()
    private val url get() = server.url("/").toString().trimEnd('/')
    private val root = "/api/companion/pairing"
    private val events = "$root/camera-events"
    private val walk = "20261220-101500-porch"
    private val cat = "20261220-094200-yard"
    private val quiet = "20261220-081000-porch"
    private val away = "20261219-230000-porch"
    private val older = "20261219-120000-yard"
    private val requests = ConcurrentLinkedQueue<RecordedRequest>()
    private val private get() = requests.filter { it.path!!.startsWith(events) }
    private val players = CopyOnWriteArrayList<Stand>()
    private val numbered = ByteArray(4096) { (it % 251).toByte() }
    private lateinit var client: OkHttpClient.Builder
    private lateinit var store: PairingStore
    @Volatile private var status = 0
    @Volatile private var problem = ""
    @Volatile private var failing: (String) -> Boolean = { true }
    @Volatile private var html = false
    @Volatile private var wholeClip = false
    /** How the server answers for the overlay of the walk: drawn, missing, html, broken, garbage, wrong, large or changed. */
    @Volatile private var overlayReply = "drawn"

    private fun row(id: String, more: String) = """{"id":"$id","camera":"${id.drop(16)}",
        "started_at":"${id.substring(0, 4)}-${id.substring(4, 6)}-${id.substring(6, 8)}T${id.substring(9, 11)}:${id.substring(11, 13)}:00.250000+00:00",
        "duration_ms":31000,"state":"analysed","labels":{},"names":[],"tags":[],"verdict":null,
        "has_video":true,"available":true,"quiet":false,$more}"""
    private val verdict = """{"level":"notable","reason":"Someone walked up to the door and waited.","by":"model",
        "at":"2026-12-20T10:16:10+00:00","pictures":true,"seen":"A person in a blue coat at the door."}"""
    private val rows = mapOf(
        walk to row(walk, """"labels":{"person":1,"vehicle":1},"names":["Taylor"],"tags":["at_door","on_property"],"verdict":$verdict"""),
        cat to row(cat, """"labels":{"animal":1},"verdict":{"level":"none","reason":"A cat crossed the yard.","by":"rule","at":null,"pictures":false,"seen":null}"""),
        quiet to row(quiet, """"state":"empty","has_video":false,"quiet":true"""),
        away to row(away, """"labels":{"person":1},"available":false"""),
        older to row(older, """"labels":{"vehicle":1}"""),
    )
    private val report = """{"id":"$walk","camera":"porch","camera_name":"Porch","started_at":"2026-12-20T10:15:00.250000+00:00",
        "duration_ms":31000,"state":"analysed","labels":{"person":1,"vehicle":1},"names":["Taylor"],"verdict":$verdict,
        "has_video":true,"stored":"local","video":{"width":3840,"height":1080,"bytes":4096},"subjects":[
        {"id":"s1","label":"person","type":"person","species":null,"name":"Taylor","carried":null,
         "continues_from":{"event":"20261220-101200-porch","gap_ms":42000},"continues_in":null,"confidence":0.91,
         "face_result":"recognised","face_frames":12,"faces":["s1a"],"static":false,"ignored":false,
         "start_ms":4000,"end_ms":21000,"seen_ms":17000,"pieces":2,
         "summary":"walked from the street to the door and stayed 9 s","tags":["at_door"],
         "joins":["Same clothing and a 2 s gap."]},
        {"id":"s2","label":"vehicle","type":"car","species":null,"name":null,"carried":null,"continues_from":null,
         "continues_in":null,"confidence":null,"face_result":null,"face_frames":null,"faces":[],"static":true,
         "ignored":false,"start_ms":0,"end_ms":31000,"seen_ms":31000,"pieces":1,
         "summary":"parked on the driveway the whole time","tags":["on_driveway"],"joins":[]}]}"""
    // The walker crosses in two joined pieces while a parked car stays put. Times are clip milliseconds.
    private val walkPaths = """{"id":"s1","order":0,"static":false,"start_ms":4000,"end_ms":21000,"box":null,"pieces":[
        {"gap":null,"points":[[4000,0.1,0.3,0.2,0.8],[8000,0.3,0.3,0.4,0.8]]},
        {"gap":"joined","points":[[10000,0.5,0.3,0.6,0.8],[21000,0.7,0.3,0.8,0.8]]}]},
        {"id":"s2","order":1,"static":true,"start_ms":0,"end_ms":31000,"box":[0.85,0.4,0.95,0.7],"pieces":[]}"""
    private val walkZones = """"areas":[{"name":"Yard","kind":"property","points":[[0.05,0.6],[0.95,0.6],[0.95,0.98],[0.05,0.98]]}],
        "lines":[{"name":"Kerb","inside":"right","points":[[0.0,0.15],[1.0,0.2]]}]"""
    private fun overlay(state: String = "ready", paths: String = walkPaths, zones: String = """"state":"current",$walkZones""") =
        """{"id":"$walk","camera":"porch","state":"$state","subjects":[$paths],"zones":{$zones}}"""
    private val catReport = """{"id":"$cat","camera":"yard","camera_name":"Yard","started_at":"2026-12-20T09:42:00+00:00",
        "duration_ms":8000,"state":"analysed","labels":{"animal":1},"names":[],
        "verdict":{"level":"none","reason":"A cat crossed the yard.","by":"rule","at":null,"pictures":false,"seen":null},
        "has_video":true,"stored":"share","video":{"width":3840,"height":1440,"bytes":4096},"subjects":[
        {"id":"a1","label":"animal","type":"dog","species":{"name":"cat","sure":"medium"},"name":null,"carried":null,
         "continues_from":null,"continues_in":null,"confidence":null,"face_result":null,"face_frames":null,"faces":[],
         "static":false,"ignored":false,"start_ms":1000,"end_ms":7000,"seen_ms":6000,"pieces":1,
         "summary":"crossed the yard","tags":[],"joins":[]}]}"""
    private val quietReport = """{"id":"$quiet","camera":"porch","camera_name":"Porch","started_at":"2026-12-20T08:10:00+00:00",
        "duration_ms":0,"state":"empty","labels":{},"names":[],"verdict":null,"has_video":false,"stored":"local",
        "video":null,"subjects":[]}"""

    private fun list(path: String): String {
        val query = requireNotNull(server.url(path).queryParameterNames.let { server.url(path) })
        val camera = query.queryParameter("camera")
        val level = query.queryParameter("level")
        val before = query.queryParameter("before")
        val found = rows.keys.filter { id ->
            (camera == null || id.endsWith("-$camera")) && (before == null || id < before) &&
                (query.queryParameter("quiet") == "true" || id != quiet) &&
                (level == null || (level == "notable") == (id == walk) && (level == "none") == (id == cat))
        }
        // Pages of three, so the list has to ask for older events.
        val page = found.take(3)
        val next = if (found.size > page.size) "\"${page.last()}\"" else "null"
        return """{"events":[${page.joinToString { rows.getValue(it) }}],
            "cameras":[{"id":"porch","name":"Porch"},{"id":"yard","name":"Yard"}],"next":$next,"truncated":false}"""
    }

    @Before fun setup() {
        val jpeg = syntheticDoorway()
        val face = syntheticDoorway(faceOnly = true)
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val host = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        client = OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
        val key = KeyGenerator.getInstance("AES").generateKey()
        server.useHttps(host.sslSocketFactory(), false)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                val path = request.path!!
                if (!path.startsWith(events)) return MockResponse().setResponseCode(404)
                if (request.getHeader("Authorization") != "Bearer synthetic") return MockResponse().setResponseCode(401)
                    .setHeader("Content-Type", "application/json").setBody("""{"detail":"Invalid or missing credential"}""")
                if (html) return MockResponse().setHeader("Content-Type", "text/html").setBody("<html>dashboard</html>")
                if (status != 0 && failing(path)) return MockResponse().setResponseCode(status)
                    .setHeader("Content-Type", "application/json").setBody("""{"detail":"$problem"}""")
                    .addHeader("Location", "$url/leak")
                val name = path.substringBefore('?').removePrefix(events)
                return when {
                    name.endsWith("/thumb.jpg") -> MockResponse().setHeader("Content-Type", "image/jpeg").setBody(Buffer().write(jpeg))
                    "/faces/" in name -> MockResponse().setHeader("Content-Type", "image/jpeg").setBody(Buffer().write(face))
                    name.endsWith("/video.mp4") -> clip(request.getHeader("Range"))
                    name == "/$walk/overlay" -> when (overlayReply) {
                        // Compressed, as the server sends it to a client that accepts gzip.
                        "drawn" -> MockResponse().setHeader("Content-Type", "application/json")
                            .setHeader("Content-Encoding", "gzip")
                            .setBody(Buffer().also { packed -> GzipSink(packed).buffer().use { it.writeUtf8(overlay()) } })
                        "large" -> json(overlay("too_large", "", """"state":"none","areas":[],"lines":[]"""))
                        "changed" -> json(overlay(zones = """"state":"changed","areas":[],"lines":[]"""))
                        "wrong" -> json(overlay().replace(walk, cat).replace("porch", "yard"))
                        "garbage" -> json("""{"id":"$walk","camera":"porch","subjects":[{"id":7""")
                        "html" -> MockResponse().setHeader("Content-Type", "text/html").setBody("<html>dashboard</html>")
                        "broken" -> MockResponse().setResponseCode(502).setHeader("Content-Type", "application/json")
                            .setBody("""{"detail":"camera_error"}""")
                        // A server from before this route.
                        else -> MockResponse().setResponseCode(404).setHeader("Content-Type", "application/json")
                            .setBody("""{"detail":"Not Found"}""")
                    }
                    name.isEmpty() -> json(list(path))
                    name == "/$walk" -> json(report)
                    name == "/$cat" -> json(catReport)
                    name == "/$quiet" -> json(quietReport)
                    // A reply about another event than the one asked for.
                    name == "/$older" -> json(catReport)
                    else -> MockResponse().setResponseCode(404).setHeader("Content-Type", "application/json")
                        .setBody("""{"detail":"not_found"}""")
                }
            }
        }
        server.start()
        store = PairingStore(folder.root) { key }
        store.save(Pairing(url, "c482f11a-605b-4e11-b5d0-06fc90728569", "Phone", "synthetic"))
        ReflectionHelpers.setField(app.container, "todayApi", TodayApi(client.build()))
        ReflectionHelpers.setField(app.container, "pairing", PairingController(store, PairingApi(client)))
        val stand: EventPlayers = { _, clip, start, play, failure -> Stand(clip, start, play, failure).also(players::add) }
        ReflectionHelpers.setField(app.container, "eventPlayers", stand)
        runBlocking {
            settings.update(url, "Phone")
            settings.setDefaultAssistantPromptSeen(true)
            settings.setWallDisplayEnabled(false)
            settings.setDynamicColor(false)
            // The settings file is one object for the whole test process. A layer choice left by an
            // earlier test would decide what a later one draws, so each test starts without one.
            ReflectionHelpers.getField<DataStore<Preferences>>(settings, "store")
                .edit { it.remove(intPreferencesKey("event_overlay_layers")) }
        }
    }

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private fun clip(range: String?): MockResponse {
        val reply = MockResponse().setHeader("Content-Type", "video/mp4").setHeader("Accept-Ranges", "bytes")
        val start = range?.removePrefix("bytes=")?.substringBefore('-')?.toInt()
        if (start == null || wholeClip) return reply.setBody(Buffer().write(numbered))
        if (start >= numbered.size) return MockResponse().setResponseCode(416)
            .setHeader("Content-Range", "bytes */${numbered.size}").setHeader("Content-Type", "application/json")
            .setBody("""{"detail":"range_not_satisfiable"}""")
        return reply.setResponseCode(206).setHeader("Content-Range", "bytes $start-${numbered.size - 1}/${numbered.size}")
            .setBody(Buffer().write(numbered, start, numbered.size - start))
    }

    @After fun close() {
        server.shutdown()
        assertTrue(requests.none { it.path == "/leak" || it.path!!.startsWith("/api/camera-events") })
        assertTrue(requests.none { !it.path!!.startsWith("$root/") && it.getHeader("Authorization") != null })
        assertTrue(private.all { it.method == "GET" && it.getHeader("Cache-Control") == "no-store" })
    }

    private fun tap(text: String) {
        ui.waitForIdle()
        ui.onAllNodesWithText(text).onLast().performClick()
        ui.waitForIdle()
    }
    /** A filter chip by its words. A row of the list can show the same words, such as a verdict's
     * "No concern", and whether it is on screen yet depends on when the list's answer arrives. */
    private fun chip(text: String) {
        ui.waitForIdle()
        ui.onNode(hasText(text) and isSelectable()).performClick()
        ui.waitForIdle()
    }
    /** One choice in the menu that a chip opened. */
    private fun choice(text: String) {
        ui.waitForIdle()
        ui.onNode(hasText(text) and hasAnyAncestor(isPopup())).performClick()
        ui.waitForIdle()
    }
    private fun icon(text: String) {
        ui.waitForIdle()
        ui.onAllNodesWithContentDescription(text).onLast().performClick()
        ui.waitForIdle()
    }
    private fun await(text: String) {
        try {
            ui.awaitContent(text)
        } catch (timeout: ComposeTimeoutException) {
            val roots = ui.onAllNodes(isRoot())
            val trees = roots.fetchSemanticsNodes().indices.joinToString { roots[it].printToString() }
            throw AssertionError("Waiting for $text. Requests ${private.map { it.path }}. $trees", timeout)
        }
    }
    private fun until(check: () -> Boolean) = ui.waitUntil(8000) {
        shadowOf(android.os.Looper.getMainLooper()).idle()
        Snapshot.sendApplyNotifications()
        check()
    }
    private fun shown(description: String) = until {
        ui.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()
    }
    /** The open event with its player. The report is shown first and the clip is opened by a
     * further read, so the report's heading alone does not say that the player is there. */
    private fun awaitClip() {
        await("What was seen")
        shown("Event clip")
    }
    private fun ActivityScenario<MainActivity>.render(name: String) {
        ui.waitForIdle()
        onActivity { renderScreen(name, it, "events") }
        Snapshot.sendApplyNotifications()
    }
    private fun open(block: ActivityScenario<MainActivity>.() -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val more = (hasText("More") or hasContentDescription("More")) and isSelectable()
            until { ui.onAllNodes(more).fetchSemanticsNodes().isNotEmpty() }
            assertTrue(private.isEmpty())
            ui.onNode(more).performClick()
            ui.onNode(hasSetTextAction()).performTextReplacement("Camera events")
            tap("Camera events")
            scenario.block()
        }
    }
    private fun paths() = private.map { it.path!!.removePrefix(events) }
    /** The list is lazy, so a row further down exists only once the list has been scrolled to it. */
    private fun find(text: String) = until {
        runCatching { ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text)) }.isSuccess
    }
    /** The event view is a plain scrolling column. */
    private fun reach(text: String) = ui.onNodeWithText(text).performScrollTo()
    private fun expire() {
        shadowOf(android.os.Looper.getMainLooper()).idleFor(121, java.util.concurrent.TimeUnit.SECONDS)
        ui.waitForIdle()
    }

    @Test fun listShowsWhatWasSeenAndPages() = open {
        await("Taylor")
        onActivity { assertTrue(it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) }
        ui.onNodeWithText("Events").assertIsSelected()
        ui.onNodeWithText("Notable").assertIsDisplayed()
        ui.onNodeWithText("Someone walked up to the door and waited.").assertIsDisplayed()
        ui.onNodeWithText("person · vehicle · at the door · on the property").assertIsDisplayed()
        until { ui.onAllNodesWithContentDescription("Event picture").fetchSemanticsNodes().isNotEmpty() }
        render("list")
        assertEquals("?quiet=false&limit=30", paths().first())
        // The quiet event stays hidden, as on the dashboard, and the share's event asks for no picture.
        find("Vehicle")
        assertTrue(paths().contains("?quiet=false&before=$away&limit=30"))
        ui.onNodeWithText("Nothing moving, video not kept").assertDoesNotExist()
        find("Stored on the recordings share, which is unavailable.")
        ui.waitForIdle()
        assertTrue(paths().none { it == "/$away/thumb.jpg" || it.endsWith("/video.mp4") })
        assertTrue(paths().contains("/$walk/thumb.jpg"))
    }

    @Test fun filtersByCameraLevelAndQuiet() = open {
        await("Taylor")
        chip("All cameras")
        choice("Yard")
        await("Animal")
        ui.onNodeWithText("Taylor").assertDoesNotExist()
        assertTrue(paths().contains("?camera=yard&quiet=false&limit=30"))
        chip("Any verdict")
        choice("No concern")
        until { paths().contains("?camera=yard&level=none&quiet=false&limit=30") }
        await("Animal")
        chip("Yard")
        choice("All cameras")
        // The list is back before the next tap, with the cat's "No concern" badge under the chip
        // of the same words. Tapping the last node with those words opened the event instead.
        until { paths().contains("?level=none&quiet=false&limit=30") }
        await("Animal")
        chip("No concern")
        choice("Any verdict")
        await("Taylor")
        chip("Nothing moving")
        until { paths().contains("?quiet=true&limit=30") }
        find("Nothing moving, video not kept")
    }

    @Test fun openingAnEventPlaysItAndShowsSubjects() = open {
        await("Taylor")
        tap("Taylor")
        awaitClip()
        val player = players.single()
        assertEquals(0L, player.start)
        assertTrue(player.playing)
        ui.onNodeWithContentDescription("Event clip").assertIsDisplayed()
        ui.onNodeWithText("Someone walked up to the door and waited.").assertIsDisplayed()
        reach("Judged by the chat model · Pictures checked")
        ui.onNodeWithText("In the pictures: A person in a blue coat at the door.").assertExists()
        ui.onNodeWithText("17 s in view · in 2 joined pieces").assertExists()
        ui.onNodeWithText("Walked from the street to the door and stayed 9 s.").assertExists()
        ui.onNodeWithText("Match score · 0.91").assertExists()
        ui.onNodeWithText("Continues from the event at 10:12:00, 42 s earlier").assertExists()
        ui.onNodeWithText("Same clothing and a 2 s gap.").assertExists()
        shown("Face picture · Taylor")
        render("detail")
        // The parked car waits behind a toggle and has no jump of its own.
        ui.onNodeWithText("Car").assertDoesNotExist()
        reach("Show still or ignored · 1")
        tap("Show still or ignored · 1")
        ui.onNodeWithText("Parked on the driveway the whole time.").assertExists()
        reach("Show from 0:04")
        tap("Show from 0:04")
        assertEquals(4000L, player.position)
        ui.onNodeWithContentDescription("Pause clip").performScrollTo()
        icon("Pause clip")
        assertFalse(player.playing)
        icon("Play clip")
        assertTrue(player.playing)
        // One read each of the report, the overlay and the face. Showing from a time asks for nothing new.
        assertEquals(listOf("/$walk", "/$walk/faces/s1a.jpg", "/$walk/overlay"),
            paths().filter { it.startsWith("/$walk") && !it.endsWith("thumb.jpg") }.sorted())
        ui.onNodeWithContentDescription("Close").performScrollTo()
        icon("Close")
        await("Recorded events")
        assertTrue(player.closed)
    }

    /** The clip's viewport as drawn, with where it lies. The stand-in player draws nothing, so
     * anything that is not black is the overlay. In full screen the viewport is the dialog's. */
    private fun viewport(): Pair<Bitmap, Rect> {
        ui.waitForIdle()
        val node = ui.onAllNodesWithContentDescription("Event clip").onLast().fetchSemanticsNode()
        val view = (node.root as ViewRootForTest).view
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(image))
        return image to node.boundsInRoot
    }

    /** Whether [color] is drawn at a point of the 32:9 picture, given as shares of it. [scale] is the zoom about the centre. */
    private fun inked(x: Float, y: Float, color: Int, scale: Float = 1f): Boolean {
        val (image, bounds) = viewport()
        val fitted = minOf(bounds.width, bounds.height * 32f / 9)
        val width = fitted * scale
        val height = width * 9f / 32
        val px = (bounds.center.x - width / 2 + x * width).toInt()
        val py = (bounds.center.y - height / 2 + y * height).toInt()
        val found = (-2..2).any { dx -> (-2..2).any { dy ->
            val pixel = image.getPixel((px + dx).coerceIn(0, image.width - 1), (py + dy).coerceIn(0, image.height - 1))
            abs(AndroidColor.red(pixel) - AndroidColor.red(color)) < 40 && abs(AndroidColor.green(pixel) - AndroidColor.green(color)) < 40 &&
                abs(AndroidColor.blue(pixel) - AndroidColor.blue(color)) < 40
        } }
        image.recycle()
        return found
    }

    private val walker = EventSubjectColors[0]
    // A path is drawn fainter than a box.
    private val trail = AndroidColor.rgb(AndroidColor.red(walker) * 7 / 10, AndroidColor.green(walker) * 7 / 10,
        AndroidColor.blue(walker) * 7 / 10)

    /** Taps a subject's card beside its title, clear of the buttons inside it. */
    private fun tapCard(text: String) {
        ui.waitForIdle()
        ui.onNode(hasText(text) and hasClickAction()).performScrollTo().performTouchInput { click(Offset(width - 12f, 12f)) }
        ui.waitForIdle()
    }

    @Test fun boxesFollowTheClipThroughSeeksTogglesAndFullScreen() = open {
        await("Taylor")
        tap("Taylor")
        await("What was seen")
        until { ui.onAllNodesWithText("Boxes").fetchSemanticsNodes().isNotEmpty() }
        val player = players.single()
        // Paused in the middle of the first piece: the box lies between its two points.
        player.pause()
        player.seek(6000)
        until { inked(0.20f, 0.55f, walker) }
        assertTrue(inked(0.30f, 0.55f, walker))
        assertFalse(inked(0.10f, 0.55f, walker))
        // The path so far runs along the feet. The parked car and its box wait for their layer.
        assertTrue(inked(0.17f, 0.80f, trail))
        assertFalse(inked(0.40f, 0.80f, trail))
        assertFalse(inked(0.85f, 0.55f, EventStillColor))
        render("overlay")
        // After a seek the box is where the subject is at the new time, across the joined gap.
        player.seek(15_500)
        until { inked(0.60f, 0.55f, walker) }
        assertFalse(inked(0.20f, 0.55f, walker))
        // Out of view between the two pieces: no box, only the path so far.
        player.seek(9000)
        until { !inked(0.60f, 0.55f, walker) }
        assertFalse(inked(0.30f, 0.55f, walker))
        assertTrue(inked(0.30f, 0.80f, trail))
        player.seek(15_500)
        until { inked(0.60f, 0.55f, walker) }

        // Each layer has a labelled chip that says whether it is drawn.
        ui.onNode(hasText("Boxes") and hasStateDescription("Drawn over the clip")).assertIsDisplayed()
        tap("Boxes")
        until { !inked(0.60f, 0.55f, walker) }
        ui.onNode(hasText("Boxes") and hasStateDescription("Not drawn over the clip")).assertExists()
        assertTrue(inked(0.60f, 0.80f, trail))
        assertTrue(inked(0.25f, 0.80f, trail))
        tap("Paths")
        until { !inked(0.25f, 0.80f, trail) }
        tap("Boxes")
        tap("Paths")
        until { inked(0.60f, 0.55f, walker) }
        tap("Still or ignored")
        until { inked(0.85f, 0.55f, EventStillColor) }
        tap("Still or ignored")
        until { !inked(0.85f, 0.55f, EventStillColor) }
        // TalkBack gets the clip as one item. What is drawn on it is in the cards below.
        assertEquals(1, ui.onAllNodesWithContentDescription("Event clip").fetchSemanticsNodes().size)
        // Its only child is the stand-in player's picture. The overlay adds nothing to read.
        assertEquals(listOf("picture"), ui.onNodeWithContentDescription("Event clip").fetchSemanticsNode().children
            .map { it.config.getOrNull(SemanticsProperties.TestTag) })

        // Full screen keeps the overlay and its chips, and zooming there moves the box with the picture.
        icon("Full screen")
        shown("Leave full screen")
        until { inked(0.60f, 0.55f, walker) }
        // The chips share the buttons' row there. On this upright test screen the later ones scroll.
        ui.onAllNodesWithText("Paths").onLast().assertIsDisplayed()
        ui.onAllNodesWithText("Zones").onLast().assertExists()
        val wide = viewport().second
        val scale = minOf(wide.height / (minOf(wide.width, wide.height * 32f / 9) * 9f / 32), 8f)
        player.seek(10_000)
        until { inked(0.60f, 0.55f, walker) }
        icon("Zoom in")
        shown("Show whole picture")
        // The box's left edge is where the enlarged picture puts it, and its old right edge is gone.
        until { inked(0.50f, 0.55f, walker, scale) }
        assertFalse(inked(0.60f, 0.55f, walker))
        icon("Show whole picture")
        until { inked(0.60f, 0.55f, walker) }
        ui.onAllNodesWithText("Boxes").onLast().performClick()
        until { !inked(0.60f, 0.55f, walker) }
        icon("Leave full screen")
        shown("Full screen")
        // The choice made in full screen holds in the page, and one player served it all.
        ui.onNode(hasText("Boxes") and hasStateDescription("Not drawn over the clip")).assertExists()
        assertEquals(1, players.size)
        assertEquals(1, paths().count { it == "/$walk/overlay" })
        assertEquals("gzip", private.single { it.path!!.endsWith("/overlay") }.getHeader("Accept-Encoding"))
    }

    @Test fun cardsCarryTheColoursAndHighlightTheirSubject() = open {
        await("Taylor")
        tap("Taylor")
        await("What was seen")
        until { ui.onAllNodesWithText("Boxes").fetchSemanticsNodes().isNotEmpty() }
        val player = players.single()
        player.pause()
        player.seek(6000)
        until { inked(0.20f, 0.55f, walker) }
        ui.onNodeWithText("Highlighted in the clip").assertDoesNotExist()
        tapCard("17 s in view · in 2 joined pieces")
        await("Highlighted in the clip")
        ui.onNode(hasText("17 s in view · in 2 joined pieces") and isSelected()).assertExists()
        render("highlight")
        // Showing from a time still works on a card that can be tapped.
        reach("Show from 0:04")
        tap("Show from 0:04")
        assertEquals(4000L, player.position)
        assertTrue(player.playing)
        player.pause()
        ui.onNodeWithText("Highlighted in the clip").assertExists()
        tapCard("17 s in view · in 2 joined pieces")
        until { ui.onAllNodesWithText("Highlighted in the clip").fetchSemanticsNodes().isEmpty() }
        // A still subject is drawn when its own card asks for it, without its layer.
        reach("Show still or ignored · 1")
        tap("Show still or ignored · 1")
        tapCard("Parked on the driveway the whole time.")
        await("Highlighted in the clip")
        ui.onNodeWithContentDescription("Event clip").performScrollTo()
        until { inked(0.85f, 0.55f, EventStillColor) }
        // The other subject fades while one is chosen.
        assertFalse(inked(0.10f, 0.55f, walker))
    }

    @Test fun chosenLayersAreRemembered() = open {
        await("Taylor")
        tap("Taylor")
        await("What was seen")
        until { ui.onAllNodesWithText("Zones").fetchSemanticsNodes().isNotEmpty() }
        assertNull(runBlocking { settings.eventLayersFlow.first() })
        tap("Zones")
        until { runBlocking { settings.eventLayersFlow.first() } == 3 }
        tapCard("17 s in view · in 2 joined pieces")
        await("Highlighted in the clip")
        // Full screen turns the phone, which rebuilds the screen. The layers and the chosen subject stay.
        recreate()
        await("What was seen")
        await("Highlighted in the clip")
        until { ui.onAllNodes(hasText("Zones") and hasStateDescription("Not drawn over the clip")).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(hasText("Paths") and hasStateDescription("Drawn over the clip")).assertExists()
        tap("Zones")
        until { runBlocking { settings.eventLayersFlow.first() } == 7 }
    }

    @Test fun clipPlaysWithoutOverlayDataAndSaysWhy() = open {
        await("Taylor")
        for ((reply, note) in listOf("missing" to R.string.evt_draw_unsupported, "html" to R.string.evt_draw_unsupported,
            "broken" to R.string.evt_draw_failed, "garbage" to R.string.evt_draw_failed, "wrong" to R.string.evt_draw_failed,
            "large" to R.string.evt_draw_too_large)) {
            overlayReply = reply
            tap("Taylor")
            await("What was seen")
            await(app.getString(note))
            // The clip plays and the report is whole. There is nothing to switch on or off, and no card to highlight.
            assertTrue(reply, players.last().playing && !players.last().closed)
            ui.onNodeWithText("Boxes").assertDoesNotExist()
            ui.onNodeWithText("Zones").assertDoesNotExist()
            ui.onNodeWithText("Someone walked up to the door and waited.").assertExists()
            reach("17 s in view · in 2 joined pieces")
            tap("17 s in view · in 2 joined pieces")
            ui.onNodeWithText("Highlighted in the clip").assertDoesNotExist()
            reach("Show from 0:04")
            tap("Show from 0:04")
            assertEquals(4000L, players.last().position)
            ui.onNodeWithContentDescription("Close").performScrollTo()
            icon("Close")
            await("Recorded events")
        }
        // Zones that were redrawn since are left out with a word why. The boxes still draw.
        overlayReply = "changed"
        tap("Taylor")
        await(app.getString(R.string.evt_zones_changed))
        ui.onNodeWithText("Boxes").assertExists()
        ui.onNodeWithText("Zones").assertDoesNotExist()
        ui.onNodeWithContentDescription("Close").performScrollTo()
        icon("Close")
        await("Recorded events")
        // Access that ended shows on any read, the overlay's included.
        overlayReply = "drawn"
        status = 403
        problem = "event_access_required"
        failing = { it.endsWith("/overlay") }
        tap("Taylor")
        await(app.getString(R.string.evt_denied))
        ui.onNodeWithText("What was seen").assertDoesNotExist()
    }

    @Test fun fullScreenTurnsTheScreenAndZoomButtonWorks() = open {
        await("Taylor")
        tap("Taylor")
        shown("Full screen")
        icon("Zoom in")
        shown("Show whole picture")
        icon("Show whole picture")
        icon("Full screen")
        shown("Leave full screen")
        onActivity { assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, it.requestedOrientation) }
        assertFalse(players.last().closed)
        icon("Leave full screen")
        shown("Full screen")
        onActivity { assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, it.requestedOrientation) }
    }

    @Test fun rotationReopensTheEventAtItsPosition() = open {
        await("Taylor")
        chip("All cameras")
        choice("Porch")
        await("Taylor")
        tap("Taylor")
        awaitClip()
        players.single().seek(12_000)
        players.single().pause()
        recreate()
        awaitClip()
        assertTrue(players.first().closed)
        assertEquals(2, players.size)
        assertEquals(12_000L, players.last().start)
        assertFalse(players.last().playing)
        icon("Close")
        await("Recorded events")
        ui.onNodeWithText("Porch").assertExists()
        assertTrue(paths().count { it == "?camera=porch&quiet=false&limit=30" } >= 2)
    }

    @Test fun backgroundClosesTheEventAndChecksAgain() = open {
        await("Taylor")
        tap("Taylor")
        awaitClip()
        moveToState(Lifecycle.State.CREATED)
        assertTrue(players.single().closed)
        status = 403
        problem = "event_access_required"
        moveToState(Lifecycle.State.RESUMED)
        await(app.getString(R.string.evt_denied))
        render("denied")
        ui.onNodeWithText("What was seen").assertDoesNotExist()
        ui.onNodeWithText("Taylor").assertDoesNotExist()
        status = 0
        tap("Refresh")
        await("Taylor")
        assertEquals(1, players.size)
    }

    @Test fun withdrawnAccessDuringPlaybackClearsTheScreen() = open {
        await("Taylor")
        tap("Taylor")
        awaitClip()
        val player = players.single()
        ui.runOnIdle { player.failure(EventError(403, "event_access_required")) }
        await(app.getString(R.string.evt_denied))
        assertTrue(player.closed)
        ui.onNodeWithContentDescription("Event clip").assertDoesNotExist()
        ui.onNodeWithText("Taylor").assertDoesNotExist()
    }

    @Test fun revokedPairingIsToldToCheckSettings() {
        status = 401
        open {
            await(app.getString(R.string.room_revoked))
            assertEquals(1, private.size)
        }
    }

    @Test fun clipProblemsKeepTheReport() = open {
        await("Taylor")
        tap("Taylor")
        awaitClip()
        ui.runOnIdle { players.last().failure(EventError(404, "not_found")) }
        await(app.getString(R.string.evt_no_clip))
        assertTrue(players.last().closed)
        ui.onNodeWithText("Someone walked up to the door and waited.").assertExists()
        ui.onNodeWithText("Show from 0:04").assertDoesNotExist()
        tap("Retry")
        until { players.size == 2 }
        ui.runOnIdle { players.last().failure(EventError(415)) }
        await(app.getString(R.string.evt_decoder))
        tap("Retry")
        until { players.size == 3 }
        ui.runOnIdle { players.last().failure(EventError(503, "storage_unavailable")) }
        await(app.getString(R.string.evt_storage))
        tap("Retry")
        until { players.size == 4 }
        ui.runOnIdle { players.last().failure(EventError(0)) }
        await(app.getString(R.string.evt_clip_failed))
    }

    @Test fun quietEventKeepsOnlyItsReport() = open {
        await("Taylor")
        chip("Nothing moving")
        find("Nothing moving, video not kept")
        tap("Nothing moving, video not kept")
        await(app.getString(R.string.evt_no_clip_quiet))
        ui.onNodeWithText("The analysis confirmed nothing moving.").assertExists()
        assertTrue(players.isEmpty())
        assertTrue(paths().none { it.endsWith("/video.mp4") })
    }

    @Test fun shareAwayAndCameraDownAreToldApart() = open {
        await("Taylor")
        status = 503
        problem = "storage_unavailable"
        failing = { !it.endsWith("thumb.jpg") }
        tap("Taylor")
        await(app.getString(R.string.evt_storage))
        assertTrue(players.isEmpty())
        problem = "camera_unavailable"
        tap("Retry")
        await(app.getString(R.string.evt_camera_down))
        status = 0
        tap("Retry")
        await("What was seen")
        icon("Close")
        await("Recorded events")
        status = 503
        failing = { true }
        icon("Refresh")
        await(app.getString(R.string.evt_camera_down))
    }

    @Test fun animalOnTheShareNamesItsSpecies() = open {
        await("Animal")
        tap("Animal")
        await("Cat")
        ui.onNodeWithText("Species confidence · medium").assertExists()
        ui.onNodeWithText("Crossed the yard.").assertExists()
        ui.onNodeWithText("Decided by a rule").assertExists()
        ui.onNodeWithText("Stored on the recordings share").assertExists()
        ui.onNodeWithText("Dog").assertDoesNotExist()
    }

    @Test fun olderServerAndOfflineExplainThemselves() {
        html = true
        open {
            await(app.getString(R.string.evt_unsupported))
            html = false
            tap("Refresh")
            await("Taylor")
            server.shutdown()
            icon("Refresh")
            await(app.getString(R.string.vis_offline))
            ui.onNodeWithText("Taylor").assertDoesNotExist()
        }
    }

    @Test fun pausedViewExpiresButPlaybackDoesNot() = open {
        await("Taylor")
        tap("Taylor")
        awaitClip()
        expire()
        ui.onNodeWithText("What was seen").assertExists()
        ui.runOnIdle { players.single().pause() }
        expire()
        await(app.getString(R.string.vis_expired))
        assertTrue(players.single().closed)
        ui.onNodeWithText("What was seen").assertDoesNotExist()
    }

    @Test fun lockedPhoneLoadsNothing() {
        val lock = shadowOf(app.getSystemService(KeyguardManager::class.java))
        lock.setIsDeviceLocked(true)
        try {
            open {
                ui.waitForIdle()
                assertTrue(private.isEmpty())
            }
        } finally {
            lock.setIsDeviceLocked(false)
        }
    }

    @Test fun sharedDisplayAndOtherServerLoadNothing() {
        runBlocking { settings.setWallDisplayEnabled(true) }
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Conversations")
            ui.onNodeWithText("Camera events").assertDoesNotExist()
        }
        runBlocking {
            settings.setWallDisplayEnabled(false)
            settings.update("http://localhost:1", "Other")
        }
        open { await(app.getString(R.string.vis_pair)) }
        assertTrue(private.isEmpty())
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.3f)
    fun narrowDarkLargeText() = open {
        await("Taylor")
        until { ui.onAllNodesWithContentDescription("Event picture").fetchSemanticsNodes().isNotEmpty() }
        render("narrow")
        ui.onNodeWithText("Events").assertIsSelected()
        tap("Taylor")
        awaitClip()
        shown("Face picture · Taylor")
        render("narrow-detail")
        ui.onNodeWithContentDescription("Full screen").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun personalTablet() = open {
        await("Taylor")
        until { ui.onAllNodesWithContentDescription("Event picture").fetchSemanticsNodes().isNotEmpty() }
        render("tablet")
    }

    @Test fun clipReaderAsksForRangesAndStopsOnRefusal() {
        val api = PairingApi(client).events(store.read()!!)
        val clip = api.clip(walk)
        clip.open(0).use { part ->
            assertEquals(4096L, part.length)
            val head = ByteArray(16)
            assertEquals(16, part.read(head, 0, 16))
            assertArrayEquals(numbered.copyOf(16), head)
        }
        assertNull(private.last().getHeader("Range"))
        clip.open(1000).use { part ->
            assertEquals(3096L, part.length)
            val bytes = ByteArray(4)
            part.read(bytes, 0, 4)
            assertArrayEquals(numbered.copyOfRange(1000, 1004), bytes)
        }
        assertEquals("bytes=1000-", private.last().getHeader("Range"))
        assertEquals("Bearer synthetic", private.last().getHeader("Authorization"))
        assertEquals("$events/$walk/video.mp4", private.last().path)
        clip.open(4096).use { assertEquals(0L, it.length) }
        // A server that ignores the range still plays from the right byte.
        wholeClip = true
        clip.open(2000, 10).use { part ->
            assertEquals(10L, part.length)
            val bytes = ByteArray(4)
            part.read(bytes, 0, 4)
            assertArrayEquals(numbered.copyOfRange(2000, 2004), bytes)
        }
        assertEquals("bytes=2000-2009", private.last().getHeader("Range"))
        wholeClip = false
        status = 403
        problem = "event_access_required"
        val refused = assertThrows(EventError::class.java) { clip.open(0) }
        assertEquals(403, refused.status)
        assertEquals("event_access_required", refused.detail)
        status = 503
        problem = "made up by a proxy"
        assertNull(assertThrows(EventError::class.java) { clip.open(0) }.detail)
        status = 0
        html = true
        assertEquals(501, assertThrows(EventError::class.java) { clip.open(0) }.status)
        html = false
        clip.close()
        assertThrows(IOException::class.java) { clip.open(0) }
        assertThrows(IllegalArgumentException::class.java) { api.clip("../people") }
        assertThrows(IllegalArgumentException::class.java) { api.clip("20261220-101500-Porch") }
    }

    @Test fun readerRejectsRowsOutsideTheGrantedCameras() {
        val api = PairingApi(client).events(store.read()!!)
        val page = runBlocking { api.list(EventFilter()) }
        assertEquals(listOf(walk, cat, away), page.events.map { it.id })
        assertEquals(away, page.next)
        assertEquals(listOf("at_door", "on_property"), page.events.first().tags)
        val found = runBlocking { api.report(walk) }
        assertEquals(listOf("s1a"), found.subjects.first().faces)
        assertThrows(IllegalStateException::class.java) { runBlocking { api.report(older) } }
        assertEquals(404, assertThrows(EventError::class.java) { runBlocking { api.report(away) } }.status)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { api.face(walk, "../s1a") } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { api.list(EventFilter(camera = "Porch")) } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { api.list(EventFilter(level = "all")) } }
    }

    @Test fun zoomFitsThenCoversAndStaysInsideThePicture() {
        val zoom = EventZoom()
        zoom.layout(IntSize(1600, 900), 32f / 9)
        assertEquals(450f, zoom.frame().height, 0.5f)
        assertEquals(225f, zoom.frame().top, 0.5f)
        assertEquals(2f, zoom.fill, 0.01f)
        zoom.toggle(Offset(1600f, 450f))
        assertTrue(zoom.zoomed)
        // Covering the height around the right edge shows the right half of the panorama.
        assertEquals(900f, zoom.frame().height, 0.5f)
        assertEquals(1600f, zoom.frame().right, 0.5f)
        zoom.transform(Offset(800f, 450f), Offset(5000f, 0f), 1f)
        assertEquals(0f, zoom.frame().left, 0.5f)
        zoom.transform(Offset(800f, 450f), Offset.Zero, 100f)
        assertEquals(8f, zoom.scale, 0.01f)
        zoom.toggle()
        assertFalse(zoom.zoomed)
        assertEquals(0f, zoom.frame().left, 0.5f)
    }
}
