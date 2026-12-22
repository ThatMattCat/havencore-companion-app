package ai.havencore.companion

import ai.havencore.companion.push.PushNotifier
import ai.havencore.companion.ui.settings.SettingsViewModel
import ai.havencore.companion.ui.share.ShareActivity
import ai.havencore.companion.wakeword.MicrophoneForegroundService
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentLinkedQueue

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h840dp-xhdpi")
class CompanionNavigationTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val server = MockWebServer()
    private val paths = ConcurrentLinkedQueue<String>()
    @Volatile private var offline = false
    @Volatile private var watchChat = false
    @Volatile private var chatConnected = false
    @Volatile private var chatClosed = false

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath.orEmpty()
                paths.add(path)
                if (offline) return MockResponse().setResponseCode(503)
                if (watchChat && path == "/ws/chat") {
                    return MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                        override fun onMessage(webSocket: WebSocket, text: String) { chatConnected = true }
                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                            chatClosed = true
                            webSocket.close(code, reason)
                        }
                        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                            chatClosed = true // Cancellation can close the transport directly.
                        }
                    })
                }
                val body = when (path) {
                    "/api/autonomy/status" -> """{"running":true,"paused":false}"""
                    "/api/autonomy/items" -> """{"items":[{"id":"1","kind":"reminder","enabled":true,
                        "name":"Collect parcel","next_fire_at":"2026-12-21T10:30:00Z"}]}"""
                    "/api/autonomy/runs", "/api/autonomy/runs/awaiting" -> """{"runs":[]}"""
                    "/api/memory/l4/proposals" -> """{"proposals":[{"id":"4","text":"Sample fact"}]}"""
                    "/api/conversations" -> """{"conversations":[]}"""
                    "/api/conversations/thread/resume" -> """{"session_id":"thread","resumed":true,
                        "messages":[{"role":"user","content":"A previous question"}]}"""
                    "/api/vision/ask" -> """{"response":"Test description"}"""
                    else -> return MockResponse().setResponseCode(404)
                }
                return MockResponse().setBody(body)
            }
        }
        server.start()
        runBlocking {
            app.container.settings.update(server.url("/").toString(), "Test phone")
            app.container.settings.setDefaultAssistantPromptSeen(true)
            app.container.settings.setWallDisplayEnabled(false)
        }
    }

    @After
    fun tearDown() = server.shutdown()

    private fun awaitText(text: String) {
        ui.awaitContent(text)
    }

    @Test
    fun phoneOpensTodayAndDisplaysMemoryDetails() {
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitText("Collect parcel")
            ui.onNodeWithText("Suggested memories").performClick()
            awaitText("Sample fact")
            val root = ui.onNodeWithText("Sample fact").fetchSemanticsNode().root as androidx.compose.ui.platform.ViewRootForTest
            ui.runOnIdle { renderView("proposals", root.view) }
            ui.onNodeWithText("Close").performClick()
            awaitText("Collect parcel")
        }
    }

    @Test
    @Config(qualifiers = "+night")
    fun historyReturnsToTodayInDarkMode() {
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitText("Collect parcel")
            ui.onNodeWithText("History").performClick()
            awaitText("Conversations")
            ui.onNodeWithContentDescription("Back to Today").performClick()
            awaitText("Today")
        }
    }


    @Test
    @Config(qualifiers = "+night")
    fun darkPairing() = cancelPhonePairing()

    @Test
    fun cancelPhonePairing() {
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitText("Collect parcel")
            ui.onNodeWithContentDescription("Settings").performClick()
            awaitText("Pair this phone")
            ui.onNodeWithText("Pair this phone").performScrollTo()
            ui.onNodeWithText("Pair this phone").performClick()
            awaitText("One-time invitation")
            ui.onNodeWithText("HTTPS server").performTextReplacement("http://home.example")
            ui.onNodeWithText("One-time invitation").performTextReplacement("sample")
            ui.onNodeWithText("Pair").assertIsNotEnabled()
            ui.onNodeWithText("HTTPS server").performTextReplacement("https://home.example")
            ui.onNodeWithText("Pair").assertIsEnabled()
            ui.onNodeWithText("Cancel").performScrollTo()
            ui.onNodeWithText("Cancel").performClick()
            ui.waitForIdle()
            ui.onNodeWithText("One-time invitation").assertDoesNotExist()
            assertTrue(paths.none { it.contains("pairing") })
        }
    }

    @Test
    fun wallDisplaySkipsPersonalDataRequests() {
        runBlocking { app.container.settings.setWallDisplayEnabled(true) }
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitText("Conversations")
            ui.waitUntil(10_000) { paths.contains("/api/conversations") }
            ui.onNodeWithText("Today").assertDoesNotExist()
            ui.onNodeWithContentDescription("Settings").performClick()
            awaitText("Appearance")
            ui.onNodeWithText("Phone pairing").assertDoesNotExist()
            assertTrue(paths.none { it.contains("pairing") })
            assertTrue(paths.all { it == "/api/conversations" })
        }
    }

    @Test
    fun leavingWallSettingsDuringSaveStillStopsTheListener() {
        val container = app.container
        runBlocking { container.settings.setWallDisplayEnabled(true) }
        val vm = SettingsViewModel(container.settings, container.api, container.pushManager, app)
        ui.runOnIdle {
            vm.setWallDisplayEnabled(false)
            // Switching roles clears the outgoing navigation stack during the DataStore edit.
            vm.viewModelScope.cancel()
        }
        ui.waitUntil(5_000) {
            shadowOf(app.mainLooper).idle()
            shadowOf(app).peekNextStartedService() != null
        }
        val stop = shadowOf(app).nextStartedService
        assertEquals(MicrophoneForegroundService::class.java.name, stop.component?.className)
        assertEquals(MicrophoneForegroundService.ACTION_STOP, stop.action)
        runBlocking { assertTrue(!container.settings.wallDisplayEnabled()) }
    }

    @Test
    fun existingWallSwitchKeepsWakePreferencesAndStartsAndStopsTheListener() {
        val settings = app.container.settings
        runBlocking {
            settings.setWakeWordThreshold(0.35f)
            settings.setAvatarOverlayEnabled(true)
        }
        fun toggle(on: Boolean) {
            ui.onNodeWithContentDescription("Settings").performClick()
            awaitText("Wall-display mode")
            ui.onNodeWithText("Wall-display mode").performScrollTo().performClick()
            val switch = ui.onNodeWithText("Enable wall-display mode").performScrollTo()
            if (!on) switch.assertIsOn()
            switch.performClick()
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitText("Collect parcel")
            toggle(true)
            awaitText("Conversations")
            assertEquals(MicrophoneForegroundService::class.java.name,
                shadowOf(app).nextStartedService?.component?.className)
            toggle(false)
            awaitText("Collect parcel")
            assertEquals(MicrophoneForegroundService.ACTION_STOP, shadowOf(app).nextStartedService?.action)
            runBlocking {
                assertEquals(0.35f, settings.wakeWordThresholdFlow.first())
                assertTrue(settings.avatarOverlayEnabled())
                assertTrue(!settings.wallDisplayEnabled())
            }
        }
    }

    @Test
    fun wallDropsColdAndWarmPrivateLinksEvenAfterReturningToPhone() {
        runBlocking { app.container.settings.setWallDisplayEnabled(true) }
        fun link() = Intent(app, MainActivity::class.java).putExtra(PushNotifier.EXTRA_SESSION_ID, "thread")
        Robolectric.buildActivity(MainActivity::class.java, link()).use { controller ->
            controller.setup()
            awaitText("Conversations")
            val draft = app.container.reviewedDrafts.prepare("Private draft")
            controller.newIntent(link().putExtra(MainActivity.EXTRA_DRAFT_ID, draft))
            ui.waitForIdle()
            controller.recreate()
            awaitText("Conversations")
            ui.onNodeWithText("Private draft").assertDoesNotExist()
            assertTrue(paths.all { it == "/api/conversations" })
            runBlocking { app.container.settings.setWallDisplayEnabled(false) }
            awaitText("Collect parcel")
            assertTrue(paths.none { it.endsWith("/resume") || it == "/ws/chat" })
        }
    }

    @Test
    fun wakeWindowDropsAnOpenPhoneChatAndStaysSharedAcrossNewIntents() {
        watchChat = true
        val link = Intent(app, MainActivity::class.java).putExtra(PushNotifier.EXTRA_SESSION_ID, "thread")
        Robolectric.buildActivity(MainActivity::class.java, link).use { controller ->
            controller.setup()
            awaitText("A previous question")
            ui.waitUntil(5000) { chatConnected }
            assertTrue(!chatClosed)
            controller.newIntent(Intent(app, MainActivity::class.java)
                .putExtra(MicrophoneForegroundService.EXTRA_KIOSK, true))
            awaitText("Conversations")
            ui.onNodeWithText("A previous question").assertDoesNotExist()
            ui.waitUntil(5000) { chatClosed }
            controller.newIntent(Intent(app, MainActivity::class.java)
                .putExtra(PushNotifier.EXTRA_SESSION_ID, "thread"))
            ui.waitForIdle()
            controller.recreate()
            awaitText("Conversations")
            ui.onNodeWithText("Today").assertDoesNotExist()
            assertEquals(1, paths.count { it.endsWith("/resume") })
        }
    }

    @Test
    fun notificationOpensThreadWithHistoryBelowIt() {
        val intent = Intent(app, MainActivity::class.java)
            .putExtra(PushNotifier.EXTRA_SESSION_ID, "thread")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<MainActivity>(intent).use {
            awaitText("A previous question")
            ui.onNodeWithContentDescription("Back").performClick()
            awaitText("Conversations")
        }
    }

    @Test
    fun retryLoadsAgendaAndSubsequentOutageMarksItStale() {
        offline = true
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitText(app.getString(R.string.today_unavailable))
            offline = false
            ui.onNodeWithContentDescription("Refresh").performClick()
            awaitText("Collect parcel")
            offline = true
            ui.onNodeWithContentDescription("Refresh").performClick()
            awaitText(app.getString(R.string.today_stale))
            ui.onNodeWithText("Collect parcel").assertExists()
            ui.onNodeWithText("Automations active").assertDoesNotExist()
        }
    }

    private fun share(type: String) = Intent(app, ShareActivity::class.java)
        .setAction(Intent.ACTION_SEND).setType(type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    @Test
    fun sharedTextStaysLocalWhileEditing() {
        val intent = share("text/plain").putExtra(Intent.EXTRA_TEXT, "Only text I shared")
        ActivityScenario.launch<ShareActivity>(intent).use {
            awaitText("Only text I shared")
            ui.onNodeWithText("Only text I shared").performTextReplacement("Edited draft")
            awaitText("Edited draft")
            it.onActivity { activity -> renderScreen("share-text", activity) }
            assertEquals(0, server.requestCount)
        }
    }

    private fun sharePhoto(): Intent {
        val uri = Uri.parse("content://photos.invalid/photo")
        val buffer = ByteArrayOutputStream()
        val bitmap = Bitmap.createBitmap(1900, 1200, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        canvas.drawColor(android.graphics.Color.rgb(31, 64, 93))
        paint.color = android.graphics.Color.rgb(249, 179, 101)
        canvas.drawCircle(1480f, 535f, 300f, paint)
        paint.color = android.graphics.Color.rgb(114, 178, 172)
        canvas.drawCircle(1100f, 1840f, 1120f, paint)
        paint.color = android.graphics.Color.WHITE
        paint.textSize = 125f
        canvas.drawText("Garden fair", 140f, 380f, paint)
        paint.textSize = 82f
        canvas.drawText("May 10  /  9 AM", 140f, 550f, paint)
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, buffer)
        shadowOf(app.contentResolver).registerInputStream(uri, ByteArrayInputStream(buffer.toByteArray()))
        return share("image/png").putExtra(Intent.EXTRA_STREAM, uri)
    }

    @Test @Config(qualifiers = "en-rUS-w390dp-h840dp-night-mdpi")
    fun previewAndCancelPhoto() {
        ActivityScenario.launch<ShareActivity>(sharePhoto()).use {
            awaitText("Analyze photo")
            it.onActivity { activity -> renderScreen("share-preview", activity) }
            ui.onNodeWithContentDescription("Cancel").performClick()
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun sharedPhotoRequiresATapBeforeUploadingAsJpeg() {
        ActivityScenario.launch<ShareActivity>(sharePhoto()).use {
            awaitText("Analyze photo")
            assertEquals(0, server.requestCount)
            ui.onNodeWithText("Analyze photo").performClick()
            awaitText("Test description")
            it.onActivity { activity -> renderScreen("share-draft", activity) }
            assertEquals(1, server.requestCount)
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/api/vision/ask", request.path)
            assertTrue(request.body.readUtf8().contains("Content-Type: image/jpeg"))
        }
    }

    @Test
    fun reviewedTextOpensAsAnEditableUnsentDraft() {
        val id = app.container.reviewedDrafts.prepare("An unsent draft")
        val intent = Intent(app, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_DRAFT_ID, id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<MainActivity>(intent).use {
            awaitText("An unsent draft")
            ui.onNodeWithText("An unsent draft").assert(hasSetTextAction())
        }
    }
}
