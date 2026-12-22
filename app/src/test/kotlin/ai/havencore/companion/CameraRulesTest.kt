package ai.havencore.companion

import ai.havencore.companion.net.TodayApi
import ai.havencore.companion.pairing.*
import android.app.KeyguardManager
import android.os.Looper
import android.view.WindowManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider.getApplicationContext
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.util.concurrent.ConcurrentLinkedQueue
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h840dp-mdpi")
class CameraRulesTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val settings get() = app.container.settings
    private val lock get() = shadowOf(app.getSystemService(KeyguardManager::class.java))
    private val server = MockWebServer()
    private val root = "/api/companion/pairing/camera-rules"
    private val requests = ConcurrentLinkedQueue<RecordedRequest>()
    private val changes = ConcurrentLinkedQueue<JsonObject>()
    private val proof = "1893456000." + "a".repeat(64)
    private val invite = "Private alerts on this phone"
    private val accept = "Opt in to alerts"
    private val compare = "Compare dry run"
    private val confirm = "Confirm and save rules"
    private val back = "Back to draft"
    @Volatile private var policy = """{"schema_version":1,"delivery":"dry_run","timezone":"UTC",
        "presence_max_age_s":300,"rules":[]}"""
    @Volatile private var revision = 1
    @Volatile private var editor = true
    @Volatile private var revoked = false
    @Volatile private var offline = false
    @Volatile private var opted = false
    @Volatile private var loseReply = false
    @Volatile private var conflict = false
    @Volatile private var wrong = false
    @Volatile private var camera = "porch"
    @Volatile private var unsupported: String? = "{}"

    private fun cases() = listOf("home","away","sleeping","missing","conflict","stale").joinToString(",") { name ->
        val mode = if (name in listOf("home","away","sleeping")) name else "unknown"
        val facts = """"delivery":"dry_run","facts":{"camera":"$camera","label":"person","count":1,
            "contact":"missing","identity":"unresolved","spatial":[]},
            "household":{"local":"2030-01-10T23:00:00Z","mode":"$mode","presence":"$name"}"""
        val result = """{$facts,"quiet":false,"effective":"history","outcome":"history","checks":[]}"""
        val after = if (name == "away" || name == "sleeping")
            """{$facts,"quiet":true,"effective":"history","outcome":"priority","rule_id":"person_1",
            "checks":[{"rule_id":"person_1","rank":0,"reason":"matched","remaining_s":0,"cooldown_s":60}]}""" else result
        val blocked = unsupported != null && unsupported != "{}"
        """{"case":"$name","before":$result,"after":{"facts_blocked":$blocked,${after.drop(1)}}"""
    }

    @Before fun prepare() {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val host = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        val client = OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
        server.useHttps(host.sslSocketFactory(), false)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                val path = request.path!!
                if (!path.startsWith(root)) return MockResponse().setResponseCode(404)
                if (offline) return MockResponse().setResponseCode(503)
                if (revoked) return MockResponse().setResponseCode(403)
                val target = """"schema_version":1,"camera":"${if (wrong) "other" else camera}""""
                val json = when (path) {
                    "$root/access" -> """{"schema_version":1,"edit":${if (editor) """["$camera"]""" else "[]"},"receive":["$camera"]}"""
                    "$root?camera=$camera" -> """{$target,"revision":$revision,"opted_in":$opted,
                        "settings":${if (editor) policy else "null"}}"""
                    root -> {
                        val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
                        changes.add(body)
                        val action = body.getValue("action").jsonPrimitive.content
                        if (action == "preview") {
                            """{$target,"revision":$revision,"review":"$proof","unsupported":$unsupported,"cases":[${cases()}]}"""
                        } else {
                            if (conflict) return MockResponse().setResponseCode(409)
                            if (action == "consent") opted = body.getValue("opted_in").jsonPrimitive.boolean
                            else policy = body.getValue("settings").toString()
                            revision++
                            if (loseReply) return MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
                            """{$target,"revision":$revision}"""
                        }
                    }
                    else -> return MockResponse().setResponseCode(404)
                }
                return MockResponse().setBody(json).setHeader("Content-Type","application/json")
            }
        }
        server.start()
        val url = server.url("/").toString().trimEnd('/')
        val key = KeyGenerator.getInstance("AES").generateKey()
        val store = PairingStore(folder.root) { key }
        store.save(Pairing(url, "00000000-0000-4000-8000-000000000001", "Phone", "synthetic"))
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
        lock.setKeyguardLocked(false)
        server.shutdown()
        assertTrue(requests.none { it.path!!.startsWith("/api/camera-rules") || "/pairing/display" in it.path!! })
        assertTrue(requests.filter { it.path!!.startsWith(root) }.all {
            it.requestUrl!!.isHttps && it.getHeader("Authorization") == "Bearer synthetic" &&
                it.getHeader("Cache-Control") == "no-store" && it.getHeader("X-HavenCore-Dashboard") == null
        })
    }

    private fun tap(text: String) {
        ui.awaitContent(text)
        ui.onAllNodesWithText(text).onLast().performScrollTo().performClick()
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
            ui.onNode(hasSetTextAction()).performTextReplacement("camera rules")
            tap("Camera rules")
            scenario.walk()
        }
    }

    private fun ActivityScenario<MainActivity>.render(name: String) {
        ui.waitForIdle()
        onActivity { renderScreen(name, it, "camera-rules") }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.5f)
    fun narrowRuleKeyboardPreview() = ruleKeyboardPreview("narrow")

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun wideRuleKeyboardPreview() = ruleKeyboardPreview("wide")

    private fun ruleKeyboardPreview(size: String) = open {
        tap("Household timing")
        tap("Quiet hours")
        tap(back)
        tap("Add rule")
        tap("History")
        ui.onNodeWithText("Priority").performClick()
        tap(back)
        ui.onNodeWithText(compare).cameraEnter()
        ui.awaitContent(confirm)
        val away = ui.onNodeWithText("Away")
        away.performScrollTo().assert(hasText("held by quiet hours", substring = true))
        render("$size-comparison")
        away.cameraEnter()
        ui.onNodeWithText("Proposed · person_1 · History (Priority held by quiet hours)").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Away · person_1 · History (Priority held by quiet hours)").assertExists()
        ui.onNodeWithText(app.getString(R.string.rules_activation)).assertExists()
        render("$size-explanation")
        assertEquals("preview", changes.single().getValue("action").jsonPrimitive.content)
        assertFalse(opted)
    }

    @Test fun editCompareAndVerifyNoImplicitConsent() = open {
        ui.awaitContent(invite)
        onActivity { assertTrue(it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) }
        render("overview")
        tap("Household timing")
        tap("Quiet hours")
        ui.onNodeWithText("End · HH:mm").performScrollTo()
        render("timing")
        tap(back)
        tap("Add rule")
        tap("History")
        ui.onNodeWithText("Priority").performClick()
        ui.onNode(hasSetTextAction() and hasText("Cooldown · 0–86400 seconds")).performScrollTo().performTextReplacement("60")
        render("rule")
        tap(back)
        tap(compare)
        ui.awaitContent(confirm)
        render("review")
        tap("Away")
        ui.onNodeWithText("Proposed · person_1 · History (Priority held by quiet hours)").performScrollTo()
        render("explanation")
        tap(confirm)
        ui.awaitContent(app.getString(R.string.rules_saved))
        ui.onNodeWithText("porch · Policy 2").assertExists()
        assertFalse(opted)
        assertEquals(2, changes.size)
        assertEquals(changes.first() - listOf("action","review"), changes.last() - listOf("action","review"))
        assertEquals(proof, changes.last().getValue("review").jsonPrimitive.content)
        val draft = Json.parseToJsonElement(policy).jsonObject
        assertEquals("22:00", draft.getValue("quiet_hours").jsonObject.getValue("start").jsonPrimitive.content)
        val row = draft.getValue("rules").jsonArray.single().jsonObject
        assertEquals(60, row.getValue("cooldown_s").jsonPrimitive.int)
        assertEquals("high", row.getValue("action").jsonObject.getValue("priority").jsonPrimitive.content)
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.5f)
    fun recipientOnlyCanCancelAcceptAndWithdraw() {
        editor = false
        camera = "synthetic_camera_along_the_western_footpath"
        open {
            ui.awaitContent(invite)
            ui.onNodeWithText(compare).assertDoesNotExist()
            render("narrow")
            tap(invite)
            tap("Cancel")
            assertTrue(changes.isEmpty())
            tap(invite)
            ui.onNodeWithText(accept).performScrollTo()
            render("invite")
            tap(accept)
            ui.awaitContent(app.getString(R.string.rules_consent_saved))
            assertTrue(opted)
            tap(invite)
            tap("Opt out of alerts")
            ui.awaitContent(app.getString(R.string.rules_consent_saved))
            assertFalse(opted)
            assertEquals(2, changes.size)
            assertTrue(changes.all { it["settings"] == JsonNull && "targets" !in it })
        }
    }

    @Test fun unsupportedTimerAndMissingCameraStayExamples() {
        policy = policy.replace("[]", """[{"camera":"porch","id":"person_1","zone":"path",
            "when":{"class":"person","dwell_s":3},"action":{"kind":"notify","priority":"high"}}]""")
        unsupported = """{"person_1":"dwell"}"""
        open {
            tap(compare)
            ui.awaitContent(confirm)
            ui.onNodeWithText("person_1 · Unsupported condition · path · Dwell 3 s").performScrollTo().assertIsDisplayed()
            tap("Away")
            ui.onNodeWithText("Proposed · person_1 · History (camera inputs unverified)").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText(app.getString(R.string.rules_draft_only)).performScrollTo().assertIsDisplayed()
            tap(back)
            unsupported = null
            tap(compare)
            ui.awaitContent(app.getString(R.string.rules_unchecked))
            assertTrue(changes.all { it.getValue("action").jsonPrimitive.content == "preview" })
        }
    }

    @Test fun unavailableInputsSaveOnlyADraft() {
        unsupported = null
        open {
            tap(compare)
            ui.awaitContent(app.getString(R.string.rules_unchecked))
            tap(confirm)
            ui.awaitContent(app.getString(R.string.rules_saved_draft))
            assertFalse(opted)
        }
    }

    @Test fun interruptedComparisonCannotSave() = open {
        ui.awaitContent(compare)
        offline = true
        tap(compare)
        ui.awaitContent(app.getString(R.string.vis_offline))
        ui.onNodeWithText(confirm).assertDoesNotExist()
        assertTrue(changes.isEmpty())
    }

    @Test fun revocationAfterPreviewStopsSave() = open {
        tap(compare)
        ui.awaitContent(confirm)
        revoked = true
        tap(confirm)
        ui.awaitContent(app.getString(R.string.rules_denied))
        ui.onNodeWithText(confirm).assertDoesNotExist()
        assertEquals(1, changes.size)
        render("denied")
    }

    @Test fun lostSaveReplyReadsBackWithoutRetry() = open {
        loseReply = true
        tap(invite)
        tap(accept)
        ui.awaitContent(app.getString(R.string.setup_unknown))
        tap("Refresh")
        ui.awaitContent(app.getString(R.string.rules_on))
        assertEquals(1, changes.size)
    }

    @Test fun conflictClearsDraft() = open {
        tap(compare)
        conflict = true
        tap(confirm)
        ui.awaitContent(app.getString(R.string.setup_conflict))
        ui.onNodeWithText(invite).assertDoesNotExist()
        assertEquals(2, changes.size)
        render("conflict")
    }

    @Test fun mismatchedCameraFailsClosed() {
        wrong = true
        open {
            ui.awaitContent(app.getString(R.string.vis_offline))
            ui.onNodeWithText(invite).assertDoesNotExist()
        }
    }

    @Test @Config(qualifiers = "en-rUS-w768dp-h1024dp-night-mdpi")
    fun backgroundRotationAndLockDiscardReview() {
        runBlocking { settings.setDynamicColor(true) }
        open {
            tap(compare)
            ui.awaitContent(confirm)
            render("large")
            moveToState(Lifecycle.State.STARTED)
            moveToState(Lifecycle.State.RESUMED)
            ui.awaitContent(invite)
            ui.onNodeWithText(confirm).assertDoesNotExist()
            tap(compare)
            ui.awaitContent(confirm)
            recreate()
            ui.awaitContent(invite)
            ui.onNodeWithText(confirm).assertDoesNotExist()
            lock.setKeyguardLocked(true)
            ui.mainClock.advanceTimeBy(650)
            ui.awaitContent(app.getString(R.string.setup_locked))
            assertEquals(2, changes.size)
        }
    }
}
