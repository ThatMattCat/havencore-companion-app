package ai.havencore.companion

import ai.havencore.companion.net.*
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.kiosk.*
import ai.havencore.companion.ui.theme.HavenCoreTheme
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.voice.avatar.*
import android.Manifest
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.AudioManager
import android.provider.Settings
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import java.time.ZonedDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w1120dp-h700dp-land-mdpi")
class RoomVoiceTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val sensor = Reading("sensor.table", "Dining table", "19.5", unit = "°C")
    private val lamp = Reading("light.table", "Pendant light above the dining table", "off", "version", true)
    private val room = Dashboard("tablet", "grant", "kitchen", "Kitchen", listOf(sensor, lamp))
    private val display = DisplayState(Connection.Online, room, room.entities.map { it.entity_id },
        preferences = DisplayPreferences(voice = true))

    @Test fun localWakeDoesNotGrantCaptureOrFollowUp() {
        val old = Json.decodeFromString<DisplayPreferences>("""{"wakeWord":true}""")
        assertFalse(old.voice || old.handsFree || old.avatar || old.followUp)
        assertFalse(old.copy(handsFree = true).valid())
        assertFalse(old.copy(followUp = true).valid())
        assertFalse(old.copy(onlineAnswers = true).valid())
        assertFalse(old.copy(voice = true, keepListening = true).valid())
        assertTrue(old.copy(avatar = true).valid())
    }

    @Test fun roomOnlyAnswersAndNoBlindReversal() {
        fun answer(text: String, state: DisplayState = display) = app.roomAnswer(text, state)
        for (text in listOf("turn on lights in Office", "temperature in Garden", "show my messages")) {
            val result = answer(text)
            assertFalse(result.understood)
            assertTrue(result.choices.isEmpty())
            assertFalse(result.caption.contains(text))
            assertEquals(MoonExpression.Concerned, VoiceTurn(VoiceStep.Speaking, result).face().expression)
        }
        assertFalse(answer("temperature", display.copy(order = listOf(lamp.entity_id))).understood)
        val result = answer("Turn on the lights in Kitchen.")
        val target = result.choices.single()
        assertEquals(lamp.command(room.assignment), result.command(target, display))
        assertNull(result.command(target, display.copy(order = emptyList())))
        for (changed in listOf(lamp.copy(state = "on"), lamp.copy(state = "stale"),
            lamp.copy(controllable = false), lamp.copy(updated = "newer"))) {
            assertNull(result.command(target, display.copy(room = room.copy(entities = listOf(changed)))))
        }
        val second = sensor.copy(entity_id = "sensor.second", state = "-4", unit = "°F")
        val both = display.copy(room = room.copy(entities = listOf(sensor, second)),
            order = listOf(sensor.entity_id, second.entity_id))
        assertEquals(2, answer("temperature", both).choices.size)
        assertEquals("The temperature is minus 4 degrees Fahrenheit.",
            answer("temperature", both.copy(order = listOf(second.entity_id))).caption)
    }

    @Test fun publishedChoicesAreBoundToTheRoomAndRevision() {
        val layout = OwnerDraft(display).document
        fun state(area: String?, revision: Long) = display.copy(room = room.copy(
            dashboard = layout, revision = revision, entities = listOf(sensor, lamp.copy(area_id = area))))
        val here = state("kitchen", 1)
        val answer = app.roomAnswer("Turn on the lights", here)
        val choice = answer.choices.single()
        assertEquals(1L, answer.command(choice, here)!!.revision)
        assertNull(answer.command(choice, state("kitchen", 2)))
        for (other in listOf(state(null, 1), state("hall", 1))) {
            assertNull(answer.command(choice, other))
            assertTrue(app.roomAnswer("Turn on the lights", other).choices.isEmpty())
        }
    }

    @Test fun pairedOriginSpeechUsesNoCredentialsAndJoinsOffsetCues() = runBlocking {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val host = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        MockWebServer().use { server ->
            server.useHttps(host.sslSocketFactory(), false)
            server.start()
            val api = StudioApi(OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
                .build(), server.url("/").toString())
            server.enqueue(MockResponse().setBody("""{"text":"Temperature?"}"""))
            val text = api.transcribe(folder.newFile("wake-test.wav").apply { writeBytes(byteArrayOf(1)) },
                "audio/wav", "en")
            val post = server.takeRequest()
            assertEquals("/api/stt/transcribe", post.path)
            assertNull(post.getHeader("Authorization"))
            val reply = app.roomAnswer(text, display)
            val args = SpeakStreamRequest(reply.caption)
            fun stream(count: Int, cues: Boolean = true) = MockResponse().setBody(buildString {
                appendLine("""{"type":"start","stream_id":"synthetic"}""")
                repeat(count) { n ->
                    val meta = """"seq":$n,"offset_ms":${n * 500},"duration_ms":500"""
                    appendLine("""{"type":"audio",$meta,"data":"YQ=="}""")
                    val vowel = if (n == 0) "D" else "B"
                    if (cues) appendLine("""{"type":"visemes",$meta,"cues":[{"start":0.0,"end":0.25,"value":"$vowel"}]}""")
                }
                appendLine("""{"type":"done","sentences":$count}""")
            })
            server.enqueue(stream(2))
            val chunks = api.speech(args, true).toList()
            val request = server.takeRequest()
            assertNull(request.getHeader("Authorization"))
            assertEquals("/api/tts/speak/stream", request.path)
            assertEquals(args, HavenJson.decodeFromString<SpeakStreamRequest>(request.body.readUtf8()))
            assertEquals(listOf(0L, 500L), chunks.map { it.offsetMs })
            val timeline = chunks.fold(VisemeTimeline()) { t, c -> t.appendCues(c.cues, c.offsetMs) }
            assertEquals("D", timeline.cueAt(.01)?.value)
            assertNull(timeline.cueAt(.25))
            assertEquals("B", timeline.cueAt(.5)?.value)
            assertNull(timeline.cueAt(.75))
            server.enqueue(stream(1, cues = false))
            assertTrue(api.speech(args, true).toList().single().cues.isEmpty())
            server.enqueue(stream(1))
            assertTrue(api.speech(args, false).toList().single().cues.isEmpty())
            server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", server.url("/other")))
            assertTrue(runCatching { api.speech(args, true).toList() }.isFailure)
            assertEquals(5, server.requestCount)
        }
    }

    @Test fun audioFocusIsTransientAndLossInterruptsWithoutResume() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val manager = shadowOf(app.getSystemService(AudioManager::class.java))
        val audio = AndroidRoomSpeech(app, "https://room.invalid", true)
        var lost = 0
        manager.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        assertFalse(audio.takeFocus { lost++ })
        manager.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        assertTrue(audio.takeFocus { lost++; audio.stop() })
        val request = manager.lastAudioFocusRequest
        assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, request.durationHint)
        request.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        request.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertSame(request.audioFocusRequest, manager.lastAbandonedAudioFocusRequest)
        assertEquals(1, lost)
        assertThrows(IllegalArgumentException::class.java) { AndroidRoomSpeech(app, "http://room.invalid", false) }
    }

    @Test fun onlySpeakingUsesMouthCues() {
        val vowel = MouthShape(a = .9f)
        for (step in VoiceStep.entries) {
            val turn = VoiceTurn(step, app.roomAnswer("temperature in Kitchen", display))
            assertEquals(if (step == VoiceStep.Speaking) vowel else MouthShape.Closed, turn.face(vowel).mouth)
            assertEquals(MouthShape.Closed, turn.face().mouth)
        }
        assertEquals(MoonExpression.Sad, VoiceTurn(VoiceStep.Error).face(vowel).expression)
        assertEquals(MoonExpression.Thinking, VoiceTurn(VoiceStep.Thinking).face().expression)
    }

    @Test fun stopRejectsLateMouthCues() = runBlocking {
        val fake = FakeSpeech()
        val callback = CompletableDeferred<(MouthShape) -> Unit>()
        val audio = object : RoomSpeech by fake {
            override suspend fun speak(text: String, started: () -> Unit, mouth: (MouthShape) -> Unit) {
                started()
                callback.complete(mouth)
                awaitCancellation()
            }
        }
        val voice = RoomVoice(app, this, { display }, { _, _, _ -> error("Older agent") }) { audio }
        voice.start()
        val cue = withTimeout(2_000) {
            fake.captured.send(true)
            fake.transcript.send("temperature")
            callback.await()
        }
        cue(MouthShape(o = .8f))
        assertEquals(.8f, voice.mouth.value.o)
        voice.stop()
        cue(MouthShape(i = .75f))
        assertEquals(MouthShape.Closed, voice.mouth.value)
        assertNull(voice.turn)
    }

    @Test @Config(qualifiers = "en-rUS-w360dp-h360dp-mdpi")
    fun idleAndPlaybackFrames() = moonFrames(reduced = false)

    @Test @Config(qualifiers = "en-rUS-w360dp-h360dp-night-mdpi")
    fun reducedMotionPreservesStillExpressions() = moonFrames(reduced = true)

    private fun moonFrames(reduced: Boolean) {
        val key = Settings.Global.ANIMATOR_DURATION_SCALE
        val previous = Settings.Global.getFloat(app.contentResolver, key, 1f)
        try {
            if (reduced) Settings.Global.putFloat(app.contentResolver, key, 0f)
            ui.mainClock.autoAdvance = false
            val face = mutableStateOf(MoonFace())
            Robolectric.buildActivity(ComponentActivity::class.java).use { host ->
                val activity = host.setup().get()
                activity.setContent {
                    HavenCoreTheme {
                        Surface { KioskAvatar(face.value, Modifier.fillMaxSize()) }
                    }
                }
                fun frame(name: String, elapsed: Long = 300): Bitmap {
                    // Flush the new cue before stepping the paused frame clock.
                    Snapshot.sendApplyNotifications()
                    ui.mainClock.advanceTimeBy(elapsed)
                    return ui.runOnIdle {
                        val view = activity.findViewById<View>(android.R.id.content)
                        val prefix = if (reduced) "still" else "motion"
                        renderView("$prefix-$name", view, "hc23")
                        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also {
                            view.draw(Canvas(it))
                        }
                    }
                }
                val rest = frame("rest")
                assertEquals(reduced, rest.sameAs(frame("rise", 1_100)))
                assertEquals(reduced, rest.sameAs(frame("blink", 2_200)))
                val reply = VoiceTurn(VoiceStep.Speaking, app.roomAnswer("temperature", display))
                face.value = reply.face()
                val closed = frame("closed")
                assertFalse(rest.sameAs(closed))
                val vowels = listOf(MouthShape(a = .9f), MouthShape(i = .75f), MouthShape(u = .85f),
                    MouthShape(e = .6f), MouthShape(o = .8f))
                val frames = mutableListOf(closed)
                for ((index, vowel) in vowels.withIndex()) {
                    face.value = reply.face(vowel)
                    val current = frame("vowel-$index", 48)
                    assertEquals(reduced, frames.any(current::sameAs))
                    frames.add(current)
                }
                face.value = reply.face()
                assertTrue(closed.sameAs(frame("gap", 48)))
                face.value = VoiceTurn(VoiceStep.FollowUp).face(vowels.first())
                val follow = frame("follow")
                assertFalse(closed.sameAs(follow))
                face.value = VoiceTurn(VoiceStep.FollowUp).face()
                assertTrue(follow.sameAs(frame("listening")))
            }
        } finally {
            ui.mainClock.autoAdvance = true
            Settings.Global.putFloat(app.contentResolver, key, previous)
        }
    }

    private fun preview(name: String, dynamic: Boolean = false, reduced: Boolean = false) {
        val key = Settings.Global.ANIMATOR_DURATION_SCALE
        val previous = Settings.Global.getFloat(app.contentResolver, key, 1f)
        try {
            if (reduced) {
                Settings.Global.putFloat(app.contentResolver, key, 0f)
                assertFalse(android.animation.ValueAnimator.areAnimatorsEnabled())
            }
            val state = display.copy(room = room.copy(voice_chat = true), preferences = display.preferences.copy(avatar = true))
            val now = ZonedDateTime.parse("2026-12-20T09:10Z")
            var clock by mutableStateOf(false)
            val phase = mutableStateOf<VoiceTurn?>(null)
            shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
            Robolectric.buildActivity(ComponentActivity::class.java).use { host ->
                val activity = host.setup().get()
                activity.setContent {
                    HavenCoreTheme(dynamicColor = dynamic) {
                        val scope = rememberCoroutineScope()
                        val voice = remember { RoomVoice(app, scope, { state }, { _, _, _ -> error("Preview") }) { FakeSpeech() } }
                        val turn = phase.value
                        when {
                            clock -> Screensaver(state, now, failed = false) { clock = false }
                            turn == null -> RoomDashboard(state, {}, {}, {}, now, ask = {}, sleep = { clock = true })
                            else -> VoicePanel(state, voice, turn) {}
                        }
                    }
                }
                fun shot(suffix: String) = ui.runOnIdle { renderScreen("$name-$suffix", activity, "hc23") }
                ui.onNodeWithText("Ask Selene").performScrollTo().assertIsNotEnabled()
                shot("denied")
                ui.onNodeWithContentDescription("Start screensaver").performClick()
                ui.onNodeWithTag("kioskMoon", useUnmergedTree = true).assertIsDisplayed()
                shot("idle")
                ui.onNodeWithText("Touch to return").performClick()
                ui.onNodeWithText("Ask Selene").assertIsNotEnabled()
                for (phaseName in listOf("temperature", "turn on lights")) {
                    ui.runOnIdle { phase.value = VoiceTurn(VoiceStep.Speaking, app.roomAnswer(phaseName, state)) }
                    ui.onNodeWithTag("kioskMoon").assertIsDisplayed()
                    ui.onNodeWithText("Stop").assertIsDisplayed().assertHeightIsAtLeast(HavenTokens.Layout.TouchTarget)
                    if (phaseName == "turn on lights") ui.onNodeWithText(lamp.entity_id).performScrollTo().assertIsDisplayed()
                    shot(if (phaseName == "temperature") "reply" else "light")
                }
                val caption = "Look for the three bright stars in a short line. " +
                    "Those mark the belt of Orion. Follow the line down toward the horizon and you may see Sirius, " +
                    "the brightest star in the night sky. Its light has been travelling for more than eight years."
                ui.runOnIdle { phase.value = VoiceTurn(VoiceStep.Answer, VoiceAnswer(null, caption)) }
                ui.onNodeWithText("Reply").assertIsDisplayed().assertHeightIsAtLeast(HavenTokens.Layout.TouchTarget)
                ui.onNodeWithText("Back to room").assertIsDisplayed().assertHeightIsAtLeast(HavenTokens.Layout.TouchTarget)
                shot("conversation")
                ui.onNodeWithText(caption).performScrollTo().assertIsDisplayed()
                shot("scrolled")
            }
        } finally {
            Settings.Global.putFloat(app.contentResolver, key, previous)
        }
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-port-mdpi")
    fun portrait() = preview("portrait")

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-port-mdpi")
    fun dynamic() = preview("dynamic", dynamic = true)

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-port-night-mdpi", fontScale = 1.3f)
    fun largeTextWithoutMotion() = preview("narrow", reduced = true)
}
