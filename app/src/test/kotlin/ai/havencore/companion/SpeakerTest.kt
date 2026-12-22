package ai.havencore.companion

import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.studio.SpeakerController
import ai.havencore.companion.wakeword.PcmWavWriter
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import kotlin.math.sin
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h840dp-mdpi")
class SpeakerTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val server = MockWebServer()
    private val url get() = server.url("/").toString().trimEnd('/')
    private val receivers = "/api/companion/pairing/receivers"
    private val den = "269034e7-a178-4a23-b9cb-819245823ef2"
    private val room = "65de4ae4-67d6-425b-a6db-755a39b523a2"
    private val phone = "7ae0c183-9d7e-4491-8a97-c23a654a1480"
    private val path = "/api/companion/pairing/speakers"
    private val pairing = UUID.randomUUID().toString()
    private val requests = ConcurrentLinkedQueue<RecordedRequest>()
    private val commands get() = requests.filter { it.method == "POST" && it.path!!.startsWith(path) }
    private val wait = CountDownLatch(1)
    private lateinit var sample: ByteArray
    @Volatile private var revision = UUID.randomUUID().toString()
    private val wakeRevision = UUID.randomUUID().toString()
    @Volatile private var standby = false
    @Volatile private var delayWake = false
    @Volatile private var wakeFailure = 0
    @Volatile private var denied = false
    @Volatile private var empty = false
    @Volatile private var offline = false
    @Volatile private var delayPlay = false
    @Volatile private var uploadFailure = 0
    @Volatile private var stopped = "stopped"
    @Volatile private var stopFailure = false
    @Volatile private var entity = "media_player.den"
    @Volatile private var level = 25
    @Volatile private var currentVolume = 25
    @Volatile private var reported = "playing"
    @Volatile private var name = "Reading nook"

    @Before fun setup() {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val host = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        val client = OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
        val key = KeyGenerator.getInstance("AES").generateKey()
        val file = folder.newFile("clip.wav")
        PcmWavWriter(file).use { writer ->
            writer.writeFrame(ShortArray(64000) { (sin(it * .3) * sin(it * .0002) * 12000).toInt().toShort() })
        }
        sample = file.readBytes()
        server.useHttps(host.sslSocketFactory(), false)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                val target = request.requestUrl!!
                val response = MockResponse()
                when (target.encodedPath) {
                    "/api/tts/health" -> return response.setBody("""{"status":"healthy"}""")
                    "/api/tts/voices" -> return response.setBody("""{"default":"Heart","formats":["wav"],
                        "capabilities":{"provider":"Kokoro"},"voices":[{"id":"Heart","label":"Heart"}]}""")
                    "/api/tts/speak" -> return response.setHeader("Content-Type", "audio/wav").setBody(Buffer().write(sample))
                }
                if (target.encodedPath.startsWith(receivers)) {
                    if (denied || request.getHeader("Authorization") != "Bearer synthetic") return response.setResponseCode(403)
                    if (target.encodedPath == receivers) {
                        val rows = listOf(
                            AudioTarget(den, "Haven", "den", true, "available", revision, 30),
                            AudioTarget(room, "Haven", "kitchen", true, "available", revision, 25),
                            AudioTarget(phone, "Phone", null, false, "quiet", null, null))
                        return response.setBody(Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(AudioTarget.serializer()), rows))
                    }
                    val id = target.encodedPath.removeSuffix("/stop").substringAfterLast('/')
                    val tracks = listOf(room, den).map { AudioTrack(it, if (target.encodedPath.endsWith("/stop"))
                        "stopped" else if (request.method == "POST") "queued" else "playing", 20) }
                    return response.setBody(Json.encodeToString(AudioReport.serializer(), AudioReport(id, tracks)))
                }
                if (!target.encodedPath.startsWith(path)) return response.setResponseCode(404)
                if (request.getHeader("Authorization") != "Bearer synthetic" || denied) return response.setResponseCode(403)
                if (target.encodedPath == path) {
                    if (offline) return response.setResponseCode(502)
                    val list = if (empty) emptyList() else listOf(
                        Speaker("media_player.porch", "Patio", 45, null),
                        if (standby) Speaker("media_player.den", name, null, null, wakeRevision)
                        else Speaker("media_player.den", name, currentVolume, revision),
                        Speaker("media_player.office", name, 65, revision),
                        Speaker("media_player.kitchen", "Kitchen", 50, revision))
                    return response.setBody(Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Speaker.serializer()), list))
                }
                if (target.encodedPath == "$path/wake") {
                    if (delayWake) wait.await(15, TimeUnit.SECONDS)
                    if (wakeFailure != 0) return response.setResponseCode(wakeFailure).setHeader("Retry-After", "0")
                    standby = false
                    currentVolume = level
                    return response.setBody(Json.encodeToString(Speaker.serializer(), Speaker(entity, name, level, revision)))
                }
                val stop = target.encodedPath.endsWith("/stop")
                val send = !stop && request.method == "POST"
                if (send && delayPlay) wait.await(15, TimeUnit.SECONDS)
                if (send && uploadFailure != 0 || stop && stopFailure) {
                    return response.setResponseCode(if (stop) 502 else uploadFailure)
                        .addHeader("Retry-After", "0").addHeader("Location", "$url/leak")
                }
                val id = target.encodedPath.removeSuffix("/stop").substringAfterLast('/')
                val outcome = when {
                    send -> "queued"
                    stop -> stopped
                    else -> reported
                }
                return response.setBody(Json.encodeToString(Playback.serializer(), Playback(entity, id, outcome, level)))
            }
        }
        server.start()
        val store = PairingStore(folder.root) { key }
        store.save(Pairing(url, pairing, "Phone", "synthetic"))
        ReflectionHelpers.setField(app.container, "http", client.build())
        // Match production. Cancelled studio probes must not share HTTP/2 streams with paired commands.
        client.connectionPool(okhttp3.ConnectionPool()).dispatcher(okhttp3.Dispatcher())
        ReflectionHelpers.setField(app.container, "pairing", PairingController(store, PairingApi(client)))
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
        assertTrue(requests.none { !it.path!!.startsWith(path) && !it.path!!.startsWith(receivers) && it.path != "/api/companion/pairing/memory/count" &&
            it.path != "/api/companion/pairing/automations" && it.getHeader("Authorization") != null })
        assertTrue(requests.none { it.path == "/leak" })
    }

    private fun await(text: String) = ui.awaitContent(text)
    private fun tap(text: String) = ui.onNode(hasText(text) and hasClickAction()).performClick()
    private fun closeSheet() = ui.onNodeWithContentDescription("Close").performClick()
    private fun sheet(file: String, title: String) {
        val root = ui.onNodeWithText(title).fetchSemanticsNode().root as ViewRootForTest
        ui.runOnIdle { renderView(file, root.view, "hc13") }
    }

    private fun create(import: Boolean = false, block: ActivityScenario<MainActivity>.() -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { launch ->
            await("Create")
            tap("Create")
            await("Speech studio")
            if (import) {
                tap("Transcribe audio")
                await("Audio file")
                tap("Audio file")
                tap("Choose audio file")
                launch.onActivity {
                    val picker = shadowOf(it).nextStartedActivityForResult
                    Robolectric.setupContentProvider(StudioTest.Clips::class.java, "clips")
                    val uri = Uri.parse("content://clips/private-name.wav")
                    shadowOf(app.contentResolver).registerInputStream(uri, sample.inputStream())
                    it.activityResultRegistry.dispatchResult(picker.requestCode, Activity.RESULT_OK, Intent().setData(uri))
                }
            } else {
                tap("Speech studio")
                await("Kokoro · Ready")
                ui.onNode(hasSetTextAction()).performTextReplacement("Come outside for some fresh air.")
                tap("Generate speech")
            }
            await("Choose a speaker")
            await("0:04")
            ui.onNodeWithContentDescription("Play preview").assertExists()
            assertTrue(requests.none { it.path!!.startsWith(path) })
            launch.block()
        }
    }

    private fun selectReceivers(name: String) {
        fun render(suffix: String, title: String) {
            val root = ui.onNodeWithText(title).fetchSemanticsNode().root as ViewRootForTest
            ui.runOnIdle { renderView("$name-$suffix", root.view, "hc21") }
        }
        fun select(text: String) {
            ui.onNodeWithText(text).performScrollTo().performClick()
        }
        ui.onNode(hasText("Phones and tablets") and hasClickAction()).performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        await(den)
        ui.onNodeWithText(phone).assertIsNotEnabled()
        select(room)
        select(den)
        render("list", den)
        select("Review selection (2)")
        await("Share household clip (2)")
        ui.onNodeWithText("Share household clip (2)").performScrollTo()
        render("review", den)
        assertTrue(requests.none { it.method == "POST" && it.path!!.startsWith(receivers) })
    }

    @Test fun householdReviewExactTargetsAndStop() = create {
        selectReceivers("phone")
        tap("Share household clip (2)")
        await("Playing")
        val root = ui.onNodeWithText("Stop selected devices").fetchSemanticsNode().root as ViewRootForTest
        ui.runOnIdle { renderView("phone-status", root.view, "hc21") }
        val sent = requests.single { it.method == "POST" && it.path!!.startsWith(receivers) }
        assertEquals(listOf(room, den), sent.requestUrl!!.queryParameterValues("target"))
        assertEquals("20", sent.requestUrl!!.queryParameter("volume"))
        assertEquals("true", sent.requestUrl!!.queryParameter("household"))
        assertArrayEquals(sample, sent.body.readByteArray())
        tap("Stop selected devices")
        await("Playback ended")
        assertTrue(commands.isEmpty())
        assertEquals(1, requests.count { it.path!!.endsWith("/stop") })
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.3f)
    fun householdStaleReceiverLeavesFileLocal() = create(import = true) {
        selectReceivers("small")
        revision = UUID.randomUUID().toString()
        tap("Share household clip (2)")
        await(app.getString(R.string.audio_changed))
        assertTrue(commands.isEmpty())
        assertTrue(requests.none { it.method == "POST" && it.path!!.startsWith(receivers) })
    }

    private fun openPicker() {
        // The preview button is still in the tree while the previous sheet closes.
        ui.waitUntil(10_000) {
            ui.onAllNodesWithContentDescription("Close").fetchSemanticsNodes().isEmpty()
        }
        ui.onNode(hasText("Choose a speaker") and hasClickAction()).performScrollTo()
            .assertIsDisplayed().assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun review() {
        openPicker()
        await("media_player.den")
        ui.onNodeWithText("media_player.den").performScrollTo()
        tap("media_player.den")
        await("Send and play at 25%")
        assertTrue(commands.isEmpty())
    }

    private fun selectStandby(render: String) {
        standby = true
        openPicker()
        await("Standby")
        ui.onNodeWithText("media_player.den").performScrollTo().assertIsEnabled()
        ui.onNodeWithText("Patio").assertIsNotEnabled()
        sheet("$render-list", "media_player.den")
        tap("media_player.den")
        await("Wake speaker")
        ui.onNodeWithText("Wake speaker").performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription("Speaker volume").assertDoesNotExist()
        sheet(render, "Wake speaker")
        assertTrue(commands.isEmpty())
    }

    @Test fun standbyWakeHasNoClipAndRequiresSeparateReview() = create {
        level = 14
        delayWake = true
        selectStandby("wake")
        tap("Wake speaker")
        await(app.getString(R.string.speaker_waking))
        sheet("waking", app.getString(R.string.speaker_waking))
        wait.countDown()
        await("Send and play at 14%")
        val wake = commands.single()
        assertEquals("$path/wake", wake.requestUrl!!.encodedPath)
        assertEquals("media_player.den", wake.requestUrl!!.queryParameter("entity_id"))
        assertEquals(wakeRevision, wake.requestUrl!!.queryParameter("revision"))
        assertNull(wake.requestUrl!!.queryParameter("volume"))
        assertEquals(0L, wake.bodySize)
        sheet("awakened", "Speaker volume")
        tap("Send and play at 14%")
        await("Playing")
        assertEquals(2, commands.size)
        assertEquals(revision, commands.last().requestUrl!!.queryParameter("revision"))
        assertArrayEquals(sample, commands.last().body.readByteArray())
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.3f)
    fun standbyFailureRefreshOnlyReads() = create {
        name = "Bookshelf speaker beside the downstairs window"
        wakeFailure = 503
        selectStandby("wake-narrow")
        tap("Wake speaker")
        await("Refresh speakers")
        sheet("wake-error", "Refresh speakers")
        tap("Refresh speakers")
        await("Standby")
        assertEquals(1, commands.size)
        assertEquals(0L, commands.single().bodySize)
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun standbyRejectsSameNameDifferentEntity() {
        runBlocking { app.container.settings.setDynamicColor(true) }
        create {
            entity = "media_player.office"
            selectStandby("wake-tablet")
            tap("Wake speaker")
            await("Refresh speakers")
            ui.onNodeWithContentDescription("Speaker volume").assertDoesNotExist()
            assertEquals(1, commands.size)
        }
    }

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun rotationDuringWakeNeverReplaysOrSends() = create {
        delayWake = true
        selectStandby("wake-dark")
        tap("Wake speaker")
        await(app.getString(R.string.speaker_waking))
        ui.waitUntil(5000) { commands.isNotEmpty() }
        recreate()
        wait.countDown()
        await("media_player.den")
        assertTrue(requests.count { it.requestUrl?.encodedPath == path } >= 2)
        assertEquals(1, commands.size)
        assertEquals(0L, commands.single().bodySize)
        ui.onNodeWithContentDescription("Speaker volume").assertDoesNotExist()
    }

    @Test fun previewReviewCancelAndStopAfterRotation() = create {
        onActivity { renderScreen("preview", it, "hc13") }
        tap("Choose a speaker")
        await("media_player.den")
        ui.onNodeWithText("media_player.den").performScrollTo()
        ui.onNodeWithText("Patio").assertIsNotEnabled()
        sheet("list", "media_player.den")
        ui.onNodeWithText("Find a speaker").performTextInput("den")
        ui.onNodeWithText("media_player.office").assertDoesNotExist()
        tap("media_player.den")
        await("Send and play at 25%")
        closeSheet()
        await("Choose a speaker")
        review()
        ui.onNodeWithContentDescription("Speaker volume").performSemanticsAction(SemanticsActions.SetProgress) { it(35f) }
        await("Send and play at 35%")
        sheet("review", "Speaker volume")
        level = 35
        delayPlay = true
        tap("Send and play at 35%")
        await("Checking and sending…")
        recreate()
        await("Checking and sending…")
        wait.countDown()
        await("Playing")
        sheet("playing", "Playing")
        val upload = commands.single()
        assertEquals("media_player.den", upload.requestUrl!!.queryParameter("entity_id"))
        assertEquals("35", upload.requestUrl!!.queryParameter("volume"))
        assertEquals(revision, upload.requestUrl!!.queryParameter("revision"))
        assertArrayEquals(sample, upload.body.readByteArray())
        closeSheet()
        await("Controls")
        tap("Controls")
        tap("Stop speaker")
        await("Stopped")
        assertEquals(2, commands.size)
        assertEquals(upload.requestUrl!!.encodedPath + "/stop", commands.last().path)
        tap("Done")
        await("Choose a speaker")
    }

    @Test @Config(qualifiers = "+night")
    fun importedAudioFailureOnlyRetriesRead() = create(import = true) {
        review()
        sheet("dark", "Speaker volume")
        uploadFailure = 503
        tap("Send and play at 25%")
        await("Playback unconfirmed")
        sheet("unknown", "Playback unconfirmed")
        assertEquals(1, commands.size)
        assertArrayEquals(sample, commands.single().body.readByteArray())
        assertFalse(commands.single().headers.toString().contains("private-name"))
        tap("Check playback")
        await("Playing")
        assertEquals(1, commands.size)
        stopFailure = true
        tap("Stop speaker")
        await("Stop unconfirmed")
        assertEquals(2, commands.size)
        tap("Check playback")
        await("Playing")
        assertEquals(2, commands.size)
    }

    @Test fun staleSelectionAndDeniedAccess() = create {
        review()
        revision = UUID.randomUUID().toString()
        tap("Send and play at 25%")
        await(app.getString(R.string.speaker_changed))
        tap("Done")
        denied = true
        openPicker()
        await(app.getString(R.string.speaker_denied))
        sheet("denied", "Retry")
        denied = false
        empty = true
        tap("Retry")
        await(app.getString(R.string.speaker_empty))
        assertTrue(commands.isEmpty())
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.3f)
    fun largeTextLongLabelsAndUnexpectedTarget() {
        name = "Bookshelf speaker beside the downstairs window"
        create {
            review()
            ui.onNodeWithText("Send and play at 25%").performScrollTo()
            sheet("narrow", "Speaker volume")
            entity = "media_player.office"
            tap("Send and play at 25%")
            await("Playback unconfirmed")
            tap("Check playback")
            await("Playback unconfirmed")
            assertEquals(1, commands.size)
        }
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun dynamicTabletAndUnverifiedLevel() {
        runBlocking { app.container.settings.setDynamicColor(true) }
        create {
            review()
            sheet("tablet", "Speaker volume")
            level = 99
            tap("Send and play at 25%")
            await("Playback unconfirmed")
            assertEquals(1, commands.size)
        }
    }

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun queuedCanCancelBeforeSpeakerFetch() = create {
        review()
        reported = "queued"
        stopped = "cancelled"
        tap("Send and play at 25%")
        await("Queued")
        sheet("queued", "Queued")
        tap("Stop speaker")
        await("Cancelled before playback")
        ui.onNodeWithText("Stop speaker").assertDoesNotExist()
        assertEquals(2, commands.size)
    }

    @Test fun offlineBeforeUploadAndRevokedAfterReview() = create {
        review()
        offline = true
        tap("Send and play at 25%")
        await(app.getString(R.string.speaker_unsent))
        tap("Done")
        offline = false
        review()
        denied = true
        tap("Send and play at 25%")
        await(app.getString(R.string.speaker_denied))
        assertTrue(commands.isEmpty())
    }

    @Test fun redirectCannotForwardTheClip() = create {
        review()
        uploadFailure = 307
        tap("Send and play at 25%")
        await("Playback unconfirmed")
        assertEquals(1, commands.size)
        ui.onNodeWithContentDescription("Pause preview").assertDoesNotExist()
    }

    @Test fun wallDisplayAndDifferentOriginCannotRecoverOrSend() {
        val scope = CoroutineScope(Dispatchers.Main)
        val saved = SavedStateHandle()
        val route = SpeakerRoute(pairing, Speaker(entity, name, 25, revision), 25, UUID.randomUUID().toString())
        saved["playback"] = Json.encodeToString(SpeakerRoute.serializer(), route)
        val output = SpeakerController(app.container, url, scope, saved) { true }
        runBlocking { app.container.settings.setWallDisplayEnabled(true) }
        output.resume()
        ui.waitUntil(5000) {
            shadowOf(Looper.getMainLooper()).idle()
            output.phase == R.string.room_revoked
        }
        runBlocking {
            app.container.settings.setWallDisplayEnabled(false)
            app.container.settings.update("https://different.invalid", "Phone")
            assertTrue(runCatching { output.list(pairing) }.isFailure)
        }
        scope.cancel()
        assertTrue(requests.isEmpty())
    }
}
