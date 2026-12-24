package ai.havencore.companion

import ai.havencore.companion.net.TodayApi
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.today.prepareVisit
import ai.havencore.companion.ui.today.seekVisit
import ai.havencore.companion.ui.today.VisitClip
import ai.havencore.companion.ui.today.VisitSession
import ai.havencore.companion.ui.today.RecordingPanel
import ai.havencore.companion.ui.today.RecordingPlayback
import ai.havencore.companion.ui.theme.HavenCoreTheme
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.SemanticsActions
import ai.havencore.companion.ui.today.CameraAlertActivity
import ai.havencore.companion.push.CameraNotifications
import android.Manifest
import android.app.NotificationManager
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.media3.common.Player
import org.robolectric.Robolectric
import android.app.KeyguardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Looper
import android.view.WindowManager
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.today.timestamp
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
    private val reviewPath = "$root/$visit/reviews/$photo?camera=entry"
    private val target = id(42)
    private val proof = "f".repeat(64)
    private val clipPath = "$root/$visit/evidence/$clip?camera=entry"
    private val version = "a".repeat(64)
    private val pathRead = "$root/$visit/paths?camera=entry&version=$version"
    private val measured = """{"schema_version":1,"camera":"entry","visit_id":"$visit","path_version":"$version",
        "items":[{"member_id":"$member","anchor_id":"$first","simplified":true,"points":[
        {"ms":0,"x":0.1,"y":0.7,"start":true},{"ms":800,"x":0.32,"y":0.52,"start":false},
        {"ms":1400,"x":0.41,"y":0.22,"start":false},{"ms":2000,"x":0.75,"y":0.28,"start":true},
        {"ms":7000,"x":0.85,"y":0.65,"start":false}]}],"next":null}"""
    @Volatile private var strokes = measured
    @Volatile private var holdDetail = false
    private val detailHeld = CountDownLatch(1)
    @Volatile private var detailStatus = 200
    @Volatile private var pathStatus = 200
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
    private val offer = details.replace(""""kind":"thumbnail"""",
        """"kind":"face","review":{"revision":0,"proof":"$proof"}""")
    private val connected = details.replace(summary, """$summary,"path_version":"$version"""")
    private val imageFree = connected.substringBefore("\"evidence\"") + """"evidence":[]}"""
    private val named = offer.replace(""""unmatched"""", """"identified","person_id":"${id(43)}"""")
    private val healthPath = "$root/health?camera=entry"
    @Volatile private var healthMode = "full"
    private fun healthReport(): String {
        val at = Instant.now().minusMillis(if (healthMode == "stale") 6000 else 50)
        val time = """"observed_at":"$at","expires_at":"${at.plusSeconds(5)}""""
        val scope = """"schema_version":1,"camera":"entry",$time"""
        if (healthMode == "missing") return """{$scope,"status":"missing"}"""
        if (healthMode == "partial") return """{$scope,"status":"stalled","stream":{"gaps":7}}"""
        return """{$scope,"status":"running","last_sample":"$at","last_scan":"$at",
            "started_at":"${at.minusSeconds(3600)}","backend":"cpu","reason":"worker_lost",
            "stream":{"preferred":"coral_usb","samples":156,"scans":70,"mean_scan_ms":42,"lag_ms":24,
            "gaps":3,"repeated":0,"pending":1,"overwritten":2,"rate_limited":2,"timeouts":1,"target_fps":5},
            "recognition":{"identified":4,"unknown":2,"no_face":3,"no_frames":1,"failed":0,
            "rejections":{"blur":2,"too_small":1}},"sensor_inputs":3,"sensor_dropped":0,
            "sensor_offline":1,"audio":{"status":"off","dropped":0}}"""
    }
    private val recapPath = "$root/recap?camera=entry"
    private val previewPath = "$root/$visit/wildlife/$first?camera=entry"
    private val frame = """"visit_id":"$visit","observation_id":"$first","observed_at":"$start""""
    private val since = "2026-12-20T00:00:00Z"
    private val recap = """{"schema_version":1,"camera":"entry","since":"$since","until":"2026-12-21T00:00:00Z",
        "partial":false,"visits":3,"by_label":{"animal":2,"vehicle":1,"knock":1},"gaps":0,"encounters":[
        {"started_at":"$start","last_at":"$last","sightings":3,"assessment":"possible","species":"cat",
         "sources":[{"visit_id":"$visit","observed_at":"$start"}],"preview":{$frame}},
        {"started_at":"$since","last_at":"$since","sightings":1,"assessment":"sensor_only","species":null,
         "sources":[{"visit_id":"$peer","observed_at":"$since"}],"preview":null}]}"""
    private val quiet = """{"schema_version":1,"camera":"entry","since":"2026-12-19T00:00:00Z","until":"$since",
        "partial":false,"visits":0,"by_label":{},"gaps":0,"encounters":[]}"""
    @Volatile private var gallery = recap
    private val recording = "$root/$visit/recordings/${id(90)}"
    private val query = "?camera=entry&version=$version"
    private val part = "$recording/parts/0$query"
    private val scene by lazy { javaClass.getResourceAsStream("/recording.mp4")!!.use { it.readBytes() } }
    @Volatile private var coverage = RecordedEvent.clean
    @Volatile private var annotations = RecordedEvent.annotated
    @Volatile private var indexStatus = 200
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

    private val inboxPath = "/api/companion/pairing/camera-alerts"
    private val manager get() = app.getSystemService(NotificationManager::class.java)
    private val display = MutableStateFlow(false)
    private lateinit var receipts: ProtectedFile
    private fun inbox() = CameraInbox(app.container.pairing, settings, display,
        CameraNotifications(app) { !display.value }, receipts)
    @Volatile private var snapshot: String? = null
    @Volatile private var lost = false
    @Volatile private var withdraw = false
    private fun feed(delivery: String = id(21), outcome: String = "notify", posted: Boolean = false,
                     ttl: Long = 299, phone: String = id(99)): String {
        val time = Instant.now()
        return """{"schema_version":1,"pairing_id":"$phone","can_register":true,"items":[{
            "id":"${id(20)}","delivery_id":"$delivery","visit_id":"$visit","label":"person",
            "camera":"entry","outcome":"$outcome","posted":$posted,"count":${if (outcome == "digest") 3 else 1},
            "observed_at":"${time.minusSeconds(1)}","expires_at":"${time.plusSeconds(ttl)}"}]}"""
    }

    @Before fun setup() {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val host = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        val client = OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
        val bytes = syntheticDoorway()
        val png = Buffer()
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size).compress(Bitmap.CompressFormat.PNG, 100, png.outputStream())
        val wildlife = javaClass.getResourceAsStream("/wildlife.png")!!.use { it.readBytes() }
        val encoded = java.util.Base64.getEncoder().encodeToString(wildlife)
        server.useHttps(host.sslSocketFactory(), false)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                val path = request.path!!
                if (path.startsWith(inboxPath)) {
                    if (request.method == "GET") return snapshot?.let { MockResponse().setBody(it) }
                        ?: MockResponse().setResponseCode(404)
                    if (lost && request.method == "DELETE") return MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
                    return MockResponse().setResponseCode(204)
                }
                if (path == item && withdraw) snapshot = feed(id(22), "priority")
                if (path == "/api/companion/pairing/people") return MockResponse().setBody(
                    """{"people":[{"id":"$target","name":"Taylor","access_level":"guest","image_count":0,"created_at":"$start"},
                        {"id":"${id(43)}","name":"Morgan","access_level":"guest","image_count":0,"created_at":"$start"}]}""")
                if (path == reviewPath) {
                    val body = org.json.JSONObject(request.body.clone().readUtf8())
                    val action = body.getString("action")
                    val dismiss = action == "dismiss"
                    val person = if (dismiss) "null" else """"$target""""
                    val name = if (dismiss) "null" else """"Taylor""""
                    val state = if (dismiss) "rejected" else "confirmed"
                    val result = if (dismiss) """"uncertain","reason":"dismissed""""
                        else """"identified","reason":"owner_label","person_id":"$target""""
                    response = if (dismiss) details.replace(Regex(""""evidence":.*""", RegexOption.DOT_MATCHES_ALL),
                        """"evidence":[]}""").replace(""""unmatched"""", result)
                        else offer.replace(""""unmatched"""", result).replace(""""revision":0""", """"revision":1""")
                    val receipt = if (lost) id(98) else body.getString("request_id")
                    return MockResponse().setBody("""{"schema_version":1,"id":"$photo","revision":1,
                        "request_id":"$receipt","action":"$action","person_id":$person,"person_name":$name,
                        "review_state":"$state","reference_id":null,"embedding_contributed":false,"removed":0,"undo_request_id":null}""")
                }
                if (!path.startsWith(root)) return MockResponse().setResponseCode(404)
                if (revoke != 0) {
                    if (hold) gate.await(15, TimeUnit.SECONDS)
                    return MockResponse().setResponseCode(revoke)
                }
                if (path == recording + query || path == "$recording$query&annotations=true") {
                    return MockResponse().setResponseCode(indexStatus)
                        .setBody(if (path.endsWith("true")) annotations else coverage)
                }
                val recordingPart = path in (0..2).map { "$recording/parts/$it$query" }
                if (path == imagePath || path == clipPath || recordingPart) {
                    if (hold) gate.await(15, TimeUnit.SECONDS)
                    return MockResponse().setResponseCode(mediaStatus).addHeader("Location", "$url/leak")
                        .setHeader("Content-Type", if (path == imagePath) "image/png" else "video/mp4")
                        .setBody(if (path == imagePath) png.clone() else Buffer().write(if (path == part) scene else mp4))
                }
                val json = when (path) {
                    "$root/access" -> permissions
                    healthPath -> {
                        if (hold) gate.await(15, TimeUnit.SECONDS)
                        if (healthMode == "offline") return MockResponse().setResponseCode(503)
                        healthReport()
                    }
                    recapPath -> gallery
                    "$recapPath&until=2026-12-20T00%3A00%3A00Z" -> quiet
                    previewPath -> {
                        if (hold) gate.await(15, TimeUnit.SECONDS)
                        if (mediaStatus != 200) return MockResponse().setResponseCode(mediaStatus)
                        """{"schema_version":1,"camera":"entry",$frame,"png":"$encoded","expires_at":"2099-01-01T00:00:00Z"}"""
                    }
                    list -> timeline
                    "$list&after=$cursor" -> if (stale) return MockResponse().setResponseCode(400) else older
                    "$root?camera=drive&limit=50", "$root?camera=$long&limit=50" -> empty
                    item -> {
                        val body = response
                        if (holdDetail) {
                            detailHeld.countDown()
                            gate.await(15, TimeUnit.SECONDS)
                        }
                        if (detailStatus != 200) return MockResponse().setResponseCode(detailStatus)
                        body
                    }
                    pathRead, pathRead.replace(version, "b".repeat(64)), pathRead.replace(version, "c".repeat(64)) -> {
                        if (hold) gate.await(15, TimeUnit.SECONDS)
                        if (path == pathRead && pathStatus != 200) return MockResponse().setResponseCode(pathStatus)
                        strokes
                    }
                    linked -> destination
                    else -> return MockResponse().setResponseCode(404)
                }
                return MockResponse().setBody(json).setHeader("Content-Type", "application/json")
            }
        }
        server.start()
        val key = KeyGenerator.getInstance("AES").generateKey()
        receipts = ProtectedFile(folder.root.resolve("receipts")) { key }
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
            settings.setPushEnabled(false)
            settings.setPushEndpoint(null)
            settings.setDynamicColor(false)
        }
    }

    @After fun close() {
        gate.countDown()
        lock.setKeyguardLocked(false)
        server.shutdown()
        assertTrue(requests.none { it.path == "/leak" || it.path!!.contains("camera-visits") ||
            it.path!!.contains("/pairing/display") || it.path!!.contains("/pairing/detections") })
        assertTrue(requests.filter { it.path!!.startsWith(inboxPath) }.all {
            it.requestUrl!!.isHttps && it.getHeader("Authorization") == "Bearer synthetic" &&
                it.getHeader("Cache-Control") == "no-store"
        })
        assertTrue(requests.filter { it.path!!.startsWith(root) }.all {
            (if (it.path == reviewPath) it.method == "POST" else it.method == "GET") &&
                it.requestUrl!!.isHttps && it.getHeader("Authorization") == "Bearer synthetic" &&
                it.getHeader("Cache-Control") == "no-store" && it.getHeader("Range") == null &&
                it.getHeader("X-HavenCore-Dashboard") == null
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

    private fun alert(walk: ActivityScenario<CameraAlertActivity>.() -> Unit) {
        val intent = CameraAlertActivity.intent(app, id(99), id(21))
        ActivityScenario.launch<CameraAlertActivity>(intent).use { it.walk() }
    }

    @Test fun cameraNoticeReplacesByIdAndRetriesOnlyReceiptAfterRestart() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        settings.setPushEnabled(true)
        settings.setPushEndpoint("https://ntfy.example.invalid/topic")
        snapshot = feed()
        lost = true
        inbox().sync()
        val first = manager.activeNotifications.single()
        assertEquals("camera/${id(20)}", first.tag)
        val notice = first.notification
        assertEquals(android.app.Notification.VISIBILITY_SECRET, notice.visibility)
        assertTrue(notice.timeoutAfter in 1..300_000 && notice.contentIntent.isImmutable)
        assertTrue(notice.flags and android.app.Notification.FLAG_LOCAL_ONLY != 0)
        assertFalse(notice.extras.toString().contains("entry"))
        val intent = shadowOf(notice.contentIntent).savedIntent
        assertEquals(CameraAlertActivity::class.java.name, intent.component!!.className)
        assertEquals(id(21), intent.identifier)
        assertEquals(setOf("phone"), intent.extras!!.keySet())
        assertEquals("""{"endpoint":"https://ntfy.example.invalid/topic"}""",
            requests.first { it.method == "POST" }.body.readUtf8())
        manager.cancel(first.tag, first.id)
        lost = false
        inbox().sync()
        assertTrue(manager.activeNotifications.isEmpty())
        assertEquals(2, requests.count { it.method == "DELETE" && it.path == "$inboxPath/${id(21)}" })
        snapshot = feed(id(22), "priority")
        inbox().sync()
        val updated = manager.activeNotifications.single()
        assertEquals(first.tag, updated.tag)
        assertNotEquals(notice.contentIntent, updated.notification.contentIntent)
        assertTrue(requests.any { it.method == "DELETE" && it.path == "$inboxPath/${id(22)}" })
        snapshot = feed(id(23), "priority")
        inbox().sync()
        assertEquals(id(23), shadowOf(manager.activeNotifications.single().notification.contentIntent).savedIntent.identifier)
        assertFalse(receipts.read()!!.contains("entry"))
        settings.setPushEnabled(false)
        inbox().sync()
        assertTrue(manager.activeNotifications.isEmpty())
        assertEquals("""{"endpoint":null}""", requests.last().body.readUtf8())
    }

    @Test fun rollbackWithdrawsNoticeAndRecoveryRetriesOnlyTheLostReceipt() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        settings.setPushEnabled(true)
        val delivery = feed()
        snapshot = delivery
        lost = true
        inbox().sync()
        assertEquals(1, manager.activeNotifications.size)

        // A previous agent has no camera inbox. Keep the receipt across restarts.
        snapshot = null
        lost = false
        inbox().sync()
        assertTrue(manager.activeNotifications.isEmpty())
        snapshot = delivery
        inbox().sync()
        assertTrue(manager.activeNotifications.isEmpty())
        assertEquals(listOf("GET", "DELETE", "GET", "GET", "DELETE"),
            requests.filter { it.path!!.startsWith(inboxPath) }.map { it.method })
        assertTrue(requests.filter { it.method == "DELETE" }.all { it.path == "$inboxPath/${id(21)}" })
    }

    @Test fun postedExpiredForeignMutedAndUnpairedNeverPostOrAcknowledge() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        settings.setPushEnabled(true)
        val reader = inbox()
        for (sample in listOf(feed(posted = true), feed(ttl = 0), feed(phone = id(80)),
                feed().replace("schema_version", "unknown"), feed(ttl = 600))) {
            snapshot = sample
            reader.sync()
        }
        snapshot = feed()
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        reader.sync()
        assertTrue(manager.activeNotifications.isEmpty())
        assertTrue(requests.all { it.method == "GET" })
        assertTrue(requests.isNotEmpty())
        val count = requests.size
        display.value = true
        reader.sync()
        display.value = false
        settings.setWallDisplayEnabled(true)
        reader.sync()
        settings.setWallDisplayEnabled(false)
        settings.update("https://other.invalid", "Phone")
        reader.sync()
        assertEquals(count, requests.size)
    }

    @Test fun activeDigestInHistoryOpensThroughExactDeliveryOnly() {
        snapshot = feed(outcome = "digest")
        open {
            await("Active alerts")
            render("alerts")
            tap("Camera digest")
            onActivity {
                val intent = shadowOf(it).nextStartedActivity
                assertEquals(id(21), intent.identifier)
                assertEquals(CameraAlertActivity::class.java.name, intent.component!!.className)
            }
        }
    }

    @Test fun privateAlertChecksLockAndDropsEvidenceOnRevocation() {
        snapshot = feed(outcome = "digest", posted = true)
        lock.setKeyguardLocked(true)
        alert {
            await(app.getString(R.string.visit_locked))
            assertTrue(requests.isEmpty())
            lock.setKeyguardLocked(false)
            tap("Refresh")
            await("3 events · Latest visit")
            await(app.getString(R.string.visit_alert_posted))
            await("View thumbnail")
            onActivity {
                assertTrue(it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
                renderScreen("digest", it, "visits")
            }
            assertTrue(item in paths && list !in paths && imagePath !in paths && clipPath !in paths)
            tap("View thumbnail")
            await("Close media")
            lock.setKeyguardLocked(true)
            ui.mainClock.advanceTimeBy(650)
            await(app.getString(R.string.visit_locked))
            cleared()
            lock.setKeyguardLocked(false)
            tap("Refresh")
            await("View thumbnail")
            snapshot = feed(id(22), "priority")
            ui.mainClock.advanceTimeBy(11_000)
            await(app.getString(R.string.camera_alert_missing))
            cleared()
        }
    }

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun privateAlertPausesDuringMediaReadAndRechecksAccessOnResume() {
        runBlocking { settings.setDynamicColor(true) }
        snapshot = feed()
        alert {
            await("Play silent clip")
            onActivity { renderScreen("camera-alert", it, "visits") }
            hold = true
            tap("Play silent clip")
            ui.waitUntil(5_000) { shadowOf(Looper.getMainLooper()).idle(); clipPath in paths }
            moveToState(Lifecycle.State.CREATED)
            gate.countDown()
            revoke = 403
            moveToState(Lifecycle.State.RESUMED)
            await(app.getString(R.string.visit_denied))
            assertEquals(1, paths.count { it == clipPath })
            cleared()
        }
    }

    @Test fun originChangeClosesAlertAndForbidsRequestsToReplacement() {
        snapshot = feed()
        alert {
            await("Play silent clip")
            runBlocking { settings.update("https://other.invalid", "Other") }
            await(app.getString(R.string.camera_alert_missing))
            cleared()
        }
    }

    @Test fun alertSupersededDuringReadDoesNotShowDetail() {
        snapshot = feed()
        withdraw = true
        alert {
            await(app.getString(R.string.camera_alert_missing))
            assertTrue(item in paths)
            cleared()
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.5f)
    fun privatePriorityAlertRotationAndExpiry() {
        snapshot = feed(outcome = "priority")
        alert {
            ui.waitUntil(8000) {
                shadowOf(Looper.getMainLooper()).idle()
                ui.onAllNodesWithText("Phone inbox · Priority", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            onActivity { renderScreen("priority", it, "visits") }
            snapshot = feed(ttl = 0)
            recreate()
            await(app.getString(R.string.camera_alert_missing))
            onActivity { renderScreen("expired-alert", it, "visits") }
            cleared()
            assertEquals(1, paths.count { it == item })
        }
    }

    private fun refreshHealth(mode: String) {
        healthMode = mode
        ui.onAllNodesWithContentDescription("Refresh").onLast().performClick()
    }

    @Test fun healthHandlesExpiryMissingMetricsAndServiceRecovery() = open {
        await(title)
        assertFalse(healthPath in paths)
        healthMode = "stale"
        tap("Camera health")
        await(app.getString(R.string.ch_expired))
        ui.onNodeWithText("Receiving frames").assertDoesNotExist()
        render("health-stale")
        refreshHealth("offline")
        await(app.getString(R.string.ch_offline))
        refreshHealth("missing")
        await(app.getString(R.string.ch_missing))
        refreshHealth("full")
        await("Receiving frames")
        ui.onNodeWithText(app.getString(R.string.ch_gaps_summary, 3)).assertExists()
        ui.onNodeWithText(app.getString(R.string.ch_sensor_summary, 1)).assertExists()
        ui.onNodeWithText("Coral worker disconnected", substring = true).assertExists()
        render("health")
        scrollTo("Repeated frames")
        ui.onAllNodesWithText("0").onFirst().assertExists()
        scrollTo("CPU fallback")
        render("health-load")
        scrollTo("Blurred image")
        render("health-faces")
        scrollTo("Audio reports dropped")
        moveToState(Lifecycle.State.STARTED)
        moveToState(Lifecycle.State.RESUMED)
        await(title)
        ui.onNodeWithText("Receiving frames").assertDoesNotExist()
        assertEquals(4, paths.count { it == healthPath })
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.5f)
    fun healthLargeTextMissingSampleAndNoPeopleAccess() {
        permissions = access.replace("true", "false")
        healthMode = "partial"
        open {
            tap("Camera health")
            await("Stream stalled")
            render("health-narrow")
            scrollTo("Scan gaps since restart")
            ui.onNodeWithText(app.getString(R.string.ch_gaps_summary, 7)).assertExists()
            ui.onAllNodes(hasScrollToIndexAction()).onLast().performScrollToNode(hasText("Scan gaps"))
            ui.onNodeWithText("7").assertExists()
            render("health-gaps")
            scrollTo("Inputs")
            ui.onNodeWithText("Recognition").assertDoesNotExist()
            ui.onAllNodes(hasScrollToIndexAction()).onLast().performScrollToIndex(0)
            tap("Back to visits")
            await("Camera health")
        }
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun healthGrantLostWhileRefreshing() {
        runBlocking { settings.setDynamicColor(true) }
        open {
            tap("Camera health")
            await("Receiving frames")
            render("health-tablet")
            hold = true
            refreshHealth("full")
            ui.waitUntil(8000) { shadowOf(Looper.getMainLooper()).idle(); paths.count { it == healthPath } == 2 }
            permissions = access.replace("true", "false")
            gate.countDown()
            await(app.getString(R.string.visit_changed))
            ui.onNodeWithText("Receiving frames").assertDoesNotExist()
        }
    }

    @Test fun healthRejectsCrossCameraAndHiddenMetrics() = runBlocking {
        val current = api.access()
        val row = api.health(current, "entry")
        val now = Instant.parse(row.observed_at)
        assertTrue(row.current(now))
        assertFalse(row.current(now.plusSeconds(5)))
        assertFalse(row.current(now.minusMillis(1)))
        assertEquals("stale", row.checked(current, "entry", now.plusSeconds(6)).status)
        assertTrue(runCatching { row.checked(current, "drive", now) }.isFailure)
        assertTrue(runCatching { api.health(current.copy(people = false), "entry") }.isFailure)
        assertTrue(runCatching { api.health(current.copy(sound_cameras = emptyList()), "entry") }.isFailure)
        assertTrue(runCatching { api.health(current, "private") }.isFailure)
        assertFalse(paths.any { "private" in it })
    }

    private val recapTitle = "Wildlife and activity recap"
    private fun scrollTo(text: String) {
        ui.onAllNodes(hasScrollToIndexAction()).onLast().performScrollToNode(hasText(text, substring = true))
    }

    @Test fun wildlifeGalleryBrowsesEarlierPeriodsOpensSourceAndClearsFrame() = open {
        tap(recapTitle)
        await("Possible cat")
        render("recap")
        assertTrue(paths.none { it == item || it == previewPath })
        tap("Show clip frame")
        ui.waitUntil(8000) {
            shadowOf(Looper.getMainLooper()).idle()
            ui.onAllNodes(hasContentDescription("Wildlife frame", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        scrollTo("Close media")
        render("wildlife")
        tap("Close media")
        scrollTo("Open visit")
        ui.onAllNodes(hasText("Open visit", substring = true)).onFirst().performClick()
        await("Visit details")
        ui.onAllNodesWithContentDescription("Close").onLast().performClick()
        scrollTo("Species uncertain · Sensor only")
        render("uncertain")
        scrollTo("Earlier activity")
        tap("Earlier activity")
        await("No animal sightings in this period")
        tap("Latest 24 hours")
        await("Possible cat")
        tap("Back to visits")
        await(title)
        assertEquals(1, paths.count { it == previewPath })
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.5f)
    fun wildlifeLargeTextAndWithdrawnClip() = open {
        gallery = recap.replace("false", "true").replace("""gaps":0""", """gaps":1""")
        tap(recapTitle)
        await("3 visits")
        render("recap-narrow")
        scrollTo("Show clip frame")
        mediaStatus = 404
        tap("Show clip frame")
        await(app.getString(R.string.visit_media_missing))
        render("missing-frame")
        scrollTo("Species uncertain")
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun wildlifeGrantLostDuringFrameRead() {
        runBlocking { settings.setDynamicColor(true) }
        open {
            tap(recapTitle)
            await("Possible cat")
            render("recap-tablet")
            hold = true
            tap("Show clip frame")
            ui.waitUntil(8000) { shadowOf(Looper.getMainLooper()).idle(); previewPath in paths }
            permissions = access.replace(""""clip_cameras":["entry"]""", """"clip_cameras":[]""")
            gate.countDown()
            await(app.getString(R.string.visit_changed))
            ui.onNodeWithText("Possible cat").assertDoesNotExist()
            ui.onNodeWithText("Close media").assertDoesNotExist()
        }
    }

    @Test fun wildlifeInterruptedReadReturnsToTimelineWithoutReplay() = open {
        tap(recapTitle)
        await("Possible cat")
        hold = true
        tap("Show clip frame")
        ui.waitUntil(8000) { shadowOf(Looper.getMainLooper()).idle(); previewPath in paths }
        moveToState(Lifecycle.State.STARTED)
        gate.countDown()
        moveToState(Lifecycle.State.RESUMED)
        await(title)
        ui.onNodeWithText("Possible cat").assertDoesNotExist()
        assertEquals(1, paths.count { it == previewPath })
    }

    @Test fun wildlifeRejectsOutOfScopeOrInconsistentData() = runBlocking {
        val current = api.access()
        for (limited in listOf(current.copy(clip_cameras = emptyList()), current.copy(sound_cameras = emptyList()))) {
            assertTrue(runCatching { api.recap(limited, "entry", null) }.isFailure)
        }
        for (bad in listOf(recap.replace("entry", "drive"), recap.replace("cat", "secret"),
            recap.replace("possible", "conflicting"), recap.replace(first, "../other"))) {
            gallery = bad
            assertTrue(runCatching { api.recap(current, "entry", null) }.isFailure)
        }
        assertTrue(paths.none { it == previewPath })
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.5f)
    fun narrowVisitKeyboardDetail() = visitKeyboardDetail("narrow")

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun wideVisitKeyboardDetail() = visitKeyboardDetail("wide")

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 2f)
    fun extraLargeVisitorTabs() = open {
        await(title)
        checkTabs()
        render("extra-large-tabs")
    }

    @OptIn(ExperimentalTestApi::class)
    private fun checkTabs() {
        val tabs = listOf("Cameras", "Visits", "Faces", "Profiles", "Review")
        ui.onNodeWithText(tabs.first()).focusVisibleControl()
        val seen = mutableListOf<Rect>()
        tabs.forEach { name ->
            val tab = ui.onNodeWithText(name).assertIsFocused()
            tab.assertHeightIsAtLeast(HavenTokens.Layout.TouchTarget)
            if (name == "Visits") tab.assertIsSelected() else tab.assertIsNotSelected()
            ui.onNodeWithText(name, useUnmergedTree = true).assertReadable(name)
            val bounds = tab.fetchSemanticsNode().boundsInRoot
            assertFalse(name, seen.any(bounds::overlaps))
            seen += bounds
            if (name != tabs.last()) tab.performKeyInput { pressKey(Key.Tab) }
        }
    }

    private fun visitKeyboardDetail(size: String) = open {
        await(title)
        ui.onNodeWithText("Camera health").cameraEnter()
        await("Receiving frames")
        render("$size-status")
        ui.onNodeWithText("Back to visits").cameraEnter()
        await(title)
        checkTabs()
        ui.onNodeWithText(timestamp(start), substring = true, useUnmergedTree = true)
            .assertReadable(timestamp(start).substringAfterLast(", "))
        render("$size-feed")
        ui.onNodeWithText(title).cameraEnter()
        await(app.getString(R.string.visit_alert_unknown))
        ui.onNodeWithText("Coverage interrupted", substring = true).assertExists()
        ui.onNodeWithText("Last observation", substring = true).assertExists()
        sheet("$size-detail")
        ui.onAllNodes(hasScrollToIndexAction()).onLast().performScrollToNode(hasText("Coverage gap"))
        ui.onNodeWithText("Coverage gap").assertIsDisplayed()
        sheet("$size-sequence")
        assertTrue(paths.none { "/evidence/" in it })
    }

    private fun report(stage: String?, vehicle: Boolean = false, token: String = version) {
        // Two sightings of one track. Clear may see the subject before
        // the original interval, and a later vehicle has its own member.
        val labels = if (vehicle) """["person","vehicle"]""" else """["person"]"""
        val visible = summary.substringBefore("\"labels\"") +
            """"labels":$labels,"report_stage":${stage?.let { "\"$it\"" }}"""
        val early = if (stage == "preliminary") start else "2026-12-20T15:19:59Z"
        val later = if (!vehicle) "" else """,
            {"id":"${id(63)}","member_id":"${id(64)}","observed_at":"$last","kind":"object",
             "label":"vehicle","validity":"current"}"""
        timeline = """{"schema_version":1,"items":[{$visible}],"next":null}"""
        response = """{"schema_version":1,$visible,"path_version":"$token","links":[],"evidence":[],
            "observations":[{"id":"$first","member_id":"$member","observed_at":"$early","kind":"object",
            "label":"person","validity":"current"},{"id":"${id(62)}","member_id":"$member",
            "observed_at":"$last","kind":"object","label":"person","validity":"current"}$later]}"""
    }

    private fun tick() = ui.mainClock.advanceTimeBy(11_000)
    private fun refreshVisit() = ui.onNodeWithContentDescription("Refresh visit").performClick()

    @Test fun reportRevisionsReplaceOneOpenVisitAndItsRowWithHistoryAlone() {
        permissions = """{"schema_version":1,"visit_cameras":["entry"],"clip_cameras":[],
            "sound_cameras":[],"people":false}"""
        report("preliminary")
        open {
            await("Person")
            render("report-feed")
            tap("Person")
            await("Preliminary")
            await("1 track")
            ui.onNodeWithText("Preliminary").assert(
                SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            ui.onNodeWithContentDescription("Refresh visit").cameraFocus()
            sheet("report-preliminary")
            report("improved", token = "b".repeat(64))
            tick()
            await("Improved")
            ui.onNodeWithContentDescription("Refresh visit").assertIsFocused()
            report("improved", vehicle = true, token = "c".repeat(64))
            tick()
            await("2 tracks")
            ui.onNodeWithText("Improved").assertExists()
            ui.onNodeWithText("1 track").assertDoesNotExist()
            sheet("report-improved")
            report("mixed", vehicle = true)
            tick()
            await("Mixed")
            report("complete", vehicle = true)
            tick()
            await("Complete")
            sheet("report-complete")
            scrollTo("Vehicle 1")
            ui.onNodeWithText("Vehicle 1").assertIsDisplayed()
            sheet("report-sequence")
            ui.onNodeWithContentDescription("Close").performClick()
            await("Person · Vehicle")
            ui.onAllNodesWithText("Complete\n", substring = true).assertCountEquals(1)
            ui.onNodeWithText("Person").assertDoesNotExist()
            assertTrue(paths.none { "/evidence/" in it || "/paths?" in it || "/reviews/" in it })
            assertTrue(requests.none { it.path!!.endsWith("/people") || it.method == "POST" && it.path!!.startsWith(inboxPath) })
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 2f)
    fun reportClosedVisitImprovesWithLargeTextAndKeyboard() {
        report("first_pass_only")
        open {
            await("Person")
            ui.onNodeWithText("Person").cameraFocus()
            ui.onNodeWithText("First pass only", substring = true, useUnmergedTree = true)
                .performScrollTo().assertReadable("First")
            render("report-narrow-list")
            ui.onNodeWithText("Person").cameraEnter()
            await("First pass only")
            ui.onNodeWithText("First pass only", useUnmergedTree = true).assertReadable("First pass only")
            val refresh = ui.onNodeWithContentDescription("Refresh visit")
            refresh.cameraFocus()
            refresh.assertHeightIsAtLeast(HavenTokens.Layout.TouchTarget)
                .assertWidthIsAtLeast(HavenTokens.Layout.TouchTarget)
            sheet("report-narrow")
            report("mixed", vehicle = true)
            refresh.cameraEnter()
            await("Mixed")
            refresh.assertIsFocused()
            ui.onNodeWithText(app.getString(R.string.visit_mixed_info), useUnmergedTree = true)
                .performScrollTo().assertReadable("Activity")
            sheet("report-narrow-mixed")
            scrollTo("Vehicle 1")
            ui.onNodeWithText("Vehicle 1").assertIsDisplayed()
        }
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun reportListRefreshesAndOldOrUnknownStagesKeepTheSequence() {
        runBlocking { settings.setDynamicColor(true) }
        report("preliminary")
        open {
            await("Person")
            report("improved", vehicle = true)
            tick()
            await("Person · Vehicle")
            ui.onNodeWithText("Improved\n", substring = true).assertExists()
            tap("Person · Vehicle")
            await("Improved")
            sheet("report-wide")
            report("future_stage")
            refreshVisit()
            ui.waitUntil(8000) {
                shadowOf(Looper.getMainLooper()).idle()
                ui.onAllNodesWithText("Improved").fetchSemanticsNodes().isEmpty()
            }
            await("Person 1")
            ui.onNodeWithText("future_stage", substring = true).assertDoesNotExist()
            ui.onNodeWithText("Improved").assertDoesNotExist()
            report(null, vehicle = true)
            tick()
            await("Vehicle 1")
            response = details
            tick()
            await("Play silent clip")
            ui.onNodeWithText("Show object paths").assertDoesNotExist()
            ui.onNodeWithText("Vehicle 1").assertDoesNotExist()
            sheet("report-legacy")
        }
    }

    @Test fun reportRefreshFailsClosedAndRecoversFromPageOne() {
        report("improved")
        open {
            tap("Person")
            await("Improved")
            detailStatus = 503
            refreshVisit()
            await(app.getString(R.string.vis_offline))
            cleared()
            render("report-offline")
            detailStatus = 200
            report("complete", vehicle = true)
            val before = paths.size
            tap("Refresh")
            await("Person · Vehicle")
            assertEquals(listOf("$root/access", list, "$root/access"), paths.drop(before))
            tap("Person · Vehicle")
            await("Complete")
            detailStatus = 404
            tick()
            await(app.getString(R.string.visit_missing))
            cleared()
        }
    }

    @Test fun reportSupersededPollCannotOverwriteManualRefresh() {
        report("preliminary")
        open {
            tap("Person")
            await("Preliminary")
            holdDetail = true
            report("improved")
            tick()
            ui.waitUntil(8000) { shadowOf(Looper.getMainLooper()).idle(); detailHeld.count == 0L }
            holdDetail = false
            report("complete", vehicle = true)
            refreshVisit()
            await("Complete")
            gate.countDown()
            ui.waitForIdle()
            ui.onNodeWithText("2 tracks").assertExists()
            ui.onNodeWithText("Improved").assertDoesNotExist()
            assertEquals(3, paths.count { it == item })
        }
    }

    @Test fun reportKeepsOnlyAnUnchangedMediaOwner() {
        permissions = access.replace(""""clip_cameras":["entry"]""", """"clip_cameras":[]""")
        val current = org.json.JSONObject(connected)
        current.getJSONArray("evidence").remove(0)
        response = current.toString()
        open {
            showImage()
            response = current.put("path_version", "b".repeat(64)).put("report_stage", "complete").toString()
            tick()
            await("Complete")
            ui.onNodeWithContentDescription("View thumbnail").assertIsDisplayed()
            response = response.replace(member, id(66))
            tick()
            await(app.getString(R.string.visit_media_missing))
            ui.onNodeWithContentDescription("View thumbnail").assertDoesNotExist()
            assertEquals(1, paths.count { it == imagePath })
            assertFalse(clipPath in paths)
        }
    }

    @Test fun reportRevokedBetweenReadsDiscardsStaleConfirmation() {
        reviewVisit()
        open {
            tap(title)
            tap("Review face")
            tap("Ignore event")
            await("Confirm dismissal")
            holdDetail = true
            refreshVisit()
            await("Checking for updates…")
            ui.waitUntil(5000) { shadowOf(Looper.getMainLooper()).idle(); detailHeld.count == 0L }
            permissions = access
            gate.countDown()
            await(app.getString(R.string.visit_changed))
            cleared()
            assertFalse(reviewPath in paths)
        }
    }

    @Test fun reportChangedProofClosesReviewWithoutPosting() {
        reviewVisit()
        open {
            tap(title)
            tap("Review face")
            tap("Ignore event")
            await("Confirm dismissal")
            response = offer.replace(proof, "e".repeat(64))
            tick()
            await(app.getString(R.string.visit_media_missing))
            ui.onNodeWithText("Confirm dismissal").assertDoesNotExist()
            ui.onNodeWithText("Close media").assertDoesNotExist()
            assertFalse(reviewPath in paths)
            assertEquals(1, paths.count { it == imagePath })
        }
    }

    @Test fun reportRefreshReplacesNamedMemberAndItsRouteWithAnonymousVehicle() {
        permissions = access.replace(""""clip_cameras":["entry"]""", """"clip_cameras":[]""")
        response = imageFree.replace(""""unmatched"""", """"identified","person_id":"$target"""")
        open {
            tap(title)
            await("Possible routes")
            scrollTo("Recognized")
            ui.onNodeWithText("Recognized", substring = true).assertIsDisplayed()
            response = other.replace(link, "").replace(peer, visit).replace("drive", "entry")
            tick()
            await("Vehicle 1")
            ui.onNodeWithText("Recognized", substring = true).assertDoesNotExist()
            ui.onNodeWithText(route).assertDoesNotExist()
            ui.onNodeWithText("Show object paths").assertDoesNotExist()
            assertTrue(paths.none { "/evidence/" in it || it == linked })
        }
    }

    @Test fun reportPersonalAlertIsUnavailableOnSharedDisplay() {
        snapshot = feed()
        report("improved")
        val key = KeyGenerator.getInstance("AES").generateKey()
        val file = ReflectionHelpers.getField<ProtectedFile>(app.container.display, "file")
        ReflectionHelpers.setField(file, "key", { key })
        app.container.display.create("123456")
        alert {
            await(app.getString(R.string.camera_alert_missing))
            tick()
            assertTrue(requests.isEmpty())
            cleared()
        }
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
        await(app.getString(R.string.visit_alert_unknown))
        scrollTo(route)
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
        await(app.getString(R.string.visit_alert_unknown))
        scrollTo(route)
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
        await(app.getString(R.string.visit_alert_unknown))
        scrollTo(route)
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
        // Deliver the network denial after the test clock has finished advancing.
        val before = paths.count { it == "$root/access" }
        hold = true
        revoke = 403
        ui.mainClock.advanceTimeBy(11_000)
        ui.waitUntil(5000) {
            shadowOf(Looper.getMainLooper()).idle()
            paths.count { it == "$root/access" } > before
        }
        gate.countDown()
        await(app.getString(R.string.visit_denied))
        cleared()
        render("revoked")
    }

    private fun reviewVisit(namedFace: Boolean = false) {
        permissions = access.replace(""""people":true""", """"people":true,"review":true""")
        response = if (namedFace) named else offer
    }

    @Test fun visitShowsOnlyMatchingActiveInboxRecord() {
        snapshot = feed(outcome = "priority")
        open {
            await("Active alerts")
            tap(title)
            await("Evidence")
            ui.onNodeWithText("Phone inbox · Priority", substring = true).assertExists()
            ui.onNodeWithText(app.getString(R.string.visit_alert_unconfirmed)).assertExists()
            ui.onNodeWithText(app.getString(R.string.visit_alert_unknown)).assertDoesNotExist()
            scrollTo(route)
            tap(route)
            await(app.getString(R.string.visit_alert_unknown))
            ui.onNodeWithText("Phone inbox", substring = true).assertDoesNotExist()
        }
    }

    @Test fun expiredOfferAndPoorViewNeverInviteReview() {
        reviewVisit()
        response = offer.replace("2099-", "2001-")
        open {
            tap(title)
            await(app.getString(R.string.visit_review_expired))
            ui.onNodeWithText("Review face").assertDoesNotExist()
            ui.onAllNodesWithContentDescription("Close").onLast().performClick()
            response = details.substringBefore("\"evidence\"") + "\"evidence\":[]}"
            response = response.replace("\"unmatched\"", "\"no_face\",\"reason\":\"below_quality_floor\"")
            tap(title)
            await(app.getString(R.string.visit_review_poor))
            ui.onNodeWithText("Review face").assertDoesNotExist()
            assertTrue(paths.none { "/evidence/" in it || "/reviews/" in it })
        }
    }

    @Test fun anotherMatchExplainsMissingOfferWithoutCopyingIdentity() {
        reviewVisit()
        val match = """{"id":"${id(88)}","member_id":"$member","observed_at":"$last","kind":"object",
            "label":"person","validity":"current","face":{"outcome":"identified","person_id":"${id(43)}"}}"""
        response = details.replace("],\n        \"links\"", ",$match],\n        \"links\"")
        open {
            tap(title)
            await(app.getString(R.string.visit_review_resolved))
            ui.onNodeWithText("Review face").assertDoesNotExist()
            assertTrue(paths.none { "/evidence/" in it || "/reviews/" in it })
        }
    }

    @Test fun failedReviewCropLeavesSequenceWithoutStaleOffer() {
        reviewVisit()
        mediaStatus = 404
        open {
            tap(title)
            tap("Review face")
            await(app.getString(R.string.visit_media_missing))
            await(app.getString(R.string.visit_review_expired))
            ui.onNodeWithText("Review face").assertDoesNotExist()
            assertTrue(reviewPath !in paths)
            assertEquals(1, paths.count { it == imagePath })
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.5f)
    fun narrowVisitKeyboardCrop() = visitKeyboardCrop("narrow")

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun wideVisitKeyboardCrop() = visitKeyboardCrop("wide")

    private fun visitKeyboardCrop(size: String) {
        reviewVisit()
        open {
            await(title)
            ui.onNodeWithText(title).cameraEnter()
            await(app.getString(R.string.visit_review_offered))
            scrollTo("Review face")
            ui.onNodeWithText("Review face", useUnmergedTree = true).assertReadable("Review face")
            ui.onNodeWithText("Review face").cameraEnter()
            await("Identify person")
            val caption = "Face crop · Person 1 · " + timestamp(start)
            ui.onNodeWithText(caption).performScrollTo().assertReadable("Person 1", timestamp(start).substringAfterLast(", "))
            sheet("$size-selected")
            ui.onNodeWithText("Identify person").cameraEnter()
            await("Taylor")
            ui.onNodeWithText("Taylor").cameraEnter()
            await("Save label")
            ui.onNodeWithText("Save label").cameraFocus()
            ui.onNodeWithText("Save label", useUnmergedTree = true).assertReadable("Save label")
            sheet("$size-confirm")
            ui.onNodeWithText("Cancel").cameraEnter()
            await("Identify person")
            assertFalse(reviewPath in paths)
        }
    }

    @Test fun reviewVisitLabelOnlyAndCancel() {
        reviewVisit()
        open {
            tap(title)
            await(app.getString(R.string.visit_review_offered))
            ui.onAllNodesWithText("Review face").assertCountEquals(1)
            tap("Review face")
            await("Identify person")
            sheet("owner-label")
            tap("Identify person")
            tap("Taylor")
            tap("Cancel")
            assertFalse(reviewPath in paths)
            tap("Identify person")
            tap("Taylor")
            await("Save label")
            sheet("owner-confirm")
            tap("Save label")
            await("Review saved. Visit updated.")
            sheet("owner-saved")
            val request = requests.single { it.path == reviewPath }
            val body = org.json.JSONObject(request.body.readUtf8())
            assertEquals("label", body.getString("action"))
            assertEquals(target, body.getString("person_id"))
            assertEquals(proof, body.getString("evidence_id"))
            assertEquals(0, body.getInt("expected_revision"))
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.5f)
    fun reviewVisitWrongNameAndLostReceipt() {
        reviewVisit(true)
        lost = true
        open {
            tap(title)
            await(app.getString(R.string.visit_alert_unknown))
            scrollTo("Review face")
            tap("Review face")
            await("Correct name")
            sheet("owner-correct")
            tap("Correct name")
            await("Taylor")
            ui.onNodeWithText("Taylor").performScrollTo().performClick()
            await("Save label")
            ui.onNodeWithText("Save label").performScrollTo()
            sheet("owner-narrow-confirm")
            tap("Save label")
            await(app.getString(R.string.visit_review_unconfirmed))
            val request = requests.single { it.path == reviewPath }
            assertEquals("correct", org.json.JSONObject(request.body.readUtf8()).getString("action"))
        }
    }

    @Test fun dismissVisitAndCheckHistory() {
        reviewVisit()
        open {
            tap(title)
            tap("Review face")
            tap("Ignore event")
            await("Confirm dismissal")
            sheet("owner-dismiss")
            tap("Confirm dismissal")
            await("Review saved. Visit updated.")
            ui.onNodeWithText("Review face").assertDoesNotExist()
            assertEquals(1, paths.count { it == reviewPath })
        }
    }

    @Test fun reviewDowngradeClearsCropBeforeWrite() {
        reviewVisit()
        open {
            tap(title)
            tap("Review face")
            tap("Ignore event")
            permissions = access
            tap("Confirm dismissal")
            await(app.getString(R.string.visit_changed))
            cleared()
            assertFalse(reviewPath in paths)
        }
    }

    @Test fun withdrawnThumbnailClearsOpenMediaWithoutLosingTheSequence() = open {
        showImage()
        response = details.replace(photo, id(55))
        ui.mainClock.advanceTimeBy(11_000)
        await(app.getString(R.string.visit_media_missing))
        ui.onNodeWithContentDescription("View thumbnail").assertDoesNotExist()
        ui.onNodeWithText("Close media").assertDoesNotExist()
        await("Sequence")
        assertEquals(1, paths.count { it == imagePath })
        sheet("withdrawn")
    }

    @Test fun clipRemovedWhileBytesAreInFlightNeverReachesPlayback() = open {
        tap(title)
        hold = true
        tap("Play silent clip")
        ui.waitUntil(5000) { shadowOf(Looper.getMainLooper()).idle(); clipPath in paths }
        response = details.replace(clip, id(56))
        gate.countDown()
        await(app.getString(R.string.visit_media_missing))
        ui.onNodeWithText("Close media").assertDoesNotExist()
        assertEquals(1, paths.count { it == clipPath })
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

    @Test fun rollbackClearsVisibleEvidenceAndRecoveryUsesOnlyNewGrants() = open {
        showImage()
        revoke = 404 // A pre-visits agent no longer serves the paired routes.
        ui.mainClock.advanceTimeBy(11_000)
        await(app.getString(R.string.visit_missing))
        cleared()

        val before = paths.size
        permissions = """{"schema_version":1,"visit_cameras":["drive"],"clip_cameras":[],
            "sound_cameras":[],"people":false,"future_field":true}"""
        revoke = 0
        tap("Refresh")
        await("No visits on this camera")
        cleared()
        val recovery = paths.drop(before)
        assertEquals("$root/access", recovery.first())
        assertEquals(listOf("$root?camera=drive&limit=50"), recovery.filterNot { it == "$root/access" })
        assertEquals(1, paths.count { it == imagePath })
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
        await(app.getString(R.string.visit_no_media))
        ui.onNodeWithText("Play silent clip").assertDoesNotExist()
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
        await(app.getString(R.string.visit_alert_unknown))
        scrollTo("View thumbnail")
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

    @Test fun recordingAppearsLateAndDecoderFailureLeavesSequenceOnOlderServer() {
        response = imageFree
        open {
            tap(title)
            await("Show object paths")
            ui.onNodeWithText("Open recording").assertDoesNotExist()
            assertTrue(paths.none { it.startsWith(recording) })
            response = RecordedEvent.detail
            tick()
            await("Open recording")
            sheet("recording-link")
            tap("Open recording")
            await(app.getString(R.string.visit_unsupported))
            await("Sequence")
            assertEquals(1, paths.count { it == part })
            assertFalse(paths.any { it.contains("annotations") })
            response = details
            refreshVisit()
            await("Play silent clip")
            ui.onNodeWithText("Open recording").assertDoesNotExist()
        }
    }

    @Test fun recordingAllGapMissingIndexAndOfflineRecovery() {
        response = RecordedEvent.detail
        coverage = coverage.replace(RecordedEvent.intervals, """"parts":[],"gaps":[[0,6300]]""")
        open {
            tap(title)
            indexStatus = 404
            tap("Open recording")
            await(app.getString(R.string.recording_missing))
            indexStatus = 409
            tap("Open recording")
            await(app.getString(R.string.recording_changed))
            indexStatus = 200
            tap("Open recording")
            await(app.getString(R.string.recording_empty))
            sheet("recording-empty")
            assertFalse(paths.any { "/parts/" in it })
            detailStatus = 503
            tick()
            await(app.getString(R.string.vis_offline))
            cleared()
            detailStatus = 200
            tap("Refresh")
            await(title)
            ui.onNodeWithText("Event recording").assertDoesNotExist()
        }
    }

    @Test fun recordingDiscardsLatePartAfterGrantRemoval() {
        response = RecordedEvent.detail
        hold = true
        open {
            tap(title)
            tap("Open recording")
            ui.waitUntil(5000) { shadowOf(Looper.getMainLooper()).idle(); part in paths }
            sheet("recording-check")
            permissions = access.replace(""""clip_cameras":["entry"]""", """"clip_cameras":[]""")
            gate.countDown()
            await(app.getString(R.string.visit_changed))
            cleared()
            ui.onNodeWithText("Event recording").assertDoesNotExist()
        }
    }

    @Test fun recordingInterruptedDownloadNeverRestartsOnResume() {
        response = RecordedEvent.detail
        hold = true
        open {
            tap(title)
            tap("Open recording")
            ui.waitUntil(5000) { shadowOf(Looper.getMainLooper()).idle(); part in paths }
            moveToState(Lifecycle.State.CREATED)
            gate.countDown()
            moveToState(Lifecycle.State.RESUMED)
            await(title)
            ui.onNodeWithText("Event recording").assertDoesNotExist()
            assertEquals(1, paths.count { it == part })
        }
    }

    @Test @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun recordingPartUsesPairedFullReadsAndSilentMedia3Seek() {
        response = RecordedEvent.detail
        val clip = runBlocking {
            val access = api.access()
            val visit = api.detail(access, "entry", visit)
            val restricted = access.copy(clip_cameras = emptyList())
            assertTrue(runCatching { api.recordingIndex(restricted, visit, false, false) }.isFailure)
            assertTrue(runCatching { api.recordingPart(restricted, visit, 0) }.isFailure)
            val expired = visit.copy(recording = visit.recording!!.copy(expires_at = start))
            assertTrue(runCatching { api.recordingPart(access, expired, 0) }.isFailure)
            assertFalse(paths.any { it.startsWith(recording) })
            val anon = api.recordingIndex(access.copy(people = false), visit, true, true)
            assertNull(anon.labelsAt(400).first().name)
            for (status in listOf(206, 302, 403)) {
                mediaStatus = status
                assertTrue(runCatching { api.recordingPart(access, visit, 0) }.isFailure)
            }
            mediaStatus = 200
            api.recordingPart(access, visit, 0)
        }
        assertArrayEquals(scene, clip.bytes)
        val player = ExoPlayer.Builder(app).setUsePlatformDiagnostics(false).build()
        try {
            player.prepareVisit(clip, 400)
            ui.waitUntil(8000) {
                shadowOf(Looper.getMainLooper()).idle()
                player.currentTracks.groups.isNotEmpty()
            }
            val format = player.currentTracks.groups.single().getTrackFormat(0)
            assertEquals("video/avc", format.sampleMimeType)
            assertEquals(640, format.width)
            assertEquals(360, format.height)
            assertEquals(2000L, player.duration)
            assertEquals(400L, player.currentPosition)
            assertTrue(player.seekVisit(1400))
            assertTrue(player.seekVisit(200))
            assertEquals(0f, player.volume)
            assertTrue(C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)
        } finally {
            player.release()
        }
    }

    // Optional fresh outputs from the server's recording review rehearsal.
    // Keep the paired response, expiry and part offset intact through Media3.
    @Test @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun recordingGeneratedRecoveryAndLateArrival() {
        val directory = System.getenv("HAVEN_CAMERA_TEST_CLIENTS")
        Assume.assumeNotNull(directory)
        val files = java.io.File(directory!!)
        val grants = runBlocking { api.access() }.copy(people = false)
        for (name in listOf("failed", "late")) {
            val bundle = org.json.JSONArray(files.resolve("phone-$name.json").readText())
            val detail = bundle.getJSONObject(0)
            val index = bundle.getJSONObject(1)
            val id = detail.getString("visit_id")
            val recording = "$root/$id/recordings/" + index.getString("recording_id")
            val version = "?camera=entry&version=" + index.getString("path_version")
            val part = if (name == "failed") 0 else 18
            val bytes = files.resolve("phone-$name-$part.mp4").readBytes()
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests.add(request)
                    return when (request.path) {
                        "$root/$id?camera=entry" -> MockResponse().setBody(detail.toString())
                        "$recording$version&annotations=true" -> MockResponse().setBody(index.toString())
                        "$recording/parts/$part$version" -> MockResponse()
                            .setHeader("Content-Type", "video/mp4").setBody(Buffer().write(bytes))
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            val (coverage, clip) = runBlocking {
                val visit = api.detail(grants, "entry", id)
                api.recordingIndex(grants, visit, true, false) to api.recordingPart(grants, visit, part)
            }
            assertArrayEquals(bytes, clip.bytes)
            val player = ExoPlayer.Builder(app).setUsePlatformDiagnostics(false).build()
            try {
                player.prepareVisit(clip, 400)
                ui.waitUntil(8000) {
                    shadowOf(Looper.getMainLooper()).idle()
                    player.currentTracks.groups.isNotEmpty()
                }
                assertEquals("video/avc", player.currentTracks.groups.single().getTrackFormat(0).sampleMimeType)
                assertEquals(5000L, player.duration)
                for (offset in listOf(2500L, 2600L, 4900L, 2600L)) {
                    assertTrue(player.seekVisit(offset))
                    assertEquals(offset, player.currentPosition)
                    val ms = coverage.parts[part][0] + player.currentPosition.toInt()
                    assertEquals(part, coverage.partAt(ms))
                    val labels = coverage.labelsAt(ms)
                    if (name == "failed" || ms == 92500) {
                        assertTrue(labels.isEmpty())
                    } else {
                        assertEquals("dog", labels.single().sample.detail)
                        assertNull(labels.single().name)
                    }
                }
            } finally {
                player.release()
            }
        }
    }

    private lateinit var current: RecordingPlayback
    private lateinit var ended: () -> Unit
    private lateinit var session: VisitSession

    // Replace only the decoder surface. Real session, HTTPS reads, controls,
    // overlay and lifecycle. Render the matching generated frame at 400 ms.
    private fun player(dynamic: Boolean = false, initial: String = "Play", walk: (ComponentActivity) -> Unit) {
        response = RecordedEvent.detail
        strokes = RecordedEvent.paths
        val bitmap = javaClass.getResourceAsStream("/recording.png")!!.use { BitmapFactory.decodeStream(it)!! }
        Robolectric.buildActivity(ComponentActivity::class.java).use { window ->
            val activity = window.setup().get()
            activity.setContent {
                HavenCoreTheme(dynamicColor = dynamic) {
                    session = ai.havencore.companion.ui.today.rememberVisits(app.container, url, id(99))
                    val row = session.page?.items?.firstOrNull()
                    LaunchedEffect(row?.visit_id) { if (row != null) session.open(row) }
                    Surface(Modifier.fillMaxSize()) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(HavenTokens.Spacing.lg)) {
                            session.detail?.let { detail ->
                                RecordingPanel(session, detail, mapOf(member to 1, id(15) to 1)) { view, end, _, overlay ->
                                    current = view
                                    ended = end
                                    LaunchedEffect(view) { view.picture(view.offset!! * 1000L) }
                                    Box(Modifier.aspectRatio(16f / 9)) {
                                        Image(bitmap.asImageBitmap(), null, Modifier.matchParentSize())
                                        overlay()
                                    }
                                }
                            }
                        }
                    }
                }
            }
            tap("Open recording")
            await(initial)
            walk(activity)
        }
    }

    private fun seek(ms: Int) {
        ui.onNodeWithContentDescription("Recording position").performSemanticsAction(SemanticsActions.SetProgress) {
            assertTrue(it(ms.toFloat()))
        }
        ui.waitUntil(5000) {
            shadowOf(Looper.getMainLooper()).idle()
            !session.checkingRecording && session.recording?.target == ms
        }
    }

    @Test fun recordingLeadingGapAndPhoneLockClearThePlayer() {
        coverage = coverage.replace(RecordedEvent.intervals,
            """"parts":[[300,2300],[2300,4300],[4300,6300]],"gaps":[[0,300]]""")
        player(initial = "Play next part") {
            assertFalse(paths.any { "/parts/" in it })
            tap("Play next part")
            await("Pause")
            assertEquals(0, current.offset)
            assertEquals(300, current.target)
            assertEquals(1, paths.count { it == part })
            lock.setKeyguardLocked(true)
            ui.mainClock.advanceTimeBy(600)
            ui.waitForIdle()
            assertEquals(R.string.visit_locked, session.failure)
            assertNull(session.detail)
            assertNull(session.recording)
        }
    }

    @Test fun recordingControlsJoinPauseGapSeekBackwardAndDropCorrectedName() = player { activity ->
        assertEquals(0, current.offset)
        assertFalse(paths.any { it.endsWith("annotations=true") || it == pathRead })
        val beforeSeek = paths.size
        seek(400)
        assertEquals(listOf(item, recording + query), paths.drop(beforeSeek).filterNot { it.endsWith("/access") })
        tap("Boxes")
        await("0.400 / 6.300 s")
        ui.waitUntil(5000) { shadowOf(Looper.getMainLooper()).idle(); !session.checkingRecording }
        ui.onNodeWithText("Labels").cameraEnter()
        await("1 · Person 1 · Robin")
        await("2 · Animal 1 · Possible cat")
        await("94% class confidence · 0.400 s measured in this segment")
        renderScreen("recording-boxes", activity, "visits")
        val beforePlay = paths.size
        tap("Play")
        await("Pause")
        assertEquals(listOf(item, "$recording$query&annotations=true"),
            paths.drop(beforePlay).filterNot { it.endsWith("/access") })
        assertTrue(current.playing)
        tap("Pause")
        tap("Play")
        await("Pause")
        ui.runOnIdle { ended() }
        await("Play next part")
        await("Video gap · 2.000 to 2.300 s")
        assertNull(session.recording?.clip)
        renderScreen("recording-gap", activity, "visits")
        tap("Play next part")
        await("Pause")
        assertEquals(1, current.part)
        assertEquals(0, current.offset)
        ui.runOnIdle { ended() }
        await("4.300 / 6.300 s")
        assertEquals(2, current.part)
        ui.runOnIdle { ended() }
        await("Replay")
        seek(400)
        await("1 · Person 1 · Robin")
        assertEquals(2, paths.count { it == part })
        val stale = ended
        annotations = annotations.replace("Robin", "Taylor")
        tick()
        await("Open recording")
        assertNull(session.recording)
        assertEquals(R.string.recording_changed, session.mediaError)
        ui.onNodeWithText("Robin", substring = true).assertDoesNotExist()
        ui.runOnIdle { stale() }
        assertNull(session.recording)
        tap("Open recording")
        await("Play")
        assertFalse(current.mode.annotated)
        seek(400)
        ui.onNodeWithText("Labels").cameraEnter()
        await("1 · Person 1 · Taylor")
        assertFalse(current.mode.boxes)
        indexStatus = 403
        tick()
        ui.waitUntil(5000) { shadowOf(Looper.getMainLooper()).idle(); session.failure != null }
        assertNull(session.recording)
        assertNull(session.detail)
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 2f)
    @OptIn(ExperimentalTestApi::class)
    fun recordingOverviewKeyboardAndLargeText() = player { activity ->
        val slider = ui.onNodeWithContentDescription("Recording position")
        slider.cameraFocus()
        slider.performKeyInput { pressKey(Key.DirectionRight) }
        await("0.100 / 6.300 s")
        seek(400)
        ui.onNodeWithText("Labels").cameraEnter()
        await("1 · Person 1 · Robin")
        ui.onNodeWithText("Labels").cameraFocus()
        renderScreen("recording-narrow", activity, "visits")
        ui.onNodeWithText("Path overview").cameraEnter()
        await("Recorded path timeline")
        assertEquals(600, current.target)
        ui.onNodeWithText("Recorded path timeline").cameraEnter()
        await("Hide text timeline")
        ui.onNodeWithText("2 of 5", substring = true).cameraEnter()
        await("0.400 / 6.300 s")
        ui.onNodeWithText("Event recording").performScrollTo()
        renderScreen("recording-still", activity, "visits")
        ui.onNodeWithText("Recorded path timeline").cameraEnter()
        await("Hide text timeline")
        ui.onNodeWithText("Gap · new start", substring = true).performScrollTo()
        renderScreen("recording-text", activity, "visits")
        ui.onNodeWithText("Animal 1").cameraEnter()
        ui.waitUntil(5000) { shadowOf(Looper.getMainLooper()).idle(); current.path?.member_id == id(15) }
        ui.onNodeWithText("Event recording").performScrollTo()
        renderScreen("recording-single", activity, "visits")
        strokes = strokes.substringBefore("\"items\"") + """"items":[],"next":null}"""
        tick()
        await("Open recording")
        assertNull(session.recording)
        assertEquals(R.string.recording_changed, session.mediaError)
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun recordingNoMeasurementsCleanRetryAndRevisedVisit() = player(dynamic = true) { activity ->
        seek(400)
        annotations = coverage.dropLast(1) + ""","strokes":[]}"""
        ui.onNodeWithText("Labels").cameraEnter()
        await(app.getString(R.string.recording_no_paths))
        renderScreen("recording-unmeasured", activity, "visits")
        annotations = RecordedEvent.annotated.replace("0.94", "1.2")
        tap("Boxes")
        await("Open recording")
        assertEquals(R.string.recording_overlay_error, session.mediaError)
        assertNull(session.recording)
        tap("Open recording")
        await("Play")
        response = imageFree
        ui.runOnIdle { session.refreshVisit() }
        ui.waitUntil(5000) { shadowOf(Looper.getMainLooper()).idle(); session.detail?.recording == null }
        assertNull(session.recording)
        assertEquals(R.string.recording_changed, session.mediaError)
    }

    @Test fun playbackRequiresOneExactOwnerAndAnInRangeSighting() = runBlocking {
        val grants = api.access()
        val earlier = "2026-12-20T15:19:59Z"
        for (bad in listOf(
            details.replace(photo, clip),
            details.replace("unmatched", "no_face"),
            details.replace(""""observation_id":"$first","kind"""", """"observation_id":"${id(10)}","kind""""),
            details.replace(""""start_at":"$start","end_at":"$last"""", """"start_at":"$earlier","end_at":"$start""""),
            details.replace(""""start_at":"$start"""", """"start_at":"2026-12-20T15:20:01Z""""),
            details.replace(""""member_id":"$member","kind":"clip"""", """"member_id":"${id(11)}","kind":"clip""""),
        )) {
            assertNotEquals(details, bad)
            response = bad
            assertTrue(runCatching { api.detail(grants, "entry", visit) }.exceptionOrNull() is IllegalArgumentException)
        }
        assertTrue(paths.none { "/evidence/" in it })
    }

    @Test fun pathsCheckVersionStrokeOrderAndHalfOpenClipRange() = runBlocking {
        val current = api.access()
        val older = api.detail(current, "entry", visit)
        assertTrue(runCatching { api.paths(current, older, null) }.isFailure)
        assertFalse(pathRead in paths)
        response = connected
        val detail = api.detail(current, "entry", visit)
        val file = detail.evidence.first()
        val path = api.paths(current, detail, null).items.single()
        val anchor = detail.observations.first()
        assertEquals(800L, path.clipOffset(anchor, path.points[1], file))
        assertNull(path.clipOffset(anchor, path.points[3], file))
        assertNull(path.clipOffset(anchor, path.points[1], file.copy(member_id = id(14))))
        assertNull(path.clipOffset(anchor, path.points[1], file.copy(expires_at = start)))
        assertNull(path.clipOffset(anchor, path.points[1], file.copy(start_at = last)))
        for (bad in listOf(
            measured.replace("entry", "drive"), measured.replace(visit, peer), measured.replace(version, proof),
            measured.replace(member, id(11)), measured.replace(first, id(10)),
            measured.replaceFirst("true}", "false}"), measured.replace("800", "1400"),
            measured.replace("0.32", "1.5"), measured.replace("null", "\"$cursor\""),
        )) {
            strokes = bad
            assertTrue(runCatching { api.paths(current, detail, null) }.isFailure)
        }
        assertTrue(paths.none { "/evidence/" in it })
    }

    private fun showPaths() {
        tap(title)
        await(app.getString(R.string.visit_alert_unknown))
        scrollTo("Show object paths")
        await("Show object paths")
        assertFalse(pathRead in paths)
        ui.onNodeWithText("Show object paths").cameraEnter()
        await("Play path")
        ui.onNodeWithContentDescription("Path position").assertExists()
    }

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun reportPathsRecheckVersionAndKeepOnlyTheSameMeasurement() {
        runBlocking { settings.setDynamicColor(true) }
        response = imageFree
        open {
            showPaths()
            ui.onNodeWithContentDescription("Next point").cameraEnter()
            val second = "2 of 5 · +0.800 s · Right · Up"
            ui.onNodeWithText(second, substring = true).assertExists()
            val b = "b".repeat(64)
            response = imageFree.replace(version, b)
            strokes = measured.replace(version, b)
            pathStatus = 409
            tap("Play path")
            ui.waitUntil(8000) { shadowOf(Looper.getMainLooper()).idle(); pathRead.replace(version, b) in paths }
            await("Play path")
            ui.onNodeWithText(second, substring = true).assertExists()
            sheet("report-path")
            val c = "c".repeat(64)
            response = imageFree.replace(version, c).replace(member, id(65)).replace(first, id(66))
            strokes = measured.replace(version, c).replace(member, id(65)).replace(first, id(66))
            tick()
            ui.waitUntil(8000) { shadowOf(Looper.getMainLooper()).idle(); pathRead.replace(version, c) in paths }
            await("Play path")
            ui.onNodeWithText(second, substring = true).assertDoesNotExist()
            ui.onNodeWithText("1 of 5", substring = true).assertExists()
            strokes = strokes.substringBefore("\"items\"") + """"items":[],"next":null}"""
            refreshVisit()
            await(app.getString(R.string.path_empty))
            ui.onNodeWithContentDescription("Path position").assertDoesNotExist()
            assertTrue(paths.none { "/evidence/" in it })
        }
    }

    @Test fun pathsAreReadableWithoutMediaAndWithdrawnBeforeReplay() {
        response = imageFree
        open {
            showPaths()
            ui.onNodeWithContentDescription("Next point").cameraEnter()
            ui.onNodeWithText("2 of 5 · +0.800 s · Right · Up", substring = true).assertIsDisplayed()
            sheet("path")
            ui.onNodeWithContentDescription("Path position").performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(3f) }
            ui.onNodeWithText("Gap · new start", substring = true).assertExists()
            tap("Text path timeline")
            ui.onNodeWithText("5 of 5", substring = true).cameraEnter()
            sheet("path-text")
            tap("Hide text timeline")
            tap("Play path")
            await("Pause path")
            ui.mainClock.advanceTimeBy(900)
            tap("Pause path")
            strokes = measured.substringBefore("\"items\"") + """"items":[],"next":null}"""
            tap("Play path")
            await(app.getString(R.string.path_empty))
            ui.onNodeWithContentDescription("Path position").assertDoesNotExist()
            assertEquals(3, paths.count { it == pathRead })
            assertTrue(paths.none { "/evidence/" in it })
            await("Sequence")
            sheet("path-withdrawn")
        }
    }

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun pathsKeepSimultaneousObjectsSeparateAndDropPausedMeasurements() {
        val dog = """{"id":"${id(14)}","member_id":"${id(15)}","observed_at":"$last","kind":"object",
            "label":"animal","validity":"current"}"""
        val single = """{"member_id":"${id(15)}","anchor_id":"${id(14)}","simplified":false,
            "points":[{"ms":0,"x":0.5,"y":0.5,"start":true}]}"""
        response = imageFree.replace("\"coverage\"]", "\"coverage\",\"animal\"]")
            .replace("}],\n        \"links\"", "},$dog],\n        \"links\"")
        strokes = measured.replace("}],\"next\"", "},$single],\"next\"")
        open {
            showPaths()
            ui.onNodeWithContentDescription("Choose tracked object").cameraEnter()
            tap("Animal 1")
            ui.onNodeWithText("1 of 1", substring = true).assertExists()
            ui.onNodeWithContentDescription("Path position").assertDoesNotExist()
            sheet("path-single")
            strokes = measured
            ui.mainClock.advanceTimeBy(11_000)
            await(app.getString(R.string.path_empty))
            assertTrue(paths.none { "/evidence/" in it })
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.5f)
    fun pathsNarrowKeyboardAndStaleView() {
        response = imageFree.replace(""""outcome":"unmatched","quality":0.83""",
            """"outcome":"no_face","reason":"low_sharpness"""")
        open {
            showPaths()
            ui.onNodeWithText("Play path").cameraFocus()
            ui.onNodeWithText("Play path", useUnmergedTree = true).assertReadable("Play")
            sheet("path-narrow")
            ui.onNodeWithText("Hide paths").cameraEnter()
            scrollTo("The face was too blurry.")
            sheet("path-quality")
            scrollTo("Show object paths")
            tap("Show object paths")
            await("Play path")
            revoke = 409
            tap("Play path")
            await(app.getString(R.string.visit_changed))
            cleared()
        }
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1100dp-mdpi")
    fun pathsRevocationWhileRechecking() {
        runBlocking { settings.setDynamicColor(true) }
        response = connected
        open {
            showPaths()
            sheet("path-tablet")
            hold = true
            tap("Play path")
            ui.waitUntil(8000) { shadowOf(Looper.getMainLooper()).idle(); paths.count { it == pathRead } == 2 }
            permissions = permissions.replace("true", "false")
            gate.countDown()
            await(app.getString(R.string.visit_changed))
            cleared()
        }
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
            assertTrue(player.seekVisit(800))
            assertFalse(player.playWhenReady)
            assertEquals(800L, player.currentPosition)
            assertFalse(player.seekVisit(2000))
            assertEquals(0f, player.volume)
            assertTrue(C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)
        } finally {
            player.release()
        }
    }
}
