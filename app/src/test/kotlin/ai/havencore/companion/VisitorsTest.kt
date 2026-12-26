package ai.havencore.companion

import ai.havencore.companion.net.TodayApi
import ai.havencore.companion.ui.today.cameraTimestamp
import java.time.Instant
import java.time.format.FormatStyle
import ai.havencore.companion.pairing.*
import android.view.WindowManager
import android.app.KeyguardManager
import android.graphics.*
import java.io.ByteArrayOutputStream
import org.robolectric.Shadows.shadowOf
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h840dp-mdpi")
class VisitorsTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val settings get() = app.container.settings
    private val server = MockWebServer()
    private val url get() = server.url("/").toString().trimEnd('/')
    private val id = "c482f11a-605b-4e11-b5d0-06fc90728569"
    private val other = "ca48ea19-4835-4488-874d-b8de45d5ee86"
    private val event = "6ba9a08c-e754-4468-aa8e-0ec9fa67af18"
    private val image = "9f7ae057-c82b-4186-9b8c-28ddcc944c34"
    private val root = "/api/companion/pairing"
    private val cameras = "$root/cameras"
    private val current = "$cameras/camera.entry/snapshot"
    private val people = "$root/people"
    private val added = "bf9ff982-c330-49d3-9797-2706547ce5c2"
    private val gallery = "$people/$id/gallery/v1"
    private val events = "$root/detections"
    private val snapshot = "$events/$event/snapshot"
    private val related = "$events/$event/related/v1"
    private val cleanup = "$events/cleanup/v1"
    private val review = "$events/$event/review/v2"
    private val knownReview = "$events/$other/review/v2"
    private val evidence = "ab".repeat(32)
    private lateinit var crop: String
    @Volatile private var contributed = false
    @Volatile private var undoOnly = false
    @Volatile private var loseReply = false
    @Volatile private var badCrop = false
    @Volatile private var stalePreview = false
    private val requests = ConcurrentLinkedQueue<RecordedRequest>()
    private val privateRequests get() = requests.filter { req ->
        listOf(cameras, events, people).any { req.path!!.startsWith(it) }
    }
    private val writes get() = privateRequests.filter { it.method == "POST" }
    private val gate = CountDownLatch(1)
    private val now = "2026-12-20T15:20:00Z"
    private val person = """{"id":"$id","name":"Taylor","access_level":"resident","image_count":1,
        "last_seen":"$now","created_at":"$now"}"""
    private val unknown = """{"id":"$event","camera":"camera.entry","review_state":"auto","captured_at":"$now",
        "quality_score":0.84,"age":30,"outcome":"unknown","quality_reason":"passed_quality_floor",
        "snapshot_available":true,"review_eligible":true}"""
    @Volatile private var history: List<String>? = null
    private val legacyKnown = """{"id":"$other","camera":"camera.hall","review_state":"confirmed","captured_at":"$now",
        "person_id":"$id","person_name":"Taylor","confidence":0.94}"""
    private val known = legacyKnown.dropLast(1) + ""","outcome":"unknown","review_eligible":false,"snapshot_available":true}"""
    private val profile = person.dropLast(1) + ""","notes":"Synthetic profile","images":[{"id":"$image",
        "is_primary":true,"source":"upload","quality_score":0.96,"created_at":"$now"}]}"""
    private val entry = "Front entry"
    private val cameraPage = """{"cameras":[{"entity":"camera.entry","name":"$entry","available":true,
        "sensor":"binary_sensor.entry_person","zone":"Porch"},{"entity":"camera.garden","name":"Garden path",
        "zone":"Back garden","available":true},{"entity":"camera.garage","name":"Garage","available":false}]}"""
    @Volatile private var status = 0
    @Volatile private var imageStatus = 0
    @Volatile private var outcome = 0
    @Volatile private var wrongId = false
    @Volatile private var unexpectedReference = false
    @Volatile private var readOnly = false
    @Volatile private var reviewed = false
    @Volatile private var holdImage = false
    @Volatile private var holdReview = false
    @Volatile private var corrupt = false

    private fun RecordedRequest.json() = Json.parseToJsonElement(body.clone().readUtf8()).jsonObject
    private fun response(request: RecordedRequest): String {
        val path = request.path!!
        return when {
            path == cleanup -> {
                val body = request.json()
                """{"scope":${body["scope"]},"camera":${body["camera"]},"events":2,"ignored":2,"snapshots":1,"no_face":0}"""
            }
            path == "$related?group_revision=$evidence" -> {
                val items = listOf(event,other,image).map {
                    """{"id":"$it","camera":"camera.entry","captured_at":"$now","revision":7,
                        "review_state":"auto","evidence_id":"$evidence","crop_jpeg":"$crop"}"""
                }
                """{"token":"$id","items":[${items.joinToString()}]}"""
            }
            path == related -> {
                val items = request.json().getValue("items").jsonArray
                items.joinToString(prefix = "[", postfix = "]") {
                    val command = it.jsonObject.getValue("command").jsonObject
                    val undo = command.getValue("action").jsonPrimitive.content == "undo"
                    """{"id":${it.jsonObject["id"]},"revision":${if (undo) 9 else 8},"action":${command["action"]},
                        "review_state":"${if (undo) "auto" else "confirmed"}","request_id":${command["request_id"]},
                        "person_id":${if (undo) JsonNull else JsonPrimitive(id)},
                        "person_name":${if (undo) JsonNull else JsonPrimitive("Taylor")},
                        "embedding_contributed":false,"removed":0,"reference_id":null,
                        "undo_request_id":${command["undo_request_id"]}}"""
                }
            }
            path == cameras -> cameraPage
            path == people -> """{"people":[$person,{"id":"$other","name":"River","access_level":"guest",
                "image_count":0,"created_at":"$now"}]}"""
            path == "$people/$id" -> profile
            path == "$people/$other" -> """{"id":"$other","name":"River","access_level":"guest",
                "image_count":0,"created_at":"$now"}"""
            path == gallery && request.method == "GET" -> {
                val suggestion = """{"detection_id":"$other","revision":7,"camera":"camera.hall",
                    "review_state":"confirmed","captured_at":"$now","reason":"weak_match",
                    "conditions":{"angle":"left","lighting":"ir","outdoor":false,"hat":null}}"""
                """{"person_id":"$id","can_review":${!readOnly},"capture_cameras":${if (readOnly) "[]" else """["camera.entry"]"""},
                    "images":[{"id":"$image","source":"upload","automatic":false,"is_primary":true,"available":true,
                    "camera":null,"conditions":{"angle":"front","lighting":"day","outdoor":null,"hat":false}}],
                    "coverage":{"front":1,"day":1,"left":0,"right":0,"ir":0,"outdoor":0,"hat":0},
                    "missing":["left","right","ir","outdoor","hat"],"suggestions":[${if (readOnly) "" else suggestion}]}"""
            }
            path == gallery && request.json()["action"] != JsonPrimitive("approve") -> {
                val body = request.json()
                val fields = when (body.getValue("action").jsonPrimitive.content) {
                    "skip" -> return """{"action":"skip","person_id":"$id","detection_id":"$other"}"""
                    "capture" -> ""","proof":"$evidence","crop_jpeg":"$crop","ttl_seconds":60,
                        "conditions":{"angle":"left","lighting":"day","outdoor":true,"hat":${body["hat"]}}"""
                    "save_reference" -> ""","reference_id":"${if (wrongId) image else added}""""
                    "discard" -> ""
                    else -> error("Unexpected gallery command")
                }
                """{"action":${body["action"]},"person_id":"$id","camera":${body["camera"]},
                    "sample_id":${body["sample_id"]}$fields}"""
            }
            path == review || path == knownReview || path == gallery -> {
                val named = path == knownReview || path == gallery
                val row = if (named) other else event
                val current = if (named) """"person_id":"$id","person_name":"Taylor","review_state":"confirmed""""
                    else """"person_id":null,"person_name":null,"review_state":"auto""""
                val actions = when {
                    undoOnly -> """"undo""""
                    contributed -> """"correct","dismiss""""
                    named -> """"correct","dismiss","add_reference""""
                    else -> """"label","dismiss""""
                }
                val imageFields = if (undoOnly) """"crop_jpeg":null,"evidence_id":null"""
                    else """"crop_jpeg":"${if (badCrop) "/9j/2Q==" else crop}","evidence_id":"$evidence""""
                val undo = if (undoOnly)
                    """{"request_id":"$image","action":"dismiss","person_id":"$id","person_name":"Taylor","review_state":"auto"}"""
                    else "null"
                if (request.method == "GET") {
                    val fields = if (undoOnly) current.replace("auto", "rejected") else current
                    return """{"id":"${if (stalePreview) id else row}","revision":7,$fields,
                        "embedding_contributed":$contributed,"actions":[$actions],$imageFields,"undo":$undo}"""
                }
                reviewed = true
                val body = if (path == gallery) request.json().getValue("command").jsonObject else request.json()
                val action = body.getValue("action").jsonPrimitive.content
                val target = when (action) {
                    "dismiss" -> """"person_id":null,"person_name":null,"review_state":"rejected""""
                    "correct" -> """"person_id":"$other","person_name":"River","review_state":"confirmed""""
                    "add_reference" -> current
                    "undo" -> """"person_id":"$id","person_name":"Taylor","review_state":"auto""""
                    else -> """"person_id":"${if (wrongId) other else id}","person_name":${body["name"] ?: JsonPrimitive("Taylor")},"review_state":"confirmed""""
                }
                val reference = action == "add_reference" || unexpectedReference
                """{"id":"$row","request_id":${body["request_id"]},"action":"$action","revision":8,
                    "embedding_contributed":$reference,"reference_id":${if (reference) JsonPrimitive(if (path == gallery) added else image) else JsonNull},
                    "removed":${if (contributed) 1 else 0},"undo_request_id":${body["undo_request_id"]},$target}"""
            }
            path.startsWith("$events?") -> {
                val rows = history ?: listOfNotNull(
                    unknown.takeUnless { reviewed || "state=" in path && "state=auto" !in path },
                    known.takeUnless { "unknowns=true" in path || "state=" in path && "state=confirmed" !in path },
                )
                """{"events":[${rows.joinToString()}],"can_review":${!readOnly},"cameras":["camera.entry","camera.hall"]}"""
            }
            else -> error("Unexpected request")
        }
    }

    @Before fun setup() {
        val jpeg = syntheticDoorway()
        crop = java.util.Base64.getEncoder().encodeToString(syntheticDoorway(faceOnly = true))
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val host = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        val client = OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
        val key = KeyGenerator.getInstance("AES").generateKey()
        server.useHttps(host.sslSocketFactory(), false)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                val path = request.path!!
                if (listOf(cameras, people, events).none { path.startsWith(it) }) return MockResponse().setResponseCode(404)
                if (request.getHeader("Authorization") != "Bearer synthetic") return MockResponse().setResponseCode(401)
                val photo = path.endsWith("/snapshot") || "/images/" in path
                if (photo && holdImage || path == review && holdReview) gate.await(15, TimeUnit.SECONDS)
                val failure = when {
                    status != 0 -> status
                    photo -> imageStatus
                    path == review || path == knownReview || path == related -> outcome
                    else -> 0
                }
                if (failure != 0) return MockResponse().setResponseCode(failure).setBody("private error")
                    .addHeader("Retry-After", "0").addHeader("Location", "$url/leak")
                if (photo) return MockResponse().setHeader("Content-Type", "image/jpeg")
                    .setBody(okio.Buffer().write(if (corrupt) byteArrayOf(0, 1) else jpeg))
                val result = response(request)
                if (loseReply && request.method == "POST") return MockResponse()
                    .setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
                return MockResponse().setBody(result)
            }
        }
        server.start()
        val store = PairingStore(folder.root) { key }
        store.save(Pairing(url, id, "Phone", "synthetic"))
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
        assertTrue(requests.none {
            it.path == "/leak" || it.path!!.startsWith("/api/face") || it.path!!.startsWith("/api/cameras")
        })
        assertTrue(requests.none { !it.path!!.startsWith("$root/") && it.getHeader("Authorization") != null })
        assertTrue(writes.all { it.path!!.endsWith("/review/v2") || it.path == related || it.path == cleanup || it.path == gallery })
        assertTrue(privateRequests.all { it.getHeader("Cache-Control") == "no-store" })
    }

    private fun tap(text: String) {
        ui.waitForIdle()
        ui.onAllNodesWithText(text).onLast().performClick()
        ui.waitForIdle()
    }
    private fun icon(text: String) = ui.onAllNodesWithContentDescription(text).onLast().performClick()
    private fun await(text: String) {
        try {
            ui.awaitContent(text)
        } catch (timeout: ComposeTimeoutException) {
            val roots = ui.onAllNodes(isRoot())
            val trees = roots.fetchSemanticsNodes().indices.joinToString { roots[it].printToString() }
            throw AssertionError("Waiting for $text. Requests ${privateRequests.map { it.path }}. $trees", timeout)
        }
    }
    private fun photo() = ui.waitUntil(8000) {
        shadowOf(android.os.Looper.getMainLooper()).idle()
        Snapshot.sendApplyNotifications()
        ui.onAllNodesWithContentDescription("Enlarge photo").fetchSemanticsNodes().isNotEmpty()
    }
    private fun ActivityScenario<MainActivity>.render(name: String) {
        ui.waitForIdle()
        onActivity { renderScreen(name, it, "hc16") }
        Snapshot.sendApplyNotifications()
    }
    private fun sheet(name: String, title: String) {
        val root = ui.onAllNodesWithText(title).onLast().fetchSemanticsNode().root as androidx.compose.ui.platform.ViewRootForTest
        ui.runOnIdle { renderView(name, root.view, "hc16") }
    }
    private fun open(name: String, block: ActivityScenario<MainActivity>.() -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val more = (hasText("More") or hasContentDescription("More")) and isSelectable()
            ui.waitUntil(8000) {
                shadowOf(android.os.Looper.getMainLooper()).idle()
                ui.onAllNodes(more).fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(privateRequests.isEmpty())
            ui.onNode(more).performClick()
            ui.onNode(hasSetTextAction()).performTextReplacement(name)
            if (name == "Cameras") scenario.render("shortcut")
            tap(name)
            scenario.block()
        }
    }
    private fun preview() {
        await("Review face")
        tap("Review face")
        ui.waitUntil(8000) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Snapshot.sendApplyNotifications()
            ui.onAllNodesWithContentDescription(app.getString(R.string.vis_crop)).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithContentDescription("Saved detection photo").assertDoesNotExist()
    }

    private fun identify() {
        await("Unmatched face")
        tap("Unmatched face")
        preview()
        await("Identify person")
        tap("Identify person")
        await("New profile")
        tap("Taylor")
        await("Save label")
    }

    private fun activity(index: Int, fields: String, state: String = "auto") =
        """{"id":"00000000-0000-0000-0000-${index.toString().padStart(12, '0')}","camera":"camera.entry",
            "captured_at":"$now","review_state":"$state",$fields}"""

    private fun noActions() {
        ui.onNodeWithText("Identify person").assertDoesNotExist()
        ui.onNodeWithText("Ignore event").assertDoesNotExist()
        assertTrue(writes.isEmpty())
    }

    private fun grouped(block: ActivityScenario<MainActivity>.() -> Unit) {
        val raw = syntheticDoorway(faceOnly = true)
        val thumb = Bitmap.createScaledBitmap(BitmapFactory.decodeByteArray(raw,0,raw.size), 96,96,true)
        val encoded = ByteArrayOutputStream().also { thumb.compress(Bitmap.CompressFormat.JPEG,90,it) }
        val jpeg = java.util.Base64.getEncoder().encodeToString(encoded.toByteArray())
        history = listOf(unknown.dropLast(1) + ""","revision":7,"appearances":3,"group_revision":"$evidence","thumb_jpeg":"$jpeg"}""")
        open("Needs review") {
            await("Photos available · 3")
            ui.onNodeWithContentDescription("Best face crop").assertExists()
            render("groups")
            tap("Unmatched face")
            await("Related appearances")
            assertTrue(privateRequests.none { it.path!!.startsWith(related) })
            tap("Related appearances")
            await("Selected · 1 / Excluded · 2")
            block()
        }
    }

    @Test fun optInRelatedExclusionsAndUndo() = grouped {
        ui.onAllNodes(isToggleable())[1].performClick()
        await("Selected · 2 / Excluded · 1")
        sheet("related", "Related appearances")
        ui.onNodeWithText("Taylor").performScrollTo().assertIsDisplayed().performClick()
        await("Confirm changes")
        assertTrue(writes.isEmpty())
        tap("Confirm changes")
        await("Undo selected reviews")
        val selected = writes.single().json().getValue("items").jsonArray
        assertEquals(listOf(event,other), selected.map { it.jsonObject.getValue("id").jsonPrimitive.content })
        tap("Undo selected reviews")
        await(app.getString(R.string.vis_undone))
        val undo = writes.last().json().getValue("items").jsonArray
        assertEquals(2, writes.size)
        assertEquals(selected.map { it.jsonObject["command"]!!.jsonObject["request_id"] },
            undo.map { it.jsonObject["command"]!!.jsonObject["undo_request_id"] })
    }

    @Test fun staleRelatedClearsAllCropsAndDoesNotRetry() = grouped {
        tap("Ignore selected")
        await("Confirm changes")
        outcome = 409
        tap("Confirm changes")
        await(app.getString(R.string.vis_changed))
        ui.onAllNodesWithContentDescription(app.getString(R.string.vis_crop)).assertCountEquals(0)
        ui.onNodeWithContentDescription("Best face crop").assertDoesNotExist()
        assertEquals(1,writes.size)
    }

    @Test fun relatedRevocationOnResume() = grouped {
        moveToState(Lifecycle.State.CREATED)
        status = 403
        moveToState(Lifecycle.State.RESUMED)
        await(app.getString(R.string.vis_people_denied))
        ui.onAllNodesWithContentDescription(app.getString(R.string.vis_crop)).assertCountEquals(0)
        assertTrue(writes.isEmpty())
    }

    @Test fun scopedCleanupHasNoApply() = open("Needs review") {
        await("Preview cleanup")
        tap("Preview cleanup")
        await("Ignored only")
        tap("camera.entry")
        await("Events · 2\nIgnored · 2\nWithout a face · 0\nSnapshot paths · 1")
        tap("All unlinked activity")
        await("Events · 2\nIgnored · 2\nWithout a face · 0\nSnapshot paths · 1")
        sheet("cleanup", "Preview cleanup")
        assertEquals(3,writes.size)
        assertTrue(writes.all { it.path == cleanup })
        assertEquals("all_unknowns",writes.last().json()["scope"]!!.jsonPrimitive.content)
        assertEquals("camera.entry",writes.last().json()["camera"]!!.jsonPrimitive.content)
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.5f)
    fun narrowReviewKeyboardCancel() = reviewKeyboardCancel("narrow")

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun wideReviewKeyboardCancel() = reviewKeyboardCancel("wide")

    @OptIn(ExperimentalTestApi::class)
    private fun reviewKeyboardCancel(size: String) = open("Face events") {
        await("Recent face events")
        ui.onNodeWithText("Faces").assertIsSelected()
        ui.onNodeWithText("Review").focusVisibleControl()
        ui.onNodeWithText("Review").performKeyInput { pressKey(Key.Enter) }
        await("Unmatched faces")
        await("Unmatched face")
        ui.onNodeWithText("Review").assertIsSelected()
        val time = cameraTimestamp(Instant.parse(now), FormatStyle.SHORT)
        ui.onNodeWithText(time, substring = true, useUnmergedTree = true).assertReadable(time.substringAfterLast(", "))
        render("$size-inbox")
        identify()
        ui.onNodeWithContentDescription(app.getString(R.string.vis_crop)).performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Save label").cameraFocus()
        ui.onNodeWithText("Save label", useUnmergedTree = true).assertReadable("Save label")
        ui.onNodeWithText("Selected profile", substring = true, useUnmergedTree = true).assertReadable("Taylor")
        sheet("$size-crop", "Save label")
        ui.onNodeWithText("Cancel").cameraEnter()
        await("Identify person")
        assertTrue(writes.isEmpty())
    }

    @Test fun mixedHistoryAndReview() {
        history = listOf(
            activity(1, """"outcome":"no_face","quality_reason":"not_detected","review_eligible":false,"snapshot_available":true"""),
            unknown,
            known,
            activity(2, """"outcome":"no_face","quality_reason":"below_quality_floor","snapshot_available":false,"review_eligible":false"""),
            activity(3, """"outcome":"identified","snapshot_available":false,"review_eligible":false"""),
            activity(4, """"outcome":"uncertain","snapshot_available":true,"review_eligible":false"""),
            activity(5, """"outcome":"unknown","snapshot_available":true,"review_eligible":false"""),
            activity(6, """"outcome":"unknown","snapshot_available":false,"review_eligible":true"""),
            activity(7, """"outcome":"unknown","snapshot_available":true,"review_eligible":true""", "rejected"),
        )
        open("Face events") {
            await("Events shown · 9 | Needs review · 1")
            ui.onNodeWithText(app.getString(R.string.vis_source)).assertExists()
            render("mixed")
            await("Taylor")
            tap("Face quality too low")
            await("Photo unavailable")
            sheet("unavailable", "Photo unavailable")
            assertTrue(privateRequests.none { it.path!!.endsWith("/snapshot") })
            noActions()
            icon("Close")
            tap("No face detected")
            photo()
            noActions()
            icon("Close")
            tap("Review")
            await("Faces shown · 1")
            ui.onAllNodesWithText("Unmatched face").assertCountEquals(1)
            ui.onNodeWithText("Taylor").assertDoesNotExist()
            assertTrue(privateRequests.any { it.path == "$events?limit=100&unknowns=true&grouped=true" })
            tap("Unmatched face")
            preview()
            await("Identify person")
            assertEquals(review, privateRequests.last().path)
        }
    }

    @Test fun olderServerKeepsActivityWithoutAssumingReviewRights() {
        history = listOf(
            activity(1, """"quality_score":0,"confidence":null"""),
            activity(2, """"quality_score":0.8,"confidence":null"""),
            legacyKnown,
        )
        open("Face events") {
            await("Events shown · 3 | Needs review · 0")
            await("No usable face")
            await("Taylor")
            tap("Uncertain identity")
            photo()
            noActions()
            icon("Close")
            tap("Review")
            await("Faces shown · 0")
            await(app.getString(R.string.vis_legacy))
            ui.onNodeWithText("Unmatched face").assertDoesNotExist()
        }
    }

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun explicitIneligibilityStillAllowsInspection() {
        runBlocking { settings.setDynamicColor(true) }
        history = listOf(activity(1, """"outcome":"unknown","snapshot_available":true,"review_eligible":false"""))
        open("Face events") {
            await("Events shown · 1 | Needs review · 0")
            render("ineligible")
            tap("Unmatched face")
            photo()
            noActions()
            sheet("inspected", "Activity only")
        }
    }

    @Test fun failedPhotoBlocksBothActionsAndUpdatesCount() {
        imageStatus = 410
        open("Needs review") {
            await("Faces shown · 1")
            tap("Unmatched face")
            await("Photo unavailable")
            noActions()
            icon("Close")
            await("Faces shown · 0")
            await(app.getString(R.string.vis_retry_photos))
            imageStatus = 0
            icon("Refresh")
            await("Faces shown · 1")
            tap("Unmatched face")
            preview()
            await("Ignore event")
            assertTrue(writes.isEmpty())
        }
    }

    @Test fun onDemandCurrentFrameAndNoFallback() = open("Cameras") {
        await(entry)
        assertEquals(listOf(cameras), privateRequests.map { it.path })
        render("light")
        onActivity { assertTrue(it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) }
        ui.onNodeWithText("Garage").assertIsNotEnabled()
        tap(entry)
        await("Request new snapshot")
        sheet("snapshot", entry)
        icon("Enlarge photo")
        icon("Fit photo")
        imageStatus = 307
        tap("Request new snapshot")
        await(app.getString(R.string.vis_offline))
        ui.onNodeWithContentDescription("Camera snapshot").assertDoesNotExist()
        assertEquals(2, privateRequests.count { it.path == current })
        assertTrue(privateRequests.none { it.path!!.startsWith(events) })
        icon("Close")
        icon("Back")
        await("Find a destination")
        onActivity { assertEquals(0, it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) }
    }

    @Test @Config(qualifiers = "+night")
    fun unknownReviewRequiresExplicitConfirmation() = open("Needs review") {
        await("Unmatched face")
        render("dark")
        identify()
        sheet("confirm", "Save label")
        tap("Cancel")
        assertTrue(writes.isEmpty())
        await("Identify person")
        sheet("event", "Identify person")
        tap("Identify person")
        await("Taylor")
        tap("Taylor")
        holdReview = true
        tap("Save label")
        await(app.getString(R.string.vis_saving))
        gate.countDown()
        await(app.getString(R.string.vis_labeled))
        await("No faces to review")
        val body = writes.single().json()
        assertEquals("label", body["action"]!!.jsonPrimitive.content)
        assertEquals(7, body["expected_revision"]!!.jsonPrimitive.int)
        assertEquals(evidence, body["evidence_id"]!!.jsonPrimitive.content)
        java.util.UUID.fromString(body.getValue("request_id").jsonPrimitive.content)
        assertNull(body["undo_request_id"])
        assertEquals(id, body["person_id"]!!.jsonPrimitive.content)
        assertNull(body["name"])
    }

    @Test fun wrongMatchRetractsReferenceWithoutLearning() {
        contributed = true
        open("Face events") {
            await("Taylor")
            tap("Taylor")
            preview()
            await("Correct name")
            ui.onNodeWithText("Add reference photo").assertDoesNotExist()
            tap("Correct name")
            await("River")
            tap("River")
            await("Label as River?")
            sheet("correct", "Label as River?")
            assertTrue(writes.isEmpty())
            tap("Save label")
            await(app.getString(R.string.vis_retracted))
            assertEquals(knownReview, writes.single().path)
            val body = writes.single().json()
            assertEquals("correct", body.getValue("action").jsonPrimitive.content)
            assertEquals(other, body.getValue("person_id").jsonPrimitive.content)
            assertEquals(evidence, body.getValue("evidence_id").jsonPrimitive.content)
        }
    }

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun learningIsSeparateAndUsesTheCurrentProfile() {
        runBlocking { settings.setDynamicColor(true) }
        open("Face events") {
            await("Taylor")
            tap("Taylor")
            preview()
            await("Add reference photo")
            sheet("options", "Add reference photo")
            tap("Add reference photo")
            await("Add a reference for Taylor?")
            assertTrue(writes.isEmpty())
            sheet("learn", "Add a reference for Taylor?")
            tap("Add reference photo")
            await(app.getString(R.string.vis_enrolled))
            val body = writes.single().json()
            assertEquals("add_reference", body.getValue("action").jsonPrimitive.content)
            assertEquals(id, body.getValue("person_id").jsonPrimitive.content)
            assertNull(body["name"])
        }
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1080dp-night-mdpi")
    fun undoIgnoredMatchWithoutPhoto() {
        undoOnly = true
        history = listOf(unknown.replace("auto", "rejected").replace("true", "false"))
        open("Face events") {
            await("Unmatched face")
            tap("Unmatched face")
            await("Check for undo")
            tap("Check for undo")
            await("Undo last review")
            noActions()
            tap("Undo last review")
            await("Confirm undo")
            ui.onNodeWithText("Restore Taylor", substring = true).assertExists()
            sheet("undo", "Confirm undo")
            tap("Confirm undo")
            await(app.getString(R.string.vis_undone))
            val body = writes.single().json()
            assertEquals("undo", body.getValue("action").jsonPrimitive.content)
            assertEquals(image, body.getValue("undo_request_id").jsonPrimitive.content)
            assertNull(body["person_id"])
            assertNull(body["evidence_id"])
        }
    }

    @Test fun invalidPreviewsNeverEnableLegacyConfirmation() = open("Needs review") {
        for (case in listOf("old", "stale", "broken")) {
            outcome = if (case == "old") 404 else 0
            stalePreview = case == "stale"
            badCrop = case == "broken"
            await("Unmatched face")
            tap("Unmatched face")
            await("Review face")
            tap("Review face")
            await(app.getString(R.string.vis_preview_failed))
            noActions()
            tap("Retry")
        }
    }

    @Test fun reviewGrantLostOnSubmitClearsCrop() = open("Needs review") {
        identify()
        outcome = 403
        tap("Save label")
        await(app.getString(R.string.vis_people_denied))
        ui.onNodeWithContentDescription(app.getString(R.string.vis_crop)).assertDoesNotExist()
        assertEquals(1, writes.size)
    }

    @Test fun lostReplyAfterCommitRefreshesWithoutPostingAgain() = open("Needs review") {
        identify()
        loseReply = true
        tap("Save label")
        await(app.getString(R.string.vis_uncertain))
        tap("Refresh")
        await("No faces to review")
        assertEquals(1, writes.size)
    }

    @Test fun unexpectedLearningIsNotAValidLabelReceipt() = open("Needs review") {
        identify()
        unexpectedReference = true
        tap("Save label")
        await(app.getString(R.string.vis_uncertain))
        ui.onNodeWithText(app.getString(R.string.vis_enrolled)).assertDoesNotExist()
        assertEquals(1, writes.size)
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-mdpi", fontScale = 1.3f)
    fun longNewNameKeepsPreviewAndCancelReachable() = open("Needs review") {
        await("Unmatched face")
        tap("Unmatched face")
        preview()
        tap("Identify person")
        await("New profile")
        tap("New profile")
        val name = "Morgan " + "Longname".repeat(5)
        ui.onNode(hasSetTextAction()).performTextReplacement(name)
        tap("Review identity")
        await("Create a profile for $name?")
        ui.onNodeWithContentDescription(app.getString(R.string.vis_crop)).performScrollTo().assertIsDisplayed()
        sheet("long-name", "Save label")
        ui.onNodeWithText("Cancel").performScrollTo().assertIsDisplayed().performClick()
        await("Identify person")
        assertTrue(writes.isEmpty())
    }

    @Test fun newIdentitySendsOnlyName() = open("Needs review") {
        await("Unmatched face")
        tap("Unmatched face")
        preview()
        await("Identify person")
        tap("Identify person")
        await("New profile")
        tap("New profile")
        ui.onNode(hasSetTextAction()).performTextReplacement("  ")
        ui.onNodeWithText("Review identity").assertIsNotEnabled()
        ui.onNode(hasSetTextAction()).performTextReplacement("taylor")
        await(app.getString(R.string.vis_same_name))
        ui.onNodeWithText("Review identity").assertIsNotEnabled()
        ui.onNode(hasSetTextAction()).performTextReplacement("  Morgan  ")
        tap("Review identity")
        await("Create a profile for Morgan?")
        assertTrue(writes.isEmpty())
        tap("Save label")
        await(app.getString(R.string.vis_labeled))
        val body = writes.single().json()
        assertNull(body["person_id"])
        assertEquals("Morgan", body["name"]!!.jsonPrimitive.content)
    }

    @Test fun noReplayAfterUncertainResult() = open("Needs review") {
        identify()
        outcome = 503
        tap("Save label")
        await(app.getString(R.string.vis_uncertain))
        tap("Refresh")
        await("Unmatched face")
        assertEquals(1, writes.size)
    }


    @Test fun mismatchedReceiptIsNotSuccess() = open("Needs review") {
        identify()
        wrongId = true
        tap("Save label")
        await(app.getString(R.string.vis_uncertain))
        ui.onNodeWithText(app.getString(R.string.vis_labeled)).assertDoesNotExist()
        assertEquals(1, writes.size)
    }

    private fun openCoverage() {
        await("Taylor")
        tap("Taylor")
        await("Synthetic profile")
        tap("Reference coverage")
        await("Saved views")
    }

    private val consent = "I have permission to save this full photo to recognize Taylor."
    private fun actions() = writes.map { it.json().getValue("action").jsonPrimitive.content }

    @Test fun guidedCaptureIsVoluntaryAndDiscardCannotSave() = open("People and profiles") {
        openCoverage()
        await("Missing views · Left, Right, Infrared, Outdoors, Hat")
        sheet("coverage", "Saved views")
        tap("Guide a new photo")
        tap("Cancel")
        assertTrue(writes.isEmpty())
        tap("Guide a new photo")
        sheet("guide", "Capture one photo")
        tap("Wearing a hat")
        tap("Capture one photo")
        await(consent)
        sheet("capture", consent)
        assertTrue(writes.single().json().getValue("hat").jsonPrimitive.boolean)
        ui.onNodeWithText("Add reference photo").assertIsNotEnabled()
        tap(consent)
        tap("Discard photo")
        await("Saved views")
        ui.waitUntil(5000) { writes.size == 2 }
        assertEquals(listOf("capture", "discard"), actions())
        assertEquals(writes.first().json()["sample_id"], writes.last().json()["sample_id"])
        assertNull(writes.last().json()["proof"])
        tap("Guide a new photo")
        tap("Capture one photo")
        await(consent)
        ui.onNodeWithText("Add reference photo").assertIsNotEnabled()
        tap(consent)
        tap("Add reference photo")
        await(app.getString(R.string.vis_enrolled))
        assertEquals(listOf("capture", "discard", "capture", "save_reference"), actions())
        assertEquals(evidence, writes.last().json().getValue("proof").jsonPrimitive.content)
        assertNotEquals(writes.first().json()["sample_id"], writes.last().json()["sample_id"])
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.3f)
    fun guidedSuggestionRequiresConsentAndVerifiedReceipt() = open("People and profiles") {
        openCoverage()
        ui.onNodeWithText("camera.hall").performScrollTo().performClick()
        await(consent)
        ui.onNodeWithText("Add reference photo").assertIsNotEnabled()
        sheet("suggestion", consent)
        assertTrue(writes.isEmpty())
        tap(consent)
        ui.onNodeWithText("Add reference photo").performScrollTo().assertIsDisplayed().performClick()
        await(app.getString(R.string.vis_enrolled))
        assertEquals(listOf("approve"), actions())
        val command = writes.single().json().getValue("command").jsonObject
        assertEquals(JsonPrimitive("add_reference"), command["action"])
        assertEquals(JsonPrimitive(id), command["person_id"])
        assertEquals(JsonPrimitive(evidence), command["evidence_id"])
    }

    @Test fun guidedSkipKeepsLabelAndBackgroundDropsCapture() = open("People and profiles") {
        openCoverage()
        tap("camera.hall")
        await(consent)
        tap("Skip suggestion")
        await(app.getString(R.string.gallery_skipped))
        assertEquals(listOf("skip"), actions())
        openCoverage()
        tap("Guide a new photo")
        tap("Capture one photo")
        await(consent)
        tap(consent)
        moveToState(Lifecycle.State.CREATED)
        moveToState(Lifecycle.State.RESUMED)
        await("Find a person")
        ui.onNodeWithText(consent).assertDoesNotExist()
        assertTrue(actions().none { it == "save_reference" || it == "approve" })
    }

    @Test @Config(qualifiers = "en-rUS-w768dp-h1024dp-mdpi")
    fun guidedReadOnlyShowsCoverageWithoutActions() {
        runBlocking { settings.setDynamicColor(true) }
        readOnly = true
        open("People and profiles") {
            openCoverage()
            sheet("read-coverage", "Saved views")
            ui.onNodeWithText("Guide a new photo").assertDoesNotExist()
            ui.onNodeWithText("Suggested photos").assertDoesNotExist()
            assertTrue(writes.isEmpty())
        }
    }

    @Test fun guidedExistingReferenceCannotConfirmNewSample() = open("People and profiles") {
        openCoverage()
        tap("Guide a new photo")
        tap("Capture one photo")
        await(consent)
        tap(consent)
        wrongId = true
        tap("Add reference photo")
        await(app.getString(R.string.vis_uncertain))
        assertEquals(listOf("capture", "save_reference"), actions())
    }

    @Test fun guidedStaleSuggestionAndLostSaveDoNotRetry() = open("People and profiles") {
        openCoverage()
        stalePreview = true
        tap("camera.hall")
        await(app.getString(R.string.vis_preview_failed))
        assertTrue(writes.isEmpty())
        icon("Close")
        openCoverage()
        tap("Guide a new photo")
        tap("Capture one photo")
        await(consent)
        tap(consent)
        loseReply = true
        tap("Add reference photo")
        await(app.getString(R.string.vis_uncertain))
        assertEquals(listOf("capture", "save_reference"), actions())
    }

    @Test fun filterAndOpenLinkedProfile() = open("Face events") {
        await("Filter events")
        await("All cameras · Any status · Up to 50")
        render("timeline")
        tap("Filter events")
        tap("camera.hall")
        tap("Confirmed")
        tap("20")
        tap("Apply filters")
        await("camera.hall · Confirmed · Up to 20")
        assertTrue(privateRequests.any { it.path == "$events?camera=camera.hall&state=confirmed&limit=20" })
        tap("Taylor")
        await("Confirmed")
        tap("Taylor")
        await("Synthetic profile")
        photo()
        sheet("profile", "Synthetic profile")
        icon("Close")
        await("camera.hall · Confirmed · Up to 20")
        tap("Profiles")
        await("Find a person")
        render("people")
        onActivity { assertTrue(it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) }
        tap("River")
        await("No named sightings")
        ui.onNodeWithContentDescription("Reference photo").assertDoesNotExist()
    }

    @Test fun filterAllStatesAndLimits() = open("Face events") {
        await("Filter events")
        for ((choice, wire, limit) in listOf(
            Triple("Automatic", "auto", 100), Triple("Ignored", "rejected", 200),
            Triple("Pending", "pending", 50), Triple("Confirmed", "confirmed", 20),
        )) {
            tap("Filter events")
            tap(choice)
            tap(limit.toString())
            tap("Apply filters")
            await("All cameras · $choice · Up to $limit")
            assertEquals("$events?state=$wire&limit=$limit", privateRequests.last().path)
            if (wire in listOf("rejected", "pending")) await("No activity in this view")
        }
    }

    @Test fun separateSnapshotsNeverReuseTheLastFrame() = open("Face events") {
        await("Unmatched face")
        repeat(3) {
            imageStatus = 0
            tap("Unmatched face")
            preview()
            await("Identify person")
            icon("Close")
            imageStatus = 410
            tap("Taylor")
            await(app.getString(R.string.vis_missing))
            ui.onNodeWithContentDescription("Saved detection photo").assertDoesNotExist()
            icon("Close")
        }
        assertEquals(3, privateRequests.count { it.path == snapshot })
        assertEquals(3, privateRequests.count { it.path == "$events/$other/snapshot" })
    }

    @Test fun readOnlyAndMissingPhoto() {
        readOnly = true
        imageStatus = 410
        open("Needs review") {
            await("View only")
            tap("Unmatched face")
            await(app.getString(R.string.vis_missing))
            ui.onNodeWithText("Identify person").assertDoesNotExist()
            ui.onNodeWithText("Ignore event").assertDoesNotExist()
            imageStatus = 0
            tap("Retry")
            photo()
            ui.onNodeWithText("Identify person").assertDoesNotExist()
            assertTrue(writes.isEmpty())
        }
    }

    @Test fun deniesAndRecoversWithoutCachedPhoto() = open("Cameras") {
        await(entry)
        corrupt = true
        tap(entry)
        await(app.getString(R.string.vis_offline))
        corrupt = false
        imageStatus = 403
        tap("Retry")
        await(app.getString(R.string.vis_camera_denied))
        render("denied")
        ui.onNodeWithText(entry).assertDoesNotExist()
        imageStatus = 0
        tap("Refresh")
        await(entry)
        tap(entry)
        photo()
    }

    @Test fun backgroundClearsReviewBeforeRecheckingAccess() = open("Needs review") {
        identify()
        moveToState(Lifecycle.State.CREATED)
        status = 403
        moveToState(Lifecycle.State.RESUMED)
        await(app.getString(R.string.vis_people_denied))
        ui.onNodeWithText("Save label").assertDoesNotExist()
        ui.onNodeWithContentDescription(app.getString(R.string.vis_crop)).assertDoesNotExist()
        ui.onNodeWithContentDescription("Saved detection photo").assertDoesNotExist()
        assertTrue(writes.isEmpty())
    }

    @Test fun wallSwitchWhileImageInFlight() = open("Cameras") {
        await(entry)
        holdImage = true
        tap(entry)
        await(app.getString(R.string.vis_loading))
        ui.waitUntil(5000) { privateRequests.any { it.path == current } }
        runBlocking { settings.setWallDisplayEnabled(true) }
        await("Conversations")
        gate.countDown()
        ui.waitForIdle()
        ui.onNodeWithText(entry).assertDoesNotExist()
        ui.onNodeWithContentDescription("Camera snapshot").assertDoesNotExist()
        assertEquals(2, privateRequests.size)
    }

    @Test fun privateViewExpiresWithPhotoOpen() = open("Cameras") {
        await(entry)
        tap(entry)
        await("Request new snapshot")
        ui.mainClock.advanceTimeBy(121_000)
        await(app.getString(R.string.vis_expired))
        ui.onNodeWithContentDescription("Camera snapshot").assertDoesNotExist()
        assertEquals(1, privateRequests.count { it.path == current })
    }

    @Test @Config(qualifiers = "+night")
    fun cameraNightAndStaleReview() = open("Cameras") {
        await(entry)
        render("night")
        tap("Review")
        identify()
        outcome = 409
        tap("Save label")
        await(app.getString(R.string.vis_changed))
        assertEquals(1, writes.size)
        ui.onNodeWithText("Save label").assertDoesNotExist()
    }

    @Test fun rotationDuringReviewNeverRestoresWrite() = open("Needs review") {
        identify()
        holdReview = true
        tap("Save label")
        await(app.getString(R.string.vis_saving))
        // Let the pairing check return to Main before waiting for the held POST.
        ui.waitUntil(5000) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            writes.size == 1
        }
        recreate()
        gate.countDown()
        await("Unmatched faces")
        ui.onNodeWithText("Save label").assertDoesNotExist()
        assertEquals(1, writes.size)
    }

    @Test fun pairedWallNeverLoadsImagesOrHistory() {
        runBlocking { settings.setWallDisplayEnabled(true) }
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Conversations")
            ui.onNodeWithText("Cameras").assertDoesNotExist()
            assertTrue(privateRequests.isEmpty())
        }
    }

    @Test fun lockedPhoneCannotLoadHistory() {
        val lock = shadowOf(app.getSystemService(KeyguardManager::class.java))
        lock.setIsDeviceLocked(true)
        try {
            open("Face events") {
                ui.waitForIdle()
                assertTrue(privateRequests.isEmpty())
            }
        } finally {
            lock.setIsDeviceLocked(false)
        }
    }

    @Test fun differentOriginCannotUsePairing() {
        runBlocking { settings.update("http://localhost:1", "Other") }
        open("Cameras") {
            await(app.getString(R.string.vis_pair))
            assertTrue(privateRequests.isEmpty())
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.3f)
    fun largeTextIgnoreWithReview() = open("Needs review") {
        await("Unmatched face")
        render("narrow")
        tap("Unmatched face")
        preview()
        await("Ignore event")
        ui.onNodeWithText("Ignore event").performScrollTo().assertIsDisplayed()
        tap("Ignore event")
        await("Ignore this event?")
        sheet("ignore", "Ignore this event?")
        tap("Ignore event")
        await(app.getString(R.string.vis_ignored))
        assertEquals("dismiss", writes.single().json().getValue("action").jsonPrimitive.content)
    }

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun dynamicRefreshAndRotate() {
        runBlocking { settings.setDynamicColor(true) }
        open("Cameras") {
            await(entry)
            render("dynamic")
            tap(entry)
            photo()
            recreate()
            await(entry)
            ui.onNodeWithContentDescription("Camera snapshot").assertDoesNotExist()
            assertEquals(1, privateRequests.count { it.path == current })
        }
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun personalTabletFilters() = open("Face events") {
        await("Filter events")
        render("tablet")
        tap("Filter events")
        sheet("filters", "Apply filters")
    }
}

// Small synthetic doorway and visitor. No camera, gallery or external data.
internal fun syntheticDoorway(faceOnly: Boolean = false, coat: String = "#E4A454"): ByteArray {
    val picture = Bitmap.createBitmap(720, 432, Bitmap.Config.ARGB_8888)
    val c = Canvas(picture)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    fun rect(x: Int, y: Int, w: Int, h: Int, color: String) {
        p.color = Color.parseColor(color)
        c.drawRect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), p)
    }
    c.drawColor(Color.parseColor("#C9DCE4"))
    rect(0, 200, 720, 232, "#679985")
    rect(230, 200, 260, 232, "#B6A99B")
    for (x in listOf(70, 145, 560, 655)) {
        p.color = Color.parseColor("#275451")
        c.drawCircle(x.toFloat(), 160f, 80f, p)
    }
    rect(0, 295, 720, 137, "#968275")
    rect(0, 0, 60, 432, "#304453")
    rect(660, 0, 60, 432, "#304453")
    p.color = Color.parseColor(coat)
    c.drawRoundRect(242f, 237f, 478f, 510f, 94f, 94f, p)
    p.color = Color.parseColor("#3A4D63")
    c.drawCircle(360f, 154f, 87f, p)
    val selected = if (faceOnly) Bitmap.createBitmap(picture, 264, 58, 192, 192) else picture
    return ByteArrayOutputStream().also { selected.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
}
