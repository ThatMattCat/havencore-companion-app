package ai.havencore.companion

import ai.havencore.companion.push.PushNotifier
import ai.havencore.companion.ui.today.Destination
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h840dp-mdpi")
class HomeDashboardTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val settings get() = app.container.settings
    private val server = MockWebServer()
    private val requests = ConcurrentLinkedQueue<String>()
    private val frames = ConcurrentLinkedQueue<String>()
    @Volatile private var failed: Set<String> = emptySet()
    @Volatile private var quiet = false
    @Volatile private var longName = false
    @Volatile private var noTools = false

    @Before fun setup() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add("${request.method} ${request.path}")
                val path = request.requestUrl!!.encodedPath.removePrefix("/api/")
                if (path in failed || "*" in failed) return MockResponse().setResponseCode(503)
                if (path == "/ws/chat") return MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onMessage(webSocket: WebSocket, text: String) { frames.add(text) }
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(1000, null)
                    }
                })
                val title = if (longName) "Turn off the lights in the downstairs studio and hallway?"
                    else "Turn off the studio lights?"
                val body = when (path) {
                    "autonomy/status" -> """{"running":true,"paused":false,"mqtt_connected":false,
                        "runs_last_hour":3,"timezone":"UTC","deferred_runs_pending":1}"""
                    "autonomy/items" -> if (quiet) """{"items":[]}""" else """{"items":[
                        {"id":"a","kind":"act","enabled":true,"config":{"confirmation_timeout_sec":600}},
                        {"id":"b","kind":"reminder","enabled":true,"name":"Bring in the herbs",
                         "next_fire_at":"2026-12-21T18:15:00Z"},
                        {"id":"c","kind":"routine","enabled":true,"name":"Porch lights on",
                         "next_fire_at":"2026-12-21T19:30:00Z"}]}"""
                    "autonomy/runs/awaiting" -> if (quiet) """{"runs":[]}""" else """{"runs":[
                        {"id":"1","kind":"act","status":"awaiting_confirmation","summary":"$title",
                         "agenda_item_id":"a","triggered_at":"${Instant.now()}",
                         "action_audit":[{"tool":"studio_lights","outcome":"pending",
                         "rationale":"Both lights are on. No motion for 30 minutes."}]}]}"""
                    "autonomy/runs" -> """{"runs":[{"id":"2","kind":"routine","status":"ok","summary":"Hall lights on"}]}"""
                    "autonomy/events/summary" -> """{"runs_last_24h_by_source":{"cron":5,"mqtt":2},
                        "webhook":{"items":[{"name":"internal binding"}]}}"""
                    "memory/l4/proposals" -> if (quiet) """{"proposals":[]}""" else
                        """{"proposals":[{"id":"m","text":"Sample suggestion"}]}"""
                    "status" -> """{"agent":{"healthy":true,"name":"Selene"},"database":{"connected":true},
                        "llm":{"healthy":true,"models":{"data":[{"id":"demo-model"}]}},
                        "mcp":{"connected_servers":["garden"],"failed_servers":{"lights":"internal error"},
                        "disconnected_servers":{"lights":"internal error"}}}"""
                    "ha/entities/summary" -> """{"domains":[{"domain":"light","active":2,"total":4},
                        {"domain":"switch","active":0,"total":1}]}"""
                    "tools" -> if (noTools) """{"tools_by_server":{},"total":0}""" else
                        """{"tools_by_server":{"garden":[{"name":"weather","description":"Local forecast"},
                           {"name":"sunrise","description":"Find daylight hours"}],"media":[{"name":"play"}]},"total":3}"""
                    "conversations" -> """{"conversations":[{"id":3,"session_id":"thread","message_count":6,
                        "created_at":"2026-12-20T17:00:00Z","metadata":{"rolling_summary":"Evening plans"}}]}"""
                    "conversations/thread/resume", "conversations/warm%3Flink%23id/resume" ->
                        """{"session_id":"thread","resumed":true,"messages":[{"role":"user","content":"Prior question"}]}"""
                    else -> return MockResponse().setResponseCode(404)
                }
                return MockResponse().setBody(body)
            }
        }
        server.start()
        runBlocking {
            settings.update(server.url("/").toString(), "Test")
            settings.setDefaultAssistantPromptSeen(true)
            settings.setWallDisplayEnabled(false)
            settings.setDynamicColor(false)
        }
    }

    @After fun close() = server.shutdown()

    private fun phone(check: ActivityScenario<MainActivity>.() -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            await(if (quiet) "Resume chat" else "Review run")
            scenario.check()
        }
    }

    private fun await(text: String) {
        ui.awaitContent(text)
    }

    private fun renderSheet(name: String, title: String) {
        val root = ui.onNodeWithText(title).fetchSemanticsNode().root as androidx.compose.ui.platform.ViewRootForTest
        ui.runOnIdle { renderView(name, root.view) }
    }

    private fun tap(title: String) = ui.onNodeWithText(title).performClick()
    private fun icon(title: String) = ui.onNodeWithContentDescription(title).performClick()
    private fun tab(title: String) = ui.onNode(hasText(title) and isSelectable()).performClick()
    private fun search(query: String) = ui.onNode(hasSetTextAction()).performTextReplacement(query)

    private fun ActivityScenario<MainActivity>.render(file: String) {
        ui.waitForIdle()
        onActivity {
            val view = it.findViewById<View>(android.R.id.content)
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            val folder = File("build/reports/hc08").apply { mkdirs() }
            File(folder, "$file.png").outputStream().use { stream -> image.compress(Bitmap.CompressFormat.PNG, 100, stream) }
            image.recycle()
        }
    }

    @Test fun reviewAndResume() = phone {
        await("Evening plans")
        render("light")
        val chat = ui.onNodeWithText("Evening plans").performScrollTo()
        val position = chat.fetchSemanticsNode().boundsInRoot
        render("explore")
        tap("Review run")
        await("Action details")
        renderSheet("run", "Action details")
        ui.onNodeWithText("studio_lights", substring = true).assertExists()
        tap("Close")
        ui.waitForIdle()
        assertEquals(position, chat.fetchSemanticsNode().boundsInRoot)
        assertTrue(requests.all { it.startsWith("GET ") })
        chat.performClick()
        await("Prior question")
        ui.waitUntil(5000) { frames.isNotEmpty() }
        assertTrue(frames.single().contains("\"session_id\":\"thread\""))
        assertTrue("GET /api/conversations?limit=5&offset=0" in requests)
        assertEquals(1, requests.count { it == "POST /api/conversations/thread/resume" })
        icon("Back")
        await("Review run")
        ui.onNodeWithText("Evening plans").assertIsDisplayed()
        ui.onNodeWithText("Tools").performScrollTo()
        render("overview")
    }

    @Test
    @Config(qualifiers = "+night")
    fun darkNavigationAndHealth() = phone {
        await("Check services")
        render("dark")
        tab("Devices")
        await("Active · 2 of 4")
        render("devices")
        tab("Create")
        ui.onNodeWithText("Speech studio").assertIsDisplayed()
        render("create")
        tab("Chat")
        await("Conversations")
        tab("More")
        search("system")
        tap("System health")
        ui.onNodeWithText("lights").assertExists()
        ui.onNodeWithText("internal error", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Connected 1 · Unavailable 1").assertExists()
        render("system")
        tap("Tools")
        await("3 tools")
        icon("Back")
        ui.onNodeWithText("Tool servers").assertExists()
        icon("Back")
        ui.onNodeWithText("system").assert(hasSetTextAction())
        search("autonomy")
        tap("Routines")
        ui.onNodeWithText("mqtt").assertExists()
        ui.onNodeWithText("internal binding").assertDoesNotExist()
        render("routines")
        icon("Back")
        search("memory")
        tap("Memory")
        render("memory")
        ui.onNodeWithText("Sample suggestion").assertIsDisplayed()
        assertTrue(requests.none { it.contains("memory/stats") || it.contains("memory/runs") })
    }

    @Test
    @Config(qualifiers = "+night")
    fun dashboardShortcuts() = phone {
        await("2 active")
        await("2 servers")
        tap("2 active")
        await("Active · 2 of 4")
        icon("Back")
        icon("Find a destination")
        search("speech")
        ui.onNodeWithText("Speech studio").assertIsDisplayed()
        tab("Home")
        tap("New chat")
        await("What’s on your mind?")
        render("welcome")
        val prompt = "Help me plan my day"
        ui.onNodeWithText(prompt).assertHasClickAction().assertIsDisplayed().performClick()
        ui.onNode(hasSetTextAction()).assertTextContains(prompt)
        ui.onNodeWithText("What can I cook tonight?").assertDoesNotExist()
        ui.onNodeWithContentDescription("Send").assertIsEnabled()
        render("starter-draft")
        ui.onNode(hasSetTextAction()).performTextReplacement("My own draft")
        ui.onNodeWithText(prompt).assertDoesNotExist()
        ui.onNode(hasSetTextAction()).performTextClearance()
        ui.onNodeWithText(prompt).assertIsDisplayed()
        assertTrue(frames.none { "message" in it })
    }

    @Test fun dayWelcome() = phone {
        tap("New chat")
        await("What’s on your mind?")
        render("welcome-day")
        assertTrue(frames.none { "message" in it })
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.5f)
    fun narrowStudiosAndWelcome() = phone {
        icon("Create")
        await("Speech studio")
        render("create-narrow")
        ui.onNodeWithText("Ask about an image or clip").performScrollTo().assertIsDisplayed()
        render("create-scrolled")
        icon("Home")
        tap("New chat")
        await("What’s on your mind?")
        render("welcome-narrow")
        ui.onNodeWithText("Help me write a message").performScrollTo().assertIsDisplayed().performClick()
        ui.onNode(hasSetTextAction()).assertTextContains("Help me write a message")
        assertTrue(frames.none { "message" in it })
    }

    @Test fun directoryAndPins() = phone {
        tab("More")
        for (item in Destination.entries.filter { it != Destination.More }) {
            ui.onAllNodesWithText(app.getString(item.title)).assertCountEquals(
                if (item in listOf(Destination.Home, Destination.Chat, Destination.Devices, Destination.Create)) 2 else 1)
        }
        search("speech")
        icon("Pin Speech studio to Home")
        search("tools")
        icon("Pin Tools to Home")
        ui.waitUntil(5000) {
            ui.onAllNodesWithContentDescription("Unpin Tools from Home").fetchSemanticsNodes().isNotEmpty()
        }
        tab("Home")
        ui.onNodeWithContentDescription("Move Tools to the top").performScrollTo().assertIsDisplayed().performClick()
        ui.waitUntil(5000) {
            ui.onAllNodesWithContentDescription("Move Speech studio to the top").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(listOf("Tools", "Speech"), runBlocking { settings.homePinsFlow.first() })
        ui.onNodeWithContentDescription("Unpin Tools from Home").performScrollTo().performClick()
        ui.waitUntil(5000) {
            ui.onAllNodesWithContentDescription("Unpin Tools from Home").fetchSemanticsNodes().isEmpty()
        }
        assertEquals(listOf("Speech"), runBlocking { settings.homePinsFlow.first() })
        assertNull(shadowOf(app).nextStartedActivity?.data)
        render("pinned")
        ui.onNodeWithText("Speech studio").performScrollTo().performClick()
        await("Script")
        assertNull(shadowOf(app).nextStartedActivity)
        runBlocking {
            settings.update(server.url("/").toString(), "Renamed")
            assertEquals(listOf("Speech"), settings.homePinsFlow.first())
            settings.update(server.url("/other").toString(), "Renamed")
            assertTrue(settings.homePinsFlow.first().isEmpty())
        }
        await(app.getString(R.string.today_unavailable))
        ui.onNodeWithText("Review run").assertDoesNotExist()
        render("offline")
    }

    @Test fun toolsRetryAndSearch() {
        failed = setOf("tools")
        phone {
            tab("More")
            search("tools")
            tap("Tools")
            await("Couldn’t refresh Tools.")
            ui.onNodeWithText("No tools registered").assertDoesNotExist()
            failed = emptySet()
            noTools = true
            tap("Retry")
            await("No tools registered")
            noTools = false
            icon("Refresh")
            await("3 tools")
            ui.onNodeWithText("garden · 2 tools").assertExists()
            ui.onNodeWithText("media · 1 tool").assertExists()
            render("tools")
            search("daylight")
            ui.onNodeWithText("sunrise").assertExists()
            ui.onNodeWithText("weather").assertDoesNotExist()
            ui.onNodeWithText("garden · 1 tool").assertExists()
            assertEquals(1, requests.count { it == "GET /api/autonomy/items" })
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.3f)
    fun narrowAndOffline() {
        longName = true
        phone {
            await("Check services")
            render("narrow")
            ui.onNodeWithText("Suggested memories").performScrollTo().assertIsDisplayed()
            render("narrow-tiles")
            ui.onNodeWithText("Today").performScrollTo()
            tab("More")
            render("more")
            tab("Home")
            failed = setOf("*")
            icon("Refresh")
            await(app.getString(R.string.today_stale))
            render("stale")
            ui.onNodeWithText("Due by", substring = true).assertDoesNotExist()
            tab("Devices")
            await("Retry")
            ui.onNodeWithText("Devices · Last updated", substring = true).assertExists()
            failed = emptySet()
            tap("Retry")
            ui.waitUntil(5000) {
                ui.onAllNodesWithText("Retry").fetchSemanticsNodes().isEmpty()
            }
            ui.onNodeWithText("Active · 2 of 4").assertExists()
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun partialAndDynamic() {
        runBlocking { settings.setDynamicColor(true) }
        failed = setOf("ha/entities/summary", "autonomy/items")
        phone {
            ui.onNodeWithText("2 active").assertDoesNotExist()
            render("partial")
            tab("Devices")
            await("Couldn’t refresh Devices.")
            ui.onNodeWithText("active", substring = true).assertDoesNotExist()
            render("failed-devices")
            failed = emptySet()
            tap("Retry")
            await("Active · 2 of 4")
            tab("Home")
            tap("Retry")
            await("Bring in the herbs")
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun quietPersonalTabletAndQuickChat() {
        quiet = true
        phone {
            render("tablet")
            tap("New chat")
            await("Message…")
            ui.waitUntil(5000) { frames.isNotEmpty() }
            assertFalse(frames.single().contains("session_id"))
            assertTrue(requests.none { it.startsWith("POST") })
            search("Unsent")
            ui.onNodeWithText("Unsent").assert(hasSetTextAction())
        }
    }

    @Test fun voiceShortcutAsksOnceAndDenialLeavesTextAvailable() = phone {
        icon("Start voice chat")
        await("Message…")
        onActivity { activity ->
            val permission = shadowOf(activity).lastRequestedPermission
            assertTrue(android.Manifest.permission.RECORD_AUDIO in permission.requestedPermissions)
            activity.activityResultRegistry.dispatchResult(permission.requestCode,
                permission.requestedPermissions.associateWith { false })
        }
        await(app.getString(R.string.home_mic_denied))
        render("denied")
        search("Still editable")
        ui.onNodeWithText("Still editable").assert(hasSetTextAction())
        assertTrue(requests.none { it.startsWith("POST") })
    }

    @Test fun warmNotificationFromMoreUsesExactSessionOnce() {
        org.robolectric.Robolectric.buildActivity(MainActivity::class.java).use { controller ->
            controller.setup()
            await("Review run")
            tab("More")
            controller.newIntent(Intent(app, MainActivity::class.java)
                .putExtra(PushNotifier.EXTRA_SESSION_ID, "warm?link#id"))
            await("Prior question")
            controller.recreate()
            await("Prior question")
            icon("Back")
            await("Conversations")
            assertEquals(1, requests.count { it == "POST /api/conversations/warm%3Flink%23id/resume" })
        }
    }
}
