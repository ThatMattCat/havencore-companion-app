package ai.havencore.companion

import ai.havencore.companion.net.TodayApi
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.today.Drawing
import ai.havencore.companion.ui.today.ShapeType
import android.app.KeyguardManager
import android.os.Looper
import android.view.WindowManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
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
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h840dp-mdpi")
class CameraSetupTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val settings get() = app.container.settings
    private val lock get() = shadowOf(app.getSystemService(KeyguardManager::class.java))
    private val server = MockWebServer()
    private val root = "/api/companion/pairing/camera-setup"
    private val requests = ConcurrentLinkedQueue<RecordedRequest>()
    private val changes = ConcurrentLinkedQueue<JsonObject>()
    private val proof = "a".repeat(64)
    private val effective = """{"enabled":true,"profile":"entry","inputs":[],"reverse_streams":false,
        "listen":false,"sounds":[],"max_bytes":1048576,"known_seconds":60,"unidentified_seconds":60,
        "thumbnail_seconds":30,"clip_seconds":30,"detect_fps":5,"min_score":0.55,"origins":{"detect_fps":"profile"}}"""
    private val draft = """"profile":"entry","capture":{"pre_roll_s":0},"min_score":null,"ha_inputs":[],
        "reverse_streams":false,"listen":false,"sounds":[],"max_bytes":1048576,
        "retention":{"known":60,"unidentified":60,"thumbnail":30,"clip":30},
        "geometry":{"zones":[{"id":"path","min_score":0.72,"polygon":[[0.2,0.2],[0.8,0.2],[0.8,0.8]]}],
        "lines":[{"id":"gate","points":[[0.375,0.95],[0.375,0.05]]}],"masks":[{"id":"window","polygon":[[0.2,0.65],[0.35,0.65],[0.35,0.9],[0.2,0.9]]}]}"""
    private val sample = """{"samples":61,"masked":0,"outside":0,"facts":[
        {"kind":"crossing","line":"gate","at_ms":3000,
        "direction":"negative_to_positive"},{"kind":"entry","zone":"path","at_ms":8200}]}"""
    private val geometry = "Zones, exclusions and lines"
    private val scope = "Profile and detection"
    private val back = "Back to draft"
    private val confirm = "Confirm and publish"
    private val saved = "Saved and verified against the active revision."
    @Volatile private var adapter = "fixture"
    @Volatile private var revision = 3
    @Volatile private var denied = false
    @Volatile private var offline = false
    @Volatile private var revokeOnPreview = false
    @Volatile private var writeStatus = 200
    @Volatile private var mismatched = false
    @Volatile private var paused = false
    @Volatile private var ignoreEdit = false
    @Volatile private var loseReply = false
    @Volatile private var blocked = false
    @Volatile private var lastDraft = "{$draft}"

    @Before fun prepare() {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val host = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        val client = OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
        server.useHttps(host.sslSocketFactory(), false)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                val path = request.path!!
                if (!path.startsWith(root)) return MockResponse().setResponseCode(404)
                if (offline) return MockResponse().setResponseCode(503)
                if (denied) return MockResponse().setResponseCode(403)
                val json = when (path) {
                    "$root/access" -> """{"schema_version":1,"config_cameras":["porch"]}"""
                    "$root?camera=porch" -> """{"schema_version":1,"revision":$revision,"history":[2,1],
                        "profiles":["entry","driveway"],"camera":{"id":"${if (mismatched) "other" else "porch"}",
                        "adapter":"$adapter","video":true,"main":true,"max_fps":10,"microphone":true,
                        "inputs":[{"id":"bell","label":"doorbell"},{"id":"indicator","label":"main"}],"sounds":["knock","bark"],
                        "host_masks":[[[0,0],[0.1,0],[0,0.2]]],"projected":false,
                        "effective":${if (paused) effective.replace("true","false") else effective},"draft":$lastDraft}}"""
                    root -> {
                        val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
                        changes.add(body)
                        when (body.getValue("action").jsonPrimitive.content) {
                            "preview" -> {
                                if (revokeOnPreview) denied = true
                                """{"schema_version":1,"camera":"porch","before":$effective,"after":$effective,
                                    "blocked":$blocked,"keep_readers":false,"mask_changed":true,"may_uncover":true,
                                    "review":${if (blocked) "null" else "\"$proof\""},"replay":{"before":$sample,"after":$sample},
                                    "previous_examples":["person at 55%","vehicle at 82%"],"examples":["person at 55%","vehicle at 82%"]}"""
                            }
                            "test" -> """{"schema_version":1,"camera":"porch","role":${body.getValue("role")},"width":640,"height":480}"""
                            else -> {
                                if (writeStatus != 200) return MockResponse().setResponseCode(writeStatus).addHeader("Retry-After", "0")
                                paused = body.getValue("action").jsonPrimitive.content == "pause"
                                if (!ignoreEdit) body["draft"]?.let { lastDraft = it.toString() }
                                revision++
                                if (loseReply) return MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
                                """{"schema_version":1,"camera":"porch","revision":$revision}"""
                            }
                        }
                    }
                    else -> return MockResponse().setResponseCode(404)
                }
                return MockResponse().setBody(json).setHeader("Content-Type","application/json")
            }
        }
        server.start()
        val url = server.url("/").toString().trimEnd('/')
        val key = KeyGenerator.getInstance("AES").generateKey()
        val store = PairingStore(folder.root) { key }
        store.save(Pairing(url, "00000000-0000-4000-8000-000000000001", "Phone", "synthetic"))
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
        lock.setKeyguardLocked(false)
        server.shutdown()
        assertTrue(requests.none { it.path!!.startsWith("/api/camera-setup") || "/pairing/display" in it.path!! })
        assertTrue(requests.filter { it.path!!.startsWith(root) }.all {
            it.requestUrl!!.isHttps && it.getHeader("Authorization") == "Bearer synthetic" &&
                it.getHeader("Cache-Control") == "no-store" && it.getHeader("X-HavenCore-Dashboard") == null
        })
    }

    private fun tap(text: String) {
        ui.awaitContent(text)
        ui.onAllNodesWithText(text).onLast().performScrollTo().performClick()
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
            ui.onNode(hasSetTextAction()).performTextReplacement("camera setup")
            tap("Camera setup")
            scenario.walk()
        }
    }

    private fun preview() {
        ui.awaitContent("Revision name")
        ui.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("trial")
        tap("Preview changes")
    }

    private fun ActivityScenario<MainActivity>.render(name: String) {
        ui.waitForIdle()
        onActivity { renderScreen(name, it, "camera-setup") }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.5f)
    fun narrowZoneKeyboardPreview() = zoneKeyboardPreview("narrow")

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun wideZoneKeyboardPreview() = zoneKeyboardPreview("wide")

    @OptIn(ExperimentalTestApi::class)
    private fun zoneKeyboardPreview(size: String) = open {
        ui.awaitContent(geometry)
        render("$size-start")
        tap("Pause shadow processing")
        render("$size-pause")
        ui.onNodeWithText("Cancel").cameraEnter()
        tap("Streams and sensors")
        ui.onNodeWithText("Test main file").cameraEnter()
        ui.awaitContent(app.getString(R.string.setup_size, "main", "Local video file", "main", 640, 480))
        render("$size-inputs")
        tap(back)
        ui.onNodeWithText(geometry).cameraEnter()
        ui.onNodeWithText("Shape name").performScrollTo()
        render("$size-zone")
        val point = ui.onNodeWithText("1 · X 0.2 · Y 0.2")
        point.cameraFocus()
        point.performKeyInput { pressKey(Key.DirectionRight) }
        val moved = ui.onNodeWithText("1 · X 0.21 · Y 0.2")
        moved.assertIsFocused().performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.DirectionUp) } }
        val precise = "1 · X 0.21 · Y 0.199"
        ui.onNodeWithText(precise).assertIsFocused().performScrollTo()
        ui.onNodeWithText(precise, useUnmergedTree = true).assertReadable("0.21", "0.199")
        render("$size-nudge")
        ui.onNodeWithText(precise).performKeyInput { pressKey(Key.Tab) }
        ui.onNodeWithText("2 · X 0.8 · Y 0.2").assertIsFocused().assertIsDisplayed()
        val y = ui.onNode(hasSetTextAction() and hasText("0.199"))
        y.cameraFocus()
        y.assertReadable("0.199")
        render("$size-coordinate")
        ui.onNodeWithText("Undo").assertIsEnabled()
        ui.onNodeWithText(back).cameraEnter()
        preview()
        ui.awaitContent(confirm)
        ui.onNodeWithText("Sample detections").performScrollTo()
        render("$size-walk")
        assertEquals(listOf("test", "preview"), changes.map { it.getValue("action").jsonPrimitive.content })
        val zone = changes.last().getValue("draft").jsonObject.getValue("geometry").jsonObject
            .getValue("zones").jsonArray.single().jsonObject
        assertEquals("[0.21,0.199]", zone.getValue("polygon").jsonArray.first().toString())
    }

    @Test fun editsGeometryChecksPreviewAndVerifiesRevision() = open {
        ui.awaitContent(scope)
        onActivity { assertTrue(it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) }
        render("overview")
        tap(geometry)
        render("geometry")
        tap("Zone")
        ui.onNodeWithText("Privacy exclusion").performClick()
        ui.onNodeWithContentDescription("Move left").performScrollTo().performClick()
        tap("Undo")
        ui.onNodeWithContentDescription("Move right").performScrollTo().performClick()
        tap(back)
        preview()
        ui.awaitContent(confirm)
        render("review")
        ui.onNodeWithText("Sample detections").performScrollTo()
        render("walk")
        tap(confirm)
        ui.awaitContent(saved)
        ui.onNodeWithText("Revision 4 · Shadow processing enabled").assertExists()
        render("saved")
        assertEquals(2, changes.size)
        val initial = changes.first()
        val sent = changes.last()
        assertEquals(initial - "action", sent - listOf("action","review"))
        assertEquals(proof, sent.getValue("review").jsonPrimitive.content)
        assertEquals(3, sent.getValue("expected").jsonPrimitive.int)
        assertTrue("host_masks" !in sent.toString())
        val zone = sent.getValue("draft").jsonObject.getValue("geometry").jsonObject
            .getValue("zones").jsonArray.single().jsonObject
        assertEquals("0.72", zone.getValue("min_score").toString())
        val mask = sent.getValue("draft").jsonObject.getValue("geometry").jsonObject
            .getValue("masks").jsonArray.single().jsonObject
        assertEquals("0.21", mask.getValue("polygon").jsonArray.first().jsonArray.first().toString())
    }

    @Test fun setupOutageClearsPreviouslyTestedSource() = open {
        tap("Streams and sensors")
        tap("Test main file")
        val result = app.getString(R.string.setup_size, "main", "Local video file", "main", 640, 480)
        ui.awaitContent(result)
        offline = true
        tap("Test sub file")
        ui.awaitContent(app.getString(R.string.vis_offline))
        ui.onNodeWithText(result).assertDoesNotExist()
        assertEquals(1, changes.size)
    }

    @Test fun mirroredBurstsHaveNoProbe() {
        adapter = "legacy"
        open {
            tap("Streams and sensors")
            ui.onNodeWithText(app.getString(R.string.setup_mirror)).assertExists()
            ui.onNodeWithText(app.getString(R.string.setup_no_streams)).assertExists()
            ui.onNodeWithText("Test main file").assertDoesNotExist()
            assertTrue(changes.isEmpty())
        }
    }

    @Test fun privateStreamProbeKeepsHaLabelsSeparate() {
        adapter = "rtsp"
        open {
            tap("Streams and sensors")
            ui.onNodeWithText("even while paused", substring = true).assertExists()
            ui.onNodeWithText("report availability only", substring = true).assertExists()
            tap("Test sub stream")
            ui.awaitContent(app.getString(R.string.setup_size, "sub", "Private RTSP stream", "sub", 640, 480))
            render("rtsp-probe")
            tap("Swap main and sub streams")
            ui.onNodeWithText(app.getString(R.string.setup_size, "sub", "Private RTSP stream", "sub", 640, 480)).assertDoesNotExist()
            tap("Test main stream")
            ui.awaitContent(app.getString(R.string.setup_size, "main", "Private RTSP stream", "sub", 640, 480))
            val change = changes.last()
            assertEquals("main", change.getValue("role").jsonPrimitive.content)
            assertTrue(change.getValue("draft").jsonObject.getValue("reverse_streams").jsonPrimitive.boolean)
            assertTrue(change.getValue("draft").jsonObject.getValue("ha_inputs").jsonArray.isEmpty())
            assertFalse(change.toString().contains("endpoint"))
            tap(back)
            preview()
            ui.awaitContent(confirm)
            ui.onNodeWithText("Publishing opens the private RTSP preview", substring = true).assertExists()
            render("rtsp-preview")
        }
    }

    @Test fun changingDraftExitsReviewAndStreamTestOnlyReturnsDimensions() = open {
        tap("Streams and sensors")
        tap("Test main file")
        ui.awaitContent(app.getString(R.string.setup_size, "main", "Local video file", "main", 640, 480))
        tap("Analyze microphone sounds")
        tap("Knock")
        tap(back)
        preview()
        tap(back)
        ui.onNodeWithText(confirm).assertDoesNotExist()
        assertTrue(changes.last().getValue("draft").jsonObject.getValue("listen").jsonPrimitive.boolean)
        tap(scope)
        render("profile")
        tap(back)
        tap("Pause shadow processing")
        assertEquals(2, changes.size)
        ui.onNodeWithText("routines continue", substring = true).assertExists()
        tap("Confirm shadow pause")
        ui.awaitContent("Revision 4 · Shadow processing paused")
        ui.onNodeWithText(app.getString(R.string.setup_pause_saved)).assertExists()
        assertEquals(setOf("camera","action","expected","schema_version"),changes.last().keys)
    }

    @Test fun failedWriteIsNeverRepeatedEvenWithImmediateRetryHeader() = open {
        writeStatus = 503
        preview()
        tap(confirm)
        ui.awaitContent(app.getString(R.string.setup_unknown))
        render("unknown")
        tap("Refresh")
        ui.awaitContent(scope)
        assertEquals(2,changes.size)
        ui.onNodeWithText(confirm).assertDoesNotExist()
    }

    @Test fun lostResponseAfterCommitRecoversOnReadWithoutResending() = open {
        loseReply = true
        preview()
        tap(confirm)
        ui.awaitContent(app.getString(R.string.setup_unknown))
        tap("Refresh")
        ui.awaitContent("Revision 4 · Shadow processing enabled")
        assertEquals(2, changes.size)
    }

    @Test fun matchingRevisionWithDifferentGeometryIsUnconfirmed() = open {
        ignoreEdit = true
        tap(geometry)
        tap("Add shape")
        tap(back)
        preview()
        tap(confirm)
        ui.awaitContent(app.getString(R.string.setup_unknown))
        assertEquals(2, changes.size)
    }

    @Test fun rotationCannotRestoreAReview() = open {
        preview()
        ui.awaitContent(confirm)
        recreate()
        ui.awaitContent(scope)
        ui.onNodeWithText(confirm).assertDoesNotExist()
        assertEquals(1, changes.size)
    }

    @Test fun staleReviewClearsAndRequiresFreshRead() = open {
        writeStatus = 409
        preview()
        tap(confirm)
        ui.awaitContent(app.getString(R.string.setup_conflict))
        ui.onNodeWithText("porch").assertDoesNotExist()
        revision++
        tap("Refresh")
        ui.awaitContent("Revision 4 · Shadow processing enabled")
        assertEquals(2, changes.size)
    }

    @Test fun removedGrantStopsPublishBeforeSending() = open {
        preview()
        ui.awaitContent(confirm)
        denied = true
        tap(confirm)
        ui.awaitContent(app.getString(R.string.setup_denied))
        assertEquals(1, changes.size)
        assertEquals("preview", changes.single().getValue("action").jsonPrimitive.content)
    }

    @Test fun editProfileAndRetentionPreservesBlankOverridesAndScore() = open {
        tap(scope)
        fun field(name: String, value: String) {
            ui.onNode(hasSetTextAction() and hasText(name)).performScrollTo().performTextReplacement(value)
        }
        field("Detection samples per second", "8")
        field("New profile name (optional)", "porch_day")
        tap(back)
        tap("Storage and retention")
        field("Thumbnail · seconds", "90")
        tap(back)
        preview()
        ui.awaitContent(confirm)
        val draft = changes.single().getValue("draft").jsonObject
        assertEquals("porch_day", draft.getValue("save_profile").jsonPrimitive.content)
        assertEquals(JsonNull, draft.getValue("min_score"))
        assertEquals("90", draft.getValue("retention").jsonObject["thumbnail"].toString())
        val capture = draft.getValue("capture").jsonObject
        assertEquals(setOf("detect_fps", "pre_roll_s"), capture.keys)
        assertEquals("8", capture["detect_fps"].toString())
    }

    @Test fun revokeAfterPreviewDiscardsSensitiveState() = open {
        revokeOnPreview = true
        preview()
        ui.awaitContent(app.getString(R.string.setup_denied))
        ui.onNodeWithText(confirm).assertDoesNotExist()
        ui.onNodeWithText("porch").assertDoesNotExist()
        assertEquals(1,changes.size)
    }

    @Test fun lockBackgroundAndWallModeClearReview() = open {
        preview()
        ui.awaitContent(confirm)
        moveToState(Lifecycle.State.STARTED)
        moveToState(Lifecycle.State.RESUMED)
        ui.awaitContent(scope)
        ui.onNodeWithText(confirm).assertDoesNotExist()
        lock.setKeyguardLocked(true)
        ui.mainClock.advanceTimeBy(600)
        ui.awaitContent(app.getString(R.string.setup_locked))
        lock.setKeyguardLocked(false)
        tap("Refresh")
        ui.awaitContent(scope)
        runBlocking { settings.setWallDisplayEnabled(true) }
        ui.awaitContent("Conversations")
        ui.onNodeWithText("Camera setup").assertDoesNotExist()
        assertEquals(1, changes.size)
    }

    @Test fun rejectsAnotherCamera() {
        mismatched = true
        open {
            ui.awaitContent(app.getString(R.string.vis_offline))
            ui.onNodeWithText("other").assertDoesNotExist()
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.5f)
    fun narrowRestoreCannotReopenBlockedInputs() = open {
        blocked = true
        ui.awaitContent(scope)
        render("narrow")
        tap("Compare and restore")
        tap("Current draft")
        ui.onNodeWithText("Revision 2").performClick()
        tap(back)
        preview()
        ui.awaitContent(app.getString(R.string.setup_blocked))
        ui.onNodeWithText(confirm).assertDoesNotExist()
        assertFalse("draft" in changes.single())
        assertEquals("2", changes.single()["restore"].toString())
    }

    @Test fun geometryKeepsIndependentPlanesNamesAndUndo() {
        val drawing = Drawing(Geometry(emptyList(), emptyList(), emptyList()))
        for (type in ShapeType.entries) {
            drawing.choose(type)
            drawing.add()
            drawing.move(0.7,0.15)
            assertTrue(drawing.valid)
            drawing.delete()
            drawing.undo()
            assertEquals(listOf(0.7,0.15), drawing.selected!!.vertices.first())
        }
        assertEquals(1,drawing.geometry.masks.size)
        assertEquals(2,drawing.geometry.lines.single().vertices.size)
        drawing.replace(drawing.selected!!.copy(id="*"))
        assertFalse(drawing.valid)
    }
}
