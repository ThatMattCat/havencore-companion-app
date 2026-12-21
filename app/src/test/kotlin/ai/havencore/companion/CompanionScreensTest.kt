package ai.havencore.companion

import ai.havencore.companion.audio.TtsPlayer
import ai.havencore.companion.data.DeviceAction
import ai.havencore.companion.data.DeviceActionResult
import ai.havencore.companion.device.CaptureActivity
import ai.havencore.companion.ui.theme.HavenCoreTheme
import ai.havencore.companion.voice.AssistOverlay
import ai.havencore.companion.voice.AssistUiState
import ai.havencore.companion.voice.Phase
import ai.havencore.companion.wakeword.MicrophoneForegroundService
import ai.havencore.companion.wakeword.PcmWavWriter
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.util.Base64
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h840dp-mdpi")
class CompanionScreensTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val settings get() = app.container.settings
    private val server = MockWebServer()
    private val frames = ConcurrentLinkedQueue<String>()
    private val requests = ConcurrentLinkedQueue<String>()

    @Volatile private var failHistory = false
    @Volatile private var singleChunk = false
    @Volatile private var delayHistory = false
    private val allowHistory = CountDownLatch(1)
    private val captured = ConcurrentLinkedQueue<String>()
    private val spoken = ConcurrentLinkedQueue<String>()
    private val wav by lazy {
        File(app.cacheDir, "wake-fixture.wav").apply {
            PcmWavWriter(this).use { it.writeFrame(ShortArray(1600)) }
        }
    }

    @Before fun setup() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl!!.encodedPath
                requests.add(path)
                if (path == "/ws/chat") return MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        frames.add(text)
                        if ("message" in text) {
                            webSocket.send("""{"type":"tool_call","id":"a","tool":"list_routines"}""")
                            webSocket.send("""{"type":"tool_result","id":"a","tool":"list_routines","result":"Porch lights","ms":24}""")
                            webSocket.send("""{"type":"metric","llm_ms":213,"tool_ms_total":24,"total_ms":237}""")
                            webSocket.send("""{"type":"done","content":"The porch lights come on at 7:30."}""")
                        }
                    }
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(1000, null)
                    }
                })
                if (path.endsWith("/resume") && failHistory) return MockResponse().setResponseCode(503)
                if (path.endsWith("/resume") && delayHistory) allowHistory.await(10, TimeUnit.SECONDS)
                val body = when (path) {
                    "/api/companion/upload" -> """{"ok":true,"image_url":"/sample.jpg"}"""
                    "/api/stt/transcribe" -> {
                        captured.add(request.body.readUtf8())
                        """{"text":"When do the lights turn on?"}"""
                    }
                    "/api/tts/speak/stream" -> {
                        spoken.add(request.body.readUtf8())
                        val data = Base64.encodeToString(wav.readBytes(), Base64.NO_WRAP)
                        val count = if (singleChunk) 1 else 2
                        buildString {
                            appendLine("""{"type":"start","stream_id":"evening"}""")
                            repeat(count) { seq ->
                                appendLine("""{"type":"audio","seq":$seq,"offset_ms":${seq * 100},"duration_ms":100,"data":"$data"}""")
                            }
                            appendLine("""{"type":"done","total_ms":${count * 100},"sentences":$count}""")
                        }
                    }
                    "/api/conversations" -> """{"conversations":[
                        {"id":1,"session_id":"evening","message_count":6,"agent_name":"Selene",
                        "created_at":"2026-12-18T17:00:00Z","metadata":{"rolling_summary":"Evening plans","device_name":"Phone"}},
                        {"id":2,"session_id":"other","message_count":4,"agent_name":"Selene",
                        "created_at":"2026-12-18T08:00:00Z","metadata":{"rolling_summary":"Watering the herb garden"}},
                        {"id":3,"session_id":"last","message_count":2,"agent_name":"Selene",
                        "created_at":"2026-12-17T18:10:00Z","metadata":{"device_name":"Kitchen"}}]}"""
                    "/api/conversations/evening/resume" -> """{"session_id":"evening","resumed":true,
                        "messages":[{"role":"user","content":"What’s coming up tonight?"},
                        {"role":"assistant","content":"Bring in the herbs at 6:15. There’s rain in the forecast."}]}"""
                    "/api/autonomy/status" -> """{"running":true,"paused":false}"""
                    "/api/autonomy/runs", "/api/autonomy/runs/awaiting" -> """{"runs":[]}"""
                    "/api/autonomy/items" -> """{"items":[]}"""
                    "/api/memory/l4/proposals" -> """{"proposals":[]}"""
                    else -> return MockResponse().setResponseCode(404)
                }
                return MockResponse().setBody(body)
            }
        }
        server.start()
        runBlocking {
            settings.update(server.url("/").toString(), "Test phone")
            settings.setDefaultAssistantPromptSeen(true)
            settings.setWallDisplayEnabled(false)
            settings.setAutoSpeak(false)
            settings.setCompanionCameraTakePhotoEnabled(true)
            settings.setDynamicColor(false)
            settings.setLastSessionId(null)
        }
    }

    @After fun close() {
        allowHistory.countDown()
        server.shutdown()
    }

    private fun tap(label: String) = ui.onNodeWithText(label).performClick()
    private fun icon(label: String) = ui.onNodeWithContentDescription(label).performClick()
    private fun screen(name: String, activity: ComponentActivity) {
        ui.waitForIdle()
        ui.runOnIdle { renderScreen(name, activity) }
    }

    @Test fun day() = conversation("day")

    @Test @Config(qualifiers = "+night")
    fun night() = conversation("night")

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.3f)
    fun narrow() = conversation("narrow")

    private fun conversation(theme: String) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ui.awaitContent("History")
            tap("History")
            ui.awaitContent("Evening plans")
            scenario.onActivity { renderScreen("$theme-history", it) }
            tap("Evening plans")
            ui.awaitContent("What’s coming up tonight?")
            ui.waitUntil(5000) { frames.isNotEmpty() }
            ui.onNode(hasSetTextAction()).performTextReplacement("And the lights?")
            icon("Send")
            ui.awaitContent("The porch lights come on at 7:30.")
            ui.onNode(hasSetTextAction()).performTextReplacement("Write a short announcement")
            ui.awaitContent("Write a short announcement")
            scenario.onActivity { renderScreen("$theme-chat", it) }
            ui.onNodeWithText("Result from list_routines").assertDoesNotExist()
            tap("1 tool · 237 ms")
            tap("Result from list_routines")
            ui.onNodeWithText("Porch lights").performScrollTo().assertIsDisplayed()
            tap("1 tool · 237 ms")
            icon("Settings")
            ui.awaitContent("Pair this phone")
            scenario.onActivity { renderScreen("$theme-settings", it) }
            ui.onNodeWithText("Pair this phone").performScrollTo().performClick()
            ui.awaitContent("One-time invitation")
            ui.onNodeWithText("HTTPS server").performTextReplacement("https://home.example")
            ui.onNodeWithText("Cancel").performScrollTo()
            scenario.onActivity { renderScreen("$theme-pair", it) }
            tap("Cancel")
            icon("Back")
            ui.awaitContent("Write a short announcement")
            assertEquals(1, frames.count { "message" in it })
            assertTrue(requests.none { it.contains("tts") || it.contains("pairing") })
        }
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-night-mdpi")
    fun wall() {
        runBlocking { settings.setWallDisplayEnabled(true) }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ui.awaitContent("Evening plans")
            scenario.onActivity { renderScreen("wall", it) }
            assertTrue(requests.all { it == "/api/conversations" })
        }
    }

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun firstLaunch() {
        runBlocking {
            settings.update("", "Phone")
            settings.setDynamicColor(true)
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ui.awaitContent("Connect to HavenCore")
            ui.onNodeWithText("Save").assertIsNotEnabled()
            scenario.onActivity { renderScreen("setup", it) }
            ui.onNodeWithText("Server URL").performTextReplacement(server.url("/").toString())
            ui.onNodeWithText("Test connection").assertIsNotEnabled()
            tap("Save")
            ui.awaitContent("Open HavenCore")
            tap("Test connection")
            ui.awaitContent("Connected to HavenCore")
            ui.onNodeWithText("Appearance").performScrollTo().performClick()
            ui.onNodeWithText("Match my wallpaper").performScrollTo().assertIsOn()
            scenario.onActivity { renderScreen("appearance", it) }
            ui.onNodeWithText("Open HavenCore").performScrollTo().performClick()
            ui.awaitContent("History")
        }
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-night-mdpi")
    fun wakeOnceWithLateHistoryAndFastSpeech() {
        delayHistory = true
        runBlocking {
            settings.setLastSessionId("evening")
            settings.setDefaultAssistantPromptSeen(false)
        }
        val intent = Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(MicrophoneForegroundService.EXTRA_KIOSK, true)
            .putExtra(MicrophoneForegroundService.EXTRA_CAPTURE_PATH, wav.path)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            ui.awaitContent("The porch lights come on at 7:30.")
            allowHistory.countDown()
            ui.awaitContent("What’s coming up tonight?")
            ui.onNodeWithText("When do the lights turn on?").assertIsDisplayed()
            ui.onNodeWithText("Set up").assertDoesNotExist()
            val chunks = listOf("0000", "0001").map { File(app.cacheDir, "voice/tts-evening-$it.wav") }
            ui.waitUntil(5000) {
                shadowOf(Looper.getMainLooper()).idle()
                chunks.all { it.length() == wav.length() }
            }
            chunks.forEach { assertArrayEquals(wav.readBytes(), it.readBytes()) }
            scenario.onActivity { renderScreen("wake", it) }
            scenario.recreate()
            ui.awaitContent("The porch lights come on at 7:30.")
            icon("Back")
            ui.awaitContent("Conversations")
            ui.onNodeWithText("Today").assertDoesNotExist()
            assertTrue(captured.single().contains("Content-Type: audio/wav"))
            assertTrue(spoken.single().contains("The porch lights come on at 7:30."))
            assertEquals(1, frames.count { "message" in it })
            assertEquals(1, requests.count { it == "/ws/chat" })
            assertTrue(requests.none { it.contains("autonomy") || it.contains("pairing") })
        }
    }

    @Test fun retryHistoryAndReadTypedReply() {
        failHistory = true
        singleChunk = true
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ui.awaitContent("History")
            tap("History")
            ui.awaitContent("Evening plans")
            tap("Evening plans")
            ui.awaitContent("Couldn’t load earlier messages.")
            ui.onNode(hasSetTextAction()).performTextReplacement("And the lights?")
            ui.awaitContent("And the lights?")
            scenario.onActivity { renderScreen("resume-failed", it) }
            failHistory = false
            tap("Retry")
            ui.awaitContent("What’s coming up tonight?")
            ui.onNodeWithText("And the lights?").assert(hasSetTextAction())
            icon("Read typed replies aloud")
            ui.onNodeWithContentDescription("Read typed replies aloud").assertIsOn()
            icon("Send")
            ui.awaitContent("The porch lights come on at 7:30.")
            val chunk = File(app.cacheDir, "voice/tts-evening-0000.wav")
            ui.waitUntil(5000) {
                shadowOf(Looper.getMainLooper()).idle()
                spoken.size == 1 && chunk.length() == wav.length()
            }
            assertArrayEquals(wav.readBytes(), chunk.readBytes())
            assertEquals(1, requests.count { it == "/ws/chat" })
            assertEquals(2, requests.count { it.endsWith("/resume") })
        }
    }

    @Test fun captureCancelAndPlaybackStopPreserveDraft() {
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ui.awaitContent("History")
            tap("History")
            ui.awaitContent("Conversations")
            ui.onNodeWithText("New chat").performClick()
            ui.awaitContent("Message…")
            ui.waitUntil(5000) { frames.isNotEmpty() }
            ui.onNode(hasSetTextAction()).performTextReplacement("Keep this draft")
            ui.awaitContent("Keep this draft")
            scenario.onActivity { renderScreen("unsent", it) }
            icon("Start voice input")
            ui.awaitContent("Listening")
            scenario.onActivity { renderScreen("recording", it) }
            icon("Cancel recording")
            ui.awaitContent("Keep this draft")
            icon("Start voice input")
            ui.awaitContent("Listening")
            icon("Stop recording and send")
            ui.awaitContent("No speech detected")
            runBlocking { app.container.ttsPlayer.startStream("pending") }
            ui.awaitContent("Preparing audio")
            icon("Stop playback")
            ui.awaitContent("Keep this draft")
            assertEquals(TtsPlayer.State.Idle, app.container.ttsPlayer.state.value)
            assertTrue(captured.isEmpty())
            assertTrue(frames.none { "message" in it })
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.3f)
    fun cameraSettingsAndCaptureResults() {
        attachTestFileProvider(app)
        shadowOf(app).grantPermissions(android.Manifest.permission.CAMERA)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ui.awaitContent("History")
            icon("Settings")
            ui.awaitContent("Camera tools")
            ui.onNodeWithText("Camera tools").performScrollTo().performClick()
            ui.onNodeWithText("Recognize enrolled people").performScrollTo()
            scenario.onActivity { renderScreen("camera-tools", it) }
            tap("Allow photo requests")
            ui.waitUntil(5000) {
                ui.onAllNodes(hasText("Read text") and isNotEnabled()).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(DeviceActionResult.Disabled, runBlocking {
                app.container.deviceActionDispatcher.dispatch(DeviceAction.TakePhoto("off", null))
            })
            tap("Allow photo requests")
            ui.waitUntil(5000) {
                ui.onAllNodes(hasText("Read text") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
            }
            ui.onNodeWithText("Wall-display mode").performScrollTo().performClick()
            ui.onNodeWithText("Avatar overlay mode").performScrollTo()
            scenario.onActivity { renderScreen("wall-controls", it) }
            ui.onNodeWithText("Enable wall-display mode").assertIsOff()
            ui.onNodeWithText("Notifications").performScrollTo().performClick()
            ui.onNodeWithText("Setup help").performScrollTo().performClick()
            ui.onNodeWithText(app.getString(R.string.push_setup_help_step_5)).assertExists()
            scenario.onActivity { renderScreen("alerts", it) }
        }
        val actions = listOf(DeviceAction.TakePhoto("photo", null), DeviceAction.IdentifyObjectInPhoto("object", null),
            DeviceAction.ReadTextFromImage("read"), DeviceAction.WhoIsInView("who"), DeviceAction.TakePhoto("cancel", null))
        for (action in actions) runBlocking {
            val result = async(Dispatchers.IO) { app.container.deviceActionDispatcher.dispatch(action) }
            ui.waitUntil(5000) { shadowOf(app).peekNextStartedActivity() != null }
            val launch = shadowOf(app).nextStartedActivity
            assertEquals(CaptureActivity::class.java.name, launch.component?.className)
            val accept = action.toolCallId != "cancel"
            Robolectric.buildActivity(CaptureActivity::class.java, launch).use { controller ->
                val activity = controller.setup().get()
                val request = shadowOf(activity).nextStartedActivityForResult
                assertEquals(MediaStore.ACTION_IMAGE_CAPTURE, request.intent.action)
                // Robolectric records the camera intent in both its activity and result queues.
                assertEquals(MediaStore.ACTION_IMAGE_CAPTURE, shadowOf(app).nextStartedActivity.action)
                if (accept) {
                    File(app.cacheDir, "photos/${action.toolCallId}.jpg").outputStream().use {
                        Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it)
                    }
                }
                activity.activityResultRegistry.dispatchResult(request.requestCode,
                    if (accept) Activity.RESULT_OK else Activity.RESULT_CANCELED, null)
            }
            assertEquals(if (accept) DeviceActionResult.Uploaded else DeviceActionResult.Cancelled,
                withTimeout(5000) { result.await() })
        }
        assertEquals(4, requests.count { it == "/api/companion/upload" })
    }

    @Test fun assist() = overlay("day")

    @Test fun assistWithAnimationDisabled() {
        val key = Settings.Global.ANIMATOR_DURATION_SCALE
        val previous = Settings.Global.getFloat(app.contentResolver, key, 1f)
        try {
            Settings.Global.putFloat(app.contentResolver, key, 0f)
            assertFalse(ValueAnimator.areAnimatorsEnabled())
            overlay("static")
        } finally {
            Settings.Global.putFloat(app.contentResolver, key, previous)
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.3f)
    fun narrowAssist() = overlay("narrow")

    private fun overlay(theme: String) {
        val state = MutableStateFlow(AssistUiState(Phase.Listening))
        val amplitude = MutableStateFlow(3500)
        val player = MutableStateFlow<TtsPlayer.State>(TtsPlayer.State.Idle)
        var stopped = false
        var dismissed = false
        Robolectric.buildActivity(ComponentActivity::class.java).use { controller ->
            val activity = controller.setup().get()
            activity.setContent {
                HavenCoreTheme(dynamicColor = false) {
                    AssistOverlay(state, amplitude, player, onDismiss = { dismissed = true },
                        onStopMic = { stopped = true })
                }
            }
            screen("$theme-listen", activity)
            tap("Stop listening")
            assertTrue(stopped)
            state.value = AssistUiState(Phase.Thinking, "And the lights?", toolCount = 2, actionCount = 1)
            ui.awaitContent("2 tools · 1 action")
            screen("$theme-thinking", activity)
            player.value = TtsPlayer.State.Playing
            state.value = AssistUiState(Phase.Replying, "And the lights?", "The porch lights come on at 7:30.")
            ui.awaitContent("The porch lights come on at 7:30.")
            screen("$theme-reply", activity)
            val longReply = "The lights follow the evening routine. ".repeat(18)
            state.value = AssistUiState(Phase.Replying, reply = longReply)
            ui.awaitContent(longReply)
            ui.onNodeWithText(longReply).performScrollTo()
            ui.onNodeWithContentDescription("Close").assertIsDisplayed()
            state.value = AssistUiState(Phase.PermissionMissing)
            ui.awaitContent("Open HavenCore")
            ui.onNodeWithText("Open HavenCore").performScrollTo().assertIsDisplayed()
            screen("$theme-permission", activity)
            state.value = AssistUiState(Phase.NoSpeech)
            ui.awaitContent("Dismiss")
            tap("Dismiss")
            assertTrue(dismissed)
        }
    }
}

internal fun renderScreen(name: String, activity: ComponentActivity, folder: String = "hc09") {
    renderView(name, activity.findViewById(android.R.id.content), folder)
}

internal fun renderView(name: String, view: View, report: String = "hc09") {
    val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    view.draw(Canvas(image))
    val folder = File("build/reports/$report").apply { mkdirs() }
    File(folder, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    image.recycle()
}

// Android attaches this provider at process start. Robolectric gives each test
// a different cache directory while AndroidX caches paths by authority.
internal fun attachTestFileProvider(app: HavenCoreApp) {
    val info = app.packageManager.resolveContentProvider("${app.packageName}.fileprovider", 0)
    FileProvider().attachInfo(app, requireNotNull(info))
}
