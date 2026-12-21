package ai.havencore.companion

import ai.havencore.companion.audio.SpeechWave
import ai.havencore.companion.net.*
import ai.havencore.companion.ui.studio.*
import ai.havencore.companion.wakeword.PcmWavWriter
import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.media.MediaRecorder
import android.net.Uri
import android.os.Looper
import android.util.Base64
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.sin
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.mockwebserver.*
import okhttp3.mockwebserver.Dispatcher
import okio.Buffer
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowMediaRecorder

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h840dp-mdpi")
class StudioTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val server = MockWebServer()
    private val url get() = server.url("/").toString().trimEnd('/')
    private val posts = ConcurrentLinkedQueue<String>()
    private val frames = ConcurrentLinkedQueue<String>()
    private val wait = CountDownLatch(1)
    @Volatile private var delay = false
    @Volatile private var fail = false
    @Volatile private var fallback = false
    @Volatile private var chatter = false
    @Volatile private var sttDown = false
    @Volatile private var chunks = 2
    private lateinit var sample: ByteArray

    @Before fun setup() {
        val file = File(app.cacheDir, "test.wav")
        PcmWavWriter(file).use { writer ->
            writer.writeFrame(ShortArray(64000) {
                (sin(it * .18) * 12000 * (sin(it * .002) + 1) * sin(it * .00015)).toInt().toShort()
            })
        }
        sample = file.readBytes()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "POST") {
                    posts.add(request.body.readUtf8())
                    if (delay) wait.await(10, TimeUnit.SECONDS)
                    if (fail) return MockResponse().setResponseCode(500)
                }
                return when (request.path) {
                    "/api/stt/health", "/api/tts/health" -> if (sttDown && request.path!!.contains("stt"))
                        MockResponse().setResponseCode(502) else MockResponse().setBody("""{"status":"healthy"}""")
                    "/api/tts/voices" -> MockResponse().setBody("""{"default":"Heart","fallback":$fallback,
                        "formats":["wav","flac","opus","mp3"],"capabilities":{"provider":"${if (chatter) "Chatterbox" else "Kokoro"}",
                        "preview_formats":["wav","flac","opus"],"speed":${!chatter},"streaming":$chatter},
                        "voices":[{"id":"Heart","kind":"bundled","label":"Heart (English)"},
                        {"id":"Sky","kind":"user","label":"Sky (English)"},{"id":"nova","label":"nova (alias)"}]}""")
                    "/api/stt/transcribe" -> MockResponse().setBody("""{"text":"The porch lights are on."}""")
                    "/api/tts/speak" -> MockResponse().setHeader("Content-Type", "audio/wav; rate=16000")
                        .setBody(Buffer().write(sample))
                    "/api/tts/speak/stream" -> MockResponse().setBody(buildString {
                        appendLine("""{"type":"start"}""")
                        val data = Base64.encodeToString(sample, Base64.NO_WRAP)
                        repeat(chunks) { index ->
                            appendLine("""{"type":"audio","seq":$index,"offset_ms":0,"duration_ms":4000,"data":"$data"}""")
                        }
                        appendLine("""{"type":"done","sentences":2}""")
                    })
                    "/ws/chat" -> MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                        override fun onMessage(webSocket: WebSocket, text: String) { frames.add(text) }
                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                            webSocket.close(1000, null)
                        }
                    })
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        runBlocking {
            app.container.settings.update(url, "Phone")
            app.container.settings.setDefaultAssistantPromptSeen(true)
            app.container.settings.setWallDisplayEnabled(false)
            app.container.settings.setDynamicColor(false)
        }
    }

    @After fun close() {
        wait.countDown()
        server.shutdown()
    }

    private fun tap(name: String) = ui.onNodeWithText(name).performClick()
    private fun edit(text: String) = ui.onNode(hasSetTextAction()).performTextReplacement(text)
    private fun await(name: String) = ui.awaitContent(name)
    private fun back() = ui.onNodeWithContentDescription("Back").performClick()
    private fun ActivityScenario<MainActivity>.render(name: String) {
        ui.waitForIdle()
        onActivity { renderScreen("studio-$name", it, "hc10") }
        Snapshot.sendApplyNotifications()
    }
    private fun create(block: ActivityScenario<MainActivity>.() -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Create")
            tap("Create")
            await("Speech studio")
            it.block()
        }
    }

    @Test fun bufferedVoiceWaveformAndExport() = create {
        await("Kokoro · Ready")
        render("create")
        tap("Speech studio")
        await("Kokoro · Ready")
        await("Speed")
        ui.onNodeWithText("Stream on this phone").assertDoesNotExist()
        edit("The porch lights are on. Come outside for a little fresh air.")
        tap("Heart")
        await("Sky (English)")
        tap("Sky (English)")
        tap("WAV")
        tap("FLAC")
        tap("1.00×")
        tap("1.25×")
        tap("Generate speech")
        await("Save")
        await("0:04")
        ui.onNodeWithContentDescription("Preview position").performSemanticsAction(SemanticsActions.SetProgress) {
            it(.5f)
        }
        await("0:02")
        render("preview")
        val sent = posts.single()
        listOf("\"voice\":\"Sky\"", "\"force_voice\":true", "\"speed\":1.25", "\"format\":\"flac\"")
            .forEach { assertTrue(sent.contains(it)) }
        tap("Save")
        onActivity {
            val save = shadowOf(it).nextStartedActivityForResult
            // Robolectric records the launch in both activity queues.
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, shadowOf(app).nextStartedActivity.action)
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, save.intent.action)
            assertEquals("audio/wav", save.intent.type)
            assertEquals("HavenCore.wav", save.intent.getStringExtra(Intent.EXTRA_TITLE))
            it.activityResultRegistry.dispatchResult(save.requestCode, Activity.RESULT_CANCELED, null)
        }
        ui.onNodeWithText("Audio saved").assertDoesNotExist()
        val out = ByteArrayOutputStream()
        tap("Save")
        onActivity {
            val target = Uri.parse("content://test/output")
            shadowOf(app.contentResolver).registerOutputStream(target, out)
            val save = shadowOf(it).nextStartedActivityForResult
            // Robolectric records the launch in both activity queues.
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, shadowOf(app).nextStartedActivity.action)
            it.activityResultRegistry.dispatchResult(save.requestCode, Activity.RESULT_OK, Intent().setData(target))
        }
        await("Audio saved")
        assertArrayEquals(sample, out.toByteArray())
        attachTestFileProvider(app)
        tap("Share")
        val chooser = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val intent = requireNotNull(chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
        assertEquals("audio/wav", intent.type)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, intent.flags)
        val uri = intent.clipData!!.getItemAt(0).uri
        assertEquals("content", uri.scheme)
        assertTrue(uri.path!!.startsWith("/speech/"))
        edit("A different script")
        ui.onNodeWithText("Save").assertDoesNotExist()
        assertEquals(1, posts.size)
    }

    @Test @Config(qualifiers = "+night")
    fun importConsentRetryAndHandoff() = create {
        tap("Transcribe audio")
        await("Start recording")
        await("Ready")
        render("mic")
        tap("Audio file")
        tap("Choose audio file")
        onActivity {
            val picker = shadowOf(it).nextStartedActivityForResult
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.intent.action)
            it.activityResultRegistry.dispatchResult(picker.requestCode, Activity.RESULT_CANCELED, null)
        }
        tap("Choose audio file")
        onActivity {
            val picker = shadowOf(it).nextStartedActivityForResult
            Robolectric.setupContentProvider(Clips::class.java, "clips")
            val uri = Uri.parse("content://clips/original.wav")
            shadowOf(app.contentResolver).registerInputStream(uri, sample.inputStream())
            it.activityResultRegistry.dispatchResult(picker.requestCode, Activity.RESULT_OK, Intent().setData(uri))
        }
        await("Language code")
        await("0:04")
        edit("fr")
        assertTrue(posts.isEmpty())
        fail = true
        tap("Transcribe")
        await(app.getString(R.string.studio_transcribe_error))
        assertFalse(posts.single().contains("original.wav"))
        assertTrue(posts.single().contains("name=\"language\"\r\nContent-Length: 2\r\n\r\nfr"))
        fail = false
        tap("Transcribe")
        await("The porch lights are on.")
        edit("The porch lights are on. Come outside for a little fresh air.")
        render("transcript")
        tap("Record")
        await("Start recording")
        tap("Audio file")
        recreate()
        await("Use in speech studio")
        tap("Use in speech studio")
        await("Generate speech")
        await("Kokoro · Ready")
        ui.onNodeWithText("The porch lights are on. Come outside for a little fresh air.").assertExists()
        tap("Generate speech")
        await("0:04")
        render("night")
        back()
        tap("Open chat draft")
        ui.waitUntil(5000) { shadowOf(Looper.getMainLooper()).idle(); frames.isNotEmpty() }
        ui.onNodeWithText("The porch lights are on. Come outside for a little fresh air.").assertExists()
        assertTrue(frames.all { !it.contains("porch") })
        assertEquals(3, posts.size)
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.3f)
    fun fallbackAndCancellationKeepScript() {
        fallback = true
        create {
            tap("Speech studio")
            await(app.getString(R.string.studio_speech_offline))
            edit("Keep this draft")
            ui.onNodeWithText("Generate speech").assertIsNotEnabled()
            render("offline")
            fallback = false
            tap("Retry")
            await("Speed")
            delay = true
            tap("Generate speech")
            await("Cancel")
            ui.waitUntil(5000) { posts.isNotEmpty() }
            // Capture one progress frame and cancel before the delayed response.
            ui.mainClock.autoAdvance = false
            try {
                ui.mainClock.advanceTimeByFrame()
                render("busy")
                tap("Cancel")
            } finally {
                ui.mainClock.autoAdvance = true
            }
            wait.countDown()
            await("Generate speech")
            tap("Home")
            tap("Create")
            tap("Speech studio")
            await("Keep this draft")
            await("Kokoro · Ready")
            ui.onNodeWithText("Save").assertDoesNotExist()
            assertEquals(1, posts.size)
            render("narrow")
        }
    }

    @Test fun recordingCancelInterruptionAndDenial() = create {
        tap("Transcribe audio")
        tap("Start recording")
        onActivity {
            val request = shadowOf(it).lastRequestedPermission
            it.activityResultRegistry.dispatchResult(request.requestCode, Activity.RESULT_CANCELED, null)
        }
        await(app.getString(R.string.studio_mic_denied))
        render("denied")
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        tap("Start recording")
        await("Stop")
        render("recording")
        tap("Cancel")
        await("Start recording")
        tap("Start recording")
        await("Stop")
        moveToState(Lifecycle.State.CREATED)
        moveToState(Lifecycle.State.RESUMED)
        await("Start recording")
        assertTrue(posts.isEmpty())
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1000dp-mdpi")
    fun independentHealthAndStreaming() {
        chatter = true
        sttDown = true
        runBlocking { app.container.settings.setDynamicColor(true) }
        create {
            await("Chatterbox · Ready")
            await("Unavailable")
            tap("Speech studio")
            await("Chatterbox · Ready")
            await("Stream on this phone")
            ui.onNodeWithText("Speed").assertDoesNotExist()
            tap("Stream on this phone")
            ui.onNodeWithText("Format").assertDoesNotExist()
            edit("A sample. Another sentence.")
            render("tablet")
            tap("Generate and play")
            ui.waitUntil(10000) {
                shadowOf(Looper.getMainLooper()).idle()
                File(app.cacheDir, "studio-output").listFiles()?.any { it.length() == sample.size * 2L - 44 && SpeechWave(it.readBytes()).size == (sample.size - 44) * 2 } == true
            }
            val joined = File(app.cacheDir, "studio-output").listFiles()!!.single().readBytes()
            assertEquals(8000, SpeechWave(joined).waveform().durationMs)
            assertFalse(posts.single().contains("speed"))
            assertFalse(posts.single().contains("format"))
            assertTrue(posts.single().contains("\"force_voice\":true"))
            if (ui.onAllNodesWithText("Stop").fetchSemanticsNodes().isNotEmpty()) tap("Stop")
            await("Share")
            back()
            tap("Transcribe audio")
            await(app.getString(R.string.studio_stt_offline))
            ui.onNodeWithText("Start recording").assertIsEnabled()
        }
    }

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun previewPlaybackAndPause() = create {
        tap("Speech studio")
        await("Kokoro · Ready")
        edit("A short sample.")
        tap("Generate speech")
        await("0:04")
        fun control(name: String) {
            ui.waitUntil(5000) {
                shadowOf(Looper.getMainLooper()).idle()
                Snapshot.sendApplyNotifications()
                ui.onAllNodesWithContentDescription(name).fetchSemanticsNodes().isNotEmpty()
            }
        }
        ui.onNodeWithContentDescription("Play preview").performClick()
        control("Pause preview")
        ui.onNodeWithContentDescription("Pause preview").performClick()
        control("Play preview")
        render("large")
        recreate()
        await("Save")
        ui.onNodeWithContentDescription("Play preview").assertExists()
        assertEquals(1, posts.size)
    }

    @Test fun incompleteSpeechAndLegacyCapabilities() {
        chunks = 1
        runBlocking {
            val result = runCatching { StudioApi(app.container.http, url).stream(
                SpeakStreamRequest("Test", forceVoice = true)).toList() }
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        }
        val legacy = HavenJson.decodeFromString<VoiceList>(
            """{"default":"Heart","voices":[{"id":"Heart","label":"Heart"}],"formats":["mp3","wav"]}""")
        assertEquals(listOf("wav"), legacy.playable)
        assertFalse(legacy.capabilities.speed || legacy.capabilities.streaming)
    }

    @Test @Config(shadows = [Recording::class])
    fun microphoneClipStaysLocalUntilTranscribe() {
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        create {
            tap("Transcribe audio")
            await("Ready")
            tap("Start recording")
            await("Stop")
            val start = System.nanoTime()
            ui.waitUntil(3000) { System.nanoTime() - start > 800_000_000 }
            tap("Stop")
            await("Language code")
            assertTrue(posts.isEmpty())
            tap("Transcribe")
            await("The porch lights are on.")
            assertTrue(posts.single().contains("audio/mp4"))
            assertTrue(posts.single().contains("auto"))
            edit("My edited recording")
            tap("Audio file")
            await("Choose audio file")
            tap("Record")
            await("My edited recording")
            tap("Remove clip")
            tap("Cancel")
            ui.onNodeWithText("My edited recording").assertExists()
        }
    }

    @Implements(MediaRecorder::class)
    class Recording : ShadowMediaRecorder() {
        @Implementation fun getMaxAmplitude() = 6000
        @Implementation public override fun stop() {
            File(outputPath).writeText("Synthetic microphone sample")
            super.stop()
        }
    }

    @Test fun savedStateReconstructsEditorsWithoutRestartingWork() {
        val state = SavedStateHandle()
        val original = StudioViewModel(app.container, url, state)
        // Publish the simulated edits together, before this test's main looper goes away.
        Snapshot.withMutableSnapshot {
            original.edit(Transcription(language = "fr", text = "Recorded", elapsed = 100))
            original.chooseInput(true)
            original.edit(Transcription(AudioClip("sample.wav", "audio/wav"), "en", "Picked", 50))
            original.edit(Script("My script", "Sky", "flac", 1.25f))
        }
        val bundle = state.savedStateProvider().saveState()
        val restored = StudioViewModel(app.container, url, SavedStateHandle.createHandle(bundle, null))
        assertEquals(original.draft, restored.draft)
        assertNull(restored.work)
        assertTrue(posts.isEmpty())
    }

    @Test fun serverChangeAndWallModeHideStudioDrafts() = create {
        tap("Speech studio")
        await("Kokoro · Ready")
        edit("Local draft")
        runBlocking { app.container.settings.update("$url/changed", "Phone") }
        await("History")
        tap("Create")
        tap("Speech studio")
        await("Script")
        ui.onNodeWithText("Local draft").assertDoesNotExist()
        runBlocking { app.container.settings.setWallDisplayEnabled(true) }
        await("Conversations")
        ui.onNodeWithText("Script").assertDoesNotExist()
        ui.onNodeWithText("Create").assertDoesNotExist()
        assertTrue(posts.isEmpty())
    }

    class Clips : ContentProvider() {
        override fun onCreate() = true
        override fun getType(uri: Uri) = "audio/wav"
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                           selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }
}
