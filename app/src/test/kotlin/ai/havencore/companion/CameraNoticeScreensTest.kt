package ai.havencore.companion

import ai.havencore.companion.net.TodayApi
import ai.havencore.companion.pairing.*
import ai.havencore.companion.push.CameraNoticeInbox
import ai.havencore.companion.push.CameraNotifier
import ai.havencore.companion.push.NoticeAccess
import android.Manifest
import android.app.NotificationManager
import android.provider.Settings
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import java.util.concurrent.ConcurrentLinkedQueue
import javax.crypto.KeyGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/** The notification history inside Camera events and the Camera notifications card in Settings,
 * drawn from hand-written notifications about two invented cameras. The picture is the drawn
 * doorway from VisitorsTest. Nothing here comes from a camera or a real server. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h840dp-mdpi")
class CameraNoticeScreensTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val settings get() = app.container.settings
    private val server = MockWebServer()
    private val url get() = server.url("/").toString().trimEnd('/')
    private val root = "/api/companion/pairing"
    private val events = "$root/camera-events"
    private val inbox = "$root/camera-notifications"
    private val walk = "20261220-101500-porch"
    private val later = "20261220-101800-porch"
    private val cat = "20261220-094200-yard"
    private val gone = "20261219-070000-yard"
    private val first = "0d6a6a3e-7f0e-4d0b-9a55-3f2d1c9b8e11"
    private val risen = "1e7b7b4f-8a1f-4e1c-8b66-4a3e2d0c9f22"
    private val other = "2f8c8c5a-9b2a-4f2d-9c77-5b4f3e1d0a33"
    private val lost = "4b0e0e7c-bd4c-4b4f-9e99-7d6b5a3f2c55"
    private val testId = "3a9d9d6b-ac3b-4a3e-8d88-6c5a4f2e1b44"
    private val requests = ConcurrentLinkedQueue<RecordedRequest>()
    private val seen = ConcurrentLinkedQueue<String>()
    /** What the stand-in answers for the notification routes: 0 lists [rows], else this status. */
    @Volatile private var status = 403
    @Volatile private var problem = "notify_access_required"
    @Volatile private var pushAccepted = true
    @Volatile private var rows = emptyList<String>()
    private lateinit var client: OkHttpClient.Builder
    private lateinit var store: PairingStore

    private fun notice(
        id: String, event: String, level: String, kind: String = "first", visit: String = event, previous: String? = null,
        more: Int = 0, created: String, seen: Boolean = false, text: String,
    ) = """{"id":"$id","kind":"$kind","visit":"$visit","event":"$event","camera":"${event.drop(16)}",
        "camera_name":"${event.drop(16).replaceFirstChar { it.uppercase() }}",
        "started_at":"2026-12-20T${event.substring(9, 11)}:${event.substring(11, 13)}:00-08:00","level":"$level",
        "current_level":"$level","previous_level":${previous?.let { "\"$it\"" }},"sentence":"$text","more":$more,
        "thumb":"$events/$event/thumb.jpg?kind=subject&size=1&v=3f9c2a7e51b04d68","created_at":"$created",
        "expires_at":"2099-01-01T00:00:00+00:00","seen_at":${if (seen) "\"2026-12-20T12:00:00+00:00\"" else "null"}}"""

    private val test = """{"id":"$testId","kind":"test","visit":null,"event":null,"camera":null,"camera_name":null,
        "started_at":null,"level":null,"current_level":null,"previous_level":null,
        "sentence":"This is a test notification from HavenCore. No camera event happened.","more":0,"thumb":null,
        "created_at":"2026-12-20T09:00:00+00:00","expires_at":"2099-01-01T00:00:00+00:00","seen_at":null}"""

    /** A visit that rose from notable to a concern, a seen cat, a test and an event that is gone. */
    private val week get() = listOf(
        notice(risen, later, "concern", "escalation", walk, "notable", 2, "2026-12-20T18:19:00+00:00",
            text = "The same person came back and tried the door handle."),
        notice(first, walk, "notable", created = "2026-12-20T18:16:00+00:00", text = "Someone walked up to the door and waited."),
        notice(other, cat, "notable", created = "2026-12-20T17:43:00+00:00", seen = true, text = "A cat sat on the wall for a while."),
        test,
        notice(lost, gone, "concern", created = "2026-12-19T15:01:00+00:00", text = "A van stopped at the gate."),
    )

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)
    private fun refuse(code: Int, detail: String) = MockResponse().setResponseCode(code)
        .setHeader("Content-Type", "application/json").setBody("""{"detail":"$detail"}""")
    private fun report(id: String) = """{"id":"$id","camera":"${id.drop(16)}","camera_name":"Porch",
        "started_at":"2026-12-20T18:15:00+00:00","duration_ms":0,"state":"empty","labels":{},"names":[],
        "verdict":{"level":"concern","reason":"The same person came back and tried the door handle.","by":"model","at":null,"pictures":false,"seen":null},
        "has_video":false,"stored":"local","video":null,"subjects":[]}"""

    @Before fun setup() {
        val jpeg = syntheticDoorway(coat = "#4F7FB5")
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
                val body = request.body.readUtf8()
                if (!path.startsWith("$root/")) return MockResponse().setResponseCode(404)
                if (request.getHeader("Authorization") != "Bearer synthetic") return refuse(401, "Invalid or missing credential")
                if (path.startsWith(events)) {
                    val name = path.substringBefore('?').removePrefix(events)
                    return when {
                        name.isEmpty() -> json("""{"events":[],"cameras":[{"id":"porch","name":"Porch"},{"id":"yard","name":"Yard"}],"next":null,"truncated":false}""")
                        name.endsWith("/thumb.jpg") -> MockResponse().setHeader("Content-Type", "image/jpeg").setBody(Buffer().write(jpeg))
                        name == "/$later" || name == "/$walk" -> json(report(name.drop(1)))
                        else -> refuse(404, "not_found")
                    }
                }
                if (!path.startsWith(inbox)) return MockResponse().setResponseCode(404)
                if (status != 0) return refuse(status, problem)
                val name = path.removePrefix(inbox)
                return when {
                    request.method == "POST" && name == "/seen" -> {
                        Regex("[0-9a-f-]{36}").findAll(body).forEach { seen.add(it.value) }
                        json("""{"seen":1}""")
                    }
                    request.method == "POST" -> json("""{"notifications":[],"push":$pushAccepted}""")
                    else -> json("""{"notifications":[${rows.joinToString(",")}]}""")
                }
            }
        }
        server.start()
        store = PairingStore(folder.root) { key }
        store.save(Pairing(url, "c482f11a-605b-4e11-b5d0-06fc90728569", "Phone", "synthetic", true))
        val api = PairingApi(client)
        val controller = PairingController(store, api)
        ReflectionHelpers.setField(app.container, "todayApi", TodayApi(client.build()))
        ReflectionHelpers.setField(app.container, "pairing", controller)
        ReflectionHelpers.setField(app.container, "cameraNotices", CameraNoticeInbox(store, controller, settings,
            CameraNotifier(app), NoticeLedger(folder.root), api))
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        runBlocking {
            settings.update(url, "Phone")
            settings.setDefaultAssistantPromptSeen(true)
            settings.setWallDisplayEnabled(false)
            settings.setDynamicColor(false)
            settings.setCameraNotify(true)
            settings.setCameraNotifyLock(false)
            settings.setPushEnabled(false)
            settings.setPushEndpoint(null)
        }
    }

    @After fun close() {
        server.shutdown()
        // The credential goes to the paired routes only, and the one write is the seen mark.
        assertTrue(requests.none { !it.path!!.startsWith("$root/") && it.getHeader("Authorization") != null })
        assertTrue(requests.filter { it.path!!.startsWith(inbox) && it.method == "POST" }
            .all { it.path == inbox || it.path == "$inbox/seen" })
    }

    private fun until(check: () -> Boolean) = ui.waitUntil(10_000) {
        shadowOf(android.os.Looper.getMainLooper()).idle()
        Snapshot.sendApplyNotifications()
        check()
    }
    private fun await(text: String) {
        try {
            ui.awaitContent(text)
        } catch (timeout: ComposeTimeoutException) {
            val roots = ui.onAllNodes(isRoot())
            val trees = roots.fetchSemanticsNodes().indices.joinToString { roots[it].printToString() }
            throw AssertionError("Waiting for $text. Requests ${requests.map { it.method + " " + it.path }}. $trees", timeout)
        }
    }
    private fun tap(text: String) {
        ui.waitForIdle()
        ui.onAllNodesWithText(text).onLast().performClick()
        ui.waitForIdle()
    }
    private fun icon(text: String) {
        ui.waitForIdle()
        ui.onAllNodesWithContentDescription(text).onLast().performClick()
        ui.waitForIdle()
    }
    private fun find(text: String) = until {
        runCatching { ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text)) }.isSuccess
    }
    private fun ActivityScenario<MainActivity>.render(name: String) {
        ui.waitForIdle()
        onActivity { renderScreen(name, it, "notices") }
        Snapshot.sendApplyNotifications()
    }
    private fun asked(what: String) = requests.count { "${it.method} ${it.path!!.removePrefix(root)}".startsWith(what) }
    private fun gone(text: String) = until { ui.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

    /** Camera events, then its Notifications entry. */
    private fun history(block: ActivityScenario<MainActivity>.() -> Unit) {
        requests.clear()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val more = (hasText("More") or hasContentDescription("More")) and isSelectable()
            until { ui.onAllNodes(more).fetchSemanticsNodes().isNotEmpty() }
            ui.onNode(more).performClick()
            ui.onNode(hasSetTextAction()).performTextReplacement("Camera events")
            tap("Camera events")
            await("Recorded events")
            // Nothing is asked for until the history is opened.
            assertEquals(0, requests.count { it.method == "GET" && it.path!!.startsWith(inbox) })
            icon("Camera notifications, last 7 days")
            await("Camera notifications")
            scenario.block()
        }
    }

    @Test fun notAllowedYetIsExplained() = history {
        // The owner has not turned it on for this phone: the state of every phone today.
        await("Not turned on for this phone")
        ui.onNodeWithText(app.getString(R.string.note_denied)).assertIsDisplayed()
        ui.onNodeWithText("Mark all as seen").assertDoesNotExist()
        render("denied")
        assertEquals(1, asked("GET /camera-notifications?limit=50"))
        // The owner turns it on, and a refresh shows the list.
        status = 0
        rows = week
        icon("Refresh")
        await("The same person came back and tried the door handle.")
        ui.onNodeWithText("Not turned on for this phone").assertDoesNotExist()
        // Back returns to the events, and the history is asked for again the next time.
        onActivity { it.onBackPressedDispatcher.onBackPressed() }
        await("Recorded events")
        ui.onNodeWithText("The same person came back and tried the door handle.").assertDoesNotExist()
    }

    @Test fun listGroupsAVisitAndOpensItsEvent() {
        status = 0
        rows = week
        history {
            await("The same person came back and tried the door handle.")
            // One card for the visit that rose, with the notification it replaced beneath.
            ui.onNodeWithText("Now a concern (was notable)").assertIsDisplayed()
            ui.onNodeWithText("and 2 more events since").assertIsDisplayed()
            ui.onNodeWithText("Earlier · Notable · Dec 20, 2026, 10:15", substring = true).assertIsDisplayed()
            ui.onNodeWithText("Someone walked up to the door and waited.").assertDoesNotExist()
            // The home's own clock, though this phone is in another zone.
            ui.onAllNodesWithText("Dec 20, 2026, 10:18", substring = true).onFirst().assertIsDisplayed()
            until { ui.onAllNodesWithContentDescription("Notification picture").fetchSemanticsNodes().size >= 2 }
            render("list")
            fun state(text: String) = ui.onNode(hasAnyDescendant(hasText(text)) and SemanticsMatcher("has a state") {
                it.config.getOrNull(SemanticsProperties.StateDescription) != null
            }, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.StateDescription]
            assertEquals("New", state("The same person came back and tried the door handle."))
            find("A cat sat on the wall for a while.")
            assertEquals("Seen", state("A cat sat on the wall for a while."))
            // A test says that it is one and opens nothing.
            find("This is a test notification from HavenCore. No camera event happened.")
            ui.onNodeWithText("Test").assertIsDisplayed()
            tap("This is a test notification from HavenCore. No camera event happened.")
            assertTrue(seen.isEmpty())
            // Opening the visit opens its newest event and marks the whole visit seen.
            find("The same person came back and tried the door handle.")
            tap("The same person came back and tried the door handle.")
            await("Nothing moved, so only the report was kept.")
            assertEquals(1, requests.count { it.path == "$events/$later" })
            until { seen.toSet() == setOf(risen, first) }
            onActivity { it.onBackPressedDispatcher.onBackPressed() }
            await("Camera notifications")
            assertEquals("Seen", state("The same person came back and tried the door handle."))
            // An event that was deleted since: the list stays, with a line that says so.
            find("A van stopped at the gate.")
            tap("A van stopped at the gate.")
            find(app.getString(R.string.note_gone))
            ui.onNodeWithContentDescription("Back to events").assertExists()
            until { lost in seen }
            // The rest in one step.
            find("Mark all as seen")
            tap("Mark all as seen")
            until { testId in seen }
            gone("Mark all as seen")
            assertEquals(setOf(risen, first, lost, testId), seen.toSet())
        }
    }

    @Test fun emptyErrorsAndOlderServer() {
        status = 0
        history {
            await("No notifications in the last 7 days")
            render("empty")
            status = 503; problem = "camera_unavailable"
            icon("Refresh")
            await(app.getString(R.string.evt_camera_down))
            status = 404; problem = "Not Found"
            tap("Retry")
            await(app.getString(R.string.note_unsupported))
            status = 401; problem = "Invalid or missing credential"
            tap("Retry")
            await(app.getString(R.string.room_revoked))
            ui.onNodeWithText("No notifications in the last 7 days").assertDoesNotExist()
        }
    }

    @Test fun switchedOffPhoneAndDeniedAndroidPermissionAreToldInTheList() {
        status = 0
        rows = week
        runBlocking { settings.setCameraNotify(false) }
        history {
            await(app.getString(R.string.note_phone_off))
            ui.onNodeWithText("The same person came back and tried the door handle.").assertExists()
        }
        runBlocking { settings.setCameraNotify(true) }
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        history {
            await(app.getString(R.string.note_android_off))
            ui.onNodeWithText("Allow").assertHasClickAction()
            ui.onNodeWithText(app.getString(R.string.note_phone_off)).assertDoesNotExist()
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.3f)
    fun narrowDarkLargeText() {
        status = 0
        rows = week
        history {
            await("The same person came back and tried the door handle.")
            until { ui.onAllNodesWithContentDescription("Notification picture").fetchSemanticsNodes().isNotEmpty() }
            render("narrow")
        }
    }

    /** Settings, then the Camera notifications card opened. */
    private fun card(block: ActivityScenario<MainActivity>.() -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            until { ui.onAllNodesWithContentDescription("Settings").fetchSemanticsNodes().isNotEmpty() }
            ui.onAllNodesWithContentDescription("Settings").onLast().performClick()
            await("Camera notifications")
            ui.onNodeWithText("Camera notifications").performScrollTo().performClick()
            await("Notify on this phone")
            scenario.block()
        }
    }
    private fun reach(text: String) = until { runCatching { ui.onNodeWithText(text).performScrollTo() }.isSuccess }
    private fun switch(text: String) = ui.onNode(hasText(text) and isToggleable())

    @Test fun settingsShowTheServersAnswerAndThePhonesOwnSwitches() = card {
        // Not allowed by the owner, which is how every phone starts.
        reach(app.getString(R.string.note_status_denied))
        switch("Notify on this phone").assertIsOn()
        switch(app.getString(R.string.note_lock)).assertIsOff()
        ui.onNodeWithText(app.getString(R.string.note_lock_off)).assertExists()
        render("settings-denied")
        assertEquals(NoticeAccess.NotGranted, app.container.cameraNotices.status.value.access)
        // Allowed, but push is not set up on this phone.
        status = 0
        app.container.cameraNotices.refresh()
        reach(app.getString(R.string.note_status_granted))
        reach(app.getString(R.string.note_push_off))
        render("settings")
        // What a locked screen shows is the phone's own choice.
        reach(app.getString(R.string.note_lock))
        switch(app.getString(R.string.note_lock)).performClick()
        until { runBlocking { settings.cameraNotifyLockFlow.first() } }
        ui.onNodeWithText(app.getString(R.string.note_lock_off)).assertDoesNotExist()
        // The way to Android's own channel settings.
        reach("Sound and importance")
        tap("Sound and importance")
        onActivity {
            val started = shadowOf(it).nextStartedActivity
            assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, started.action)
            assertEquals(app.packageName, started.getStringExtra(Settings.EXTRA_APP_PACKAGE))
        }
        // Off on this phone: said plainly, the hint destination is withdrawn, nothing is posted.
        reach("Notify on this phone")
        switch("Notify on this phone").performClick()
        reach(app.getString(R.string.note_status_off))
        switch(app.getString(R.string.note_lock)).assertIsNotEnabled()
        until { !runBlocking { settings.cameraNotifyFlow.first() } }
    }

    @Test fun settingsExplainADeniedAndroidPermission() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        card {
            reach(app.getString(R.string.note_permission_denied))
            render("settings-android-denied")
            tap("Open system settings")
            onActivity {
                assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, shadowOf(it).nextStartedActivity.action)
            }
            // Turning the switch off and on asks Android for the permission, here where it is wanted.
            reach("Notify on this phone")
            switch("Notify on this phone").performClick()
            gone(app.getString(R.string.note_permission_denied))
            switch("Notify on this phone").performClick()
            onActivity {
                val asked = shadowOf(it).lastRequestedPermission
                assertEquals(listOf(Manifest.permission.POST_NOTIFICATIONS), asked.requestedPermissions.toList())
            }
        }
        assertTrue(app.getSystemService(NotificationManager::class.java).activeNotifications.isEmpty())
    }

    @Test fun pushLinesFollowTheServerAndThePhone() = runBlocking {
        // Push ready on the phone and accepted by the server.
        settings.setPushDistributorPkg("org.example.distributor")
        settings.setPushEnabled(true)
        settings.setPushEndpoint("https://push.example.invalid/upTopicA")
        status = 0
        try {
            card {
                reach(app.getString(R.string.note_status_granted))
                // No distributor is installed in this test, so push is not ready on the phone.
                reach(app.getString(R.string.note_push_off))
            }
        } finally {
            settings.setPushEnabled(false)
            settings.setPushEndpoint(null)
            settings.setPushDistributorPkg(null)
        }
    }
}
