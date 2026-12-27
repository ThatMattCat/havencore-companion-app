package ai.havencore.companion

import ai.havencore.companion.net.TodayApi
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
    private val image = "9f7ae057-c82b-4186-9b8c-28ddcc944c34"
    private val root = "/api/companion/pairing"
    private val cameras = "$root/cameras"
    private val current = "$cameras/camera.entry/snapshot"
    private val people = "$root/people"
    private val added = "bf9ff982-c330-49d3-9797-2706547ce5c2"
    private val gallery = "$people/$id/gallery/v1"
    private val proof = "ab".repeat(32)
    private lateinit var crop: String
    @Volatile private var loseReply = false
    private val requests = ConcurrentLinkedQueue<RecordedRequest>()
    private val privateRequests get() = requests.filter { req ->
        listOf(cameras, people).any { req.path!!.startsWith(it) }
    }
    private val writes get() = privateRequests.filter { it.method == "POST" }
    private val gate = CountDownLatch(1)
    private val now = "2026-12-20T15:20:00Z"
    private val person = """{"id":"$id","name":"Taylor","access_level":"resident","image_count":1,
        "created_at":"$now"}"""
    private val profile = person.dropLast(1) + ""","notes":"Synthetic profile","images":[{"id":"$image",
        "is_primary":true,"source":"upload","quality_score":0.96,"created_at":"$now"}]}"""
    private val entry = "Front entry"
    private val cameraPage = """{"cameras":[{"entity":"camera.entry","name":"$entry","available":true,
        "sensor":"binary_sensor.entry_person","zone":"Porch"},{"entity":"camera.garden","name":"Garden path",
        "zone":"Back garden","available":true},{"entity":"camera.garage","name":"Garage","available":false}]}"""
    @Volatile private var status = 0
    @Volatile private var imageStatus = 0
    @Volatile private var wrongId = false
    @Volatile private var readOnly = false
    @Volatile private var olderServer = false
    @Volatile private var holdImage = false
    @Volatile private var corrupt = false

    private fun RecordedRequest.json() = Json.parseToJsonElement(body.clone().readUtf8()).jsonObject
    private fun response(request: RecordedRequest): String {
        val path = request.path!!
        return when {
            path == cameras -> cameraPage
            path == people -> """{"people":[$person,{"id":"$other","name":"River","access_level":"guest",
                "image_count":0,"created_at":"$now"}]}"""
            path == "$people/$id" -> profile
            path == "$people/$other" -> """{"id":"$other","name":"River","access_level":"guest",
                "image_count":0,"created_at":"$now"}"""
            path == gallery && request.method == "GET" -> {
                // A server that still has the detection pipeline also sends these fields.
                val older = if (olderServer) ""","can_review":true,"cameras":{"camera.hall":1},
                    "suggestions":[{"detection_id":"$other","revision":7,"camera":"camera.hall",
                    "review_state":"confirmed","captured_at":"$now","reason":"weak_match",
                    "conditions":{"angle":"left","lighting":"ir","outdoor":false,"hat":null}}]""" else ""
                """{"person_id":"$id","capture_cameras":${if (readOnly) "[]" else """["camera.entry"]"""},
                    "images":[{"id":"$image","source":"upload","automatic":false,"is_primary":true,"available":true,
                    "camera":null,"conditions":{"angle":"front","lighting":"day","outdoor":null,"hat":false}}],
                    "coverage":{"front":1,"day":1,"left":0,"right":0,"ir":0,"outdoor":0,"hat":0},
                    "missing":["left","right","ir","outdoor","hat"]$older}"""
            }
            path == gallery -> {
                val body = request.json()
                val fields = when (body.getValue("action").jsonPrimitive.content) {
                    "capture" -> ""","proof":"$proof","crop_jpeg":"$crop","ttl_seconds":60,
                        "conditions":{"angle":"left","lighting":"day","outdoor":true,"hat":${body["hat"]}}"""
                    "save_reference" -> ""","reference_id":"${if (wrongId) image else added}""""
                    "discard" -> ""
                    else -> error("Unexpected gallery command")
                }
                """{"action":${body["action"]},"person_id":"$id","camera":${body["camera"]},
                    "sample_id":${body["sample_id"]}$fields}"""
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
                if (listOf(cameras, people).none { path.startsWith(it) }) return MockResponse().setResponseCode(404)
                if (request.getHeader("Authorization") != "Bearer synthetic") return MockResponse().setResponseCode(401)
                val photo = path.endsWith("/snapshot") || "/images/" in path
                if (photo && holdImage) gate.await(15, TimeUnit.SECONDS)
                val failure = when {
                    status != 0 -> status
                    photo -> imageStatus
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
            it.path == "/leak" || it.path!!.startsWith("/api/face") || it.path!!.startsWith("/api/cameras") ||
                it.path!!.startsWith("$root/detections")
        })
        assertTrue(requests.none { !it.path!!.startsWith("$root/") && it.getHeader("Authorization") != null })
        assertTrue(writes.all { it.path == gallery })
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
        assertTrue(privateRequests.none { it.path!!.startsWith(people) })
        icon("Close")
        icon("Back")
        await("Find a destination")
        onActivity { assertEquals(0, it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) }
    }

    @Test fun onlyCamerasEventsAndProfilesAreOffered() {
        // Pins saved by a version that still had the face history and review pages.
        runBlocking { settings.editHomePins(url) { listOf("Detections", "Unknowns", "People") } }
        open("People and profiles") {
            await("Find a person")
            for (tab in listOf("Cameras", "Events", "Profiles")) ui.onNode(hasText(tab) and isSelectable()).assertExists()
            for (tab in listOf("Faces", "Review")) ui.onNode(hasText(tab) and isSelectable()).assertDoesNotExist()
            icon("Back")
            for (gone in listOf("Face events", "Needs review")) {
                ui.onNode(hasSetTextAction()).performTextReplacement(gone)
                await("No matches")
            }
            ui.onNode((hasText("Home") or hasContentDescription("Home")) and isSelectable()).performClick()
            await("Pinned")
            ui.onNodeWithContentDescription("Unpin People and profiles from Home").assertExists()
            ui.onAllNodes(hasContentDescription("Unpin", substring = true)).assertCountEquals(1)
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.5f)
    fun narrowTabsAndCaptureByKeyboard() = tabsAndCaptureByKeyboard("narrow")

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun wideTabsAndCaptureByKeyboard() = tabsAndCaptureByKeyboard("wide")

    @OptIn(ExperimentalTestApi::class)
    private fun tabsAndCaptureByKeyboard(size: String) = open("Cameras") {
        await(entry)
        ui.onNodeWithText("Profiles").focusVisibleControl()
        ui.onNodeWithText("Profiles").performKeyInput { pressKey(Key.Enter) }
        await("Known people")
        ui.onNodeWithText("Profiles").assertIsSelected()
        ui.onNodeWithText("Taylor", useUnmergedTree = true).assertReadable("Taylor")
        render("$size-people")
        openCoverage()
        for (step in listOf("Guide a new photo", "Capture one photo")) {
            ui.onNodeWithText(step).performScrollTo().assertIsDisplayed().performClick()
        }
        await(consent)
        ui.onNodeWithContentDescription(app.getString(R.string.vis_crop)).performScrollTo().assertIsDisplayed()
        ui.onNodeWithText(consent, useUnmergedTree = true).performScrollTo().assertReadable("Taylor")
        sheet("$size-capture", consent)
        ui.onNodeWithText("Discard photo").cameraEnter()
        await("Saved views")
        ui.waitUntil(5000) { writes.size == 2 }
        assertEquals(listOf("capture", "discard"), actions())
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
        assertEquals(proof, writes.last().json().getValue("proof").jsonPrimitive.content)
        assertNotEquals(writes.first().json()["sample_id"], writes.last().json()["sample_id"])
    }

    @Test fun backgroundDropsCapture() = open("People and profiles") {
        openCoverage()
        tap("Guide a new photo")
        tap("Capture one photo")
        await(consent)
        tap(consent)
        moveToState(Lifecycle.State.CREATED)
        moveToState(Lifecycle.State.RESUMED)
        await("Find a person")
        ui.onNodeWithText(consent).assertDoesNotExist()
        assertTrue(actions().none { it == "save_reference" })
    }

    @Test @Config(qualifiers = "en-rUS-w768dp-h1024dp-mdpi")
    fun guidedReadOnlyShowsCoverageWithoutActions() {
        runBlocking { settings.setDynamicColor(true) }
        readOnly = true
        open("People and profiles") {
            openCoverage()
            sheet("read-coverage", "Saved views")
            ui.onNodeWithText("Guide a new photo").assertDoesNotExist()
            await(app.getString(R.string.gallery_no_access))
            assertTrue(writes.isEmpty())
        }
    }

    @Test fun olderServerGalleryFieldsAreIgnored() {
        olderServer = true
        open("People and profiles") {
            openCoverage()
            await("Missing views · Left, Right, Infrared, Outdoors, Hat")
            ui.onNodeWithText("Guide a new photo").assertExists()
            ui.onNodeWithText("camera.hall").assertDoesNotExist()
            assertTrue(privateRequests.any { it.path == gallery } && writes.isEmpty())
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

    @Test fun guidedLostSaveDoesNotRetry() = open("People and profiles") {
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

    @Test fun profilesAndReferencePhotos() = open("People and profiles") {
        await("Find a person")
        assertEquals(listOf(people), privateRequests.map { it.path })
        render("people")
        onActivity { assertTrue(it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) }
        tap("Taylor")
        await("Synthetic profile")
        photo()
        ui.onNodeWithContentDescription("Reference photo").assertExists()
        sheet("profile", "Synthetic profile")
        icon("Close")
        tap("River")
        await("Reference photos · 0")
        ui.onNodeWithContentDescription("Reference photo").assertDoesNotExist()
        assertEquals(1, privateRequests.count { "/images/" in it.path!! })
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

    @Test fun backgroundClearsProfileBeforeRecheckingAccess() = open("People and profiles") {
        await("Taylor")
        tap("Taylor")
        await("Synthetic profile")
        photo()
        moveToState(Lifecycle.State.CREATED)
        status = 403
        moveToState(Lifecycle.State.RESUMED)
        await(app.getString(R.string.vis_people_denied))
        ui.onNodeWithText("Synthetic profile").assertDoesNotExist()
        ui.onNodeWithContentDescription("Reference photo").assertDoesNotExist()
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
    fun cameraNightAndProfilesTab() = open("Cameras") {
        await(entry)
        render("night")
        tap("Profiles")
        await("Find a person")
        render("dark")
        assertEquals(listOf(cameras, people), privateRequests.map { it.path })
    }

    @Test fun pairedWallNeverLoadsImagesOrHistory() {
        runBlocking { settings.setWallDisplayEnabled(true) }
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Conversations")
            ui.onNodeWithText("Cameras").assertDoesNotExist()
            assertTrue(privateRequests.isEmpty())
        }
    }

    @Test fun lockedPhoneCannotLoadProfiles() {
        val lock = shadowOf(app.getSystemService(KeyguardManager::class.java))
        lock.setIsDeviceLocked(true)
        try {
            open("People and profiles") {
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
