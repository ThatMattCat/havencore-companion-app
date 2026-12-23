package ai.havencore.companion

import ai.havencore.companion.net.TodayApi
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.theme.*
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.ui.graphics.luminance
import android.provider.Settings
import android.view.WindowManager
import android.app.KeyguardManager
import org.robolectric.Shadows.shadowOf
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import kotlinx.coroutines.runBlocking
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
class OperationsTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val settings get() = app.container.settings
    private val server = MockWebServer()
    private val url get() = server.url("/").toString().trimEnd('/')
    private val id = "c482f11a-605b-4e11-b5d0-06fc90728569"
    private val root = "/api/companion/pairing/operations"
    private val requests = ConcurrentLinkedQueue<RecordedRequest>()
    private val reads get() = requests.filter { it.path!!.startsWith(root) }
    private val gate = CountDownLatch(1)
    private val dateButton = "Daily counts by server date"
    private val days = listOf(4, 15, 6, 8, 21, 5, 12, 16, 0, 25, 18, 6, 10, 14)
        .mapIndexed { i, n -> """{"day":"2026-12-${(i + 7).toString().padStart(2, '0')}","turns":$n}""" }
    private val turn = """{"created_at":"2026-12-20T11:22:00Z","device_name":"Hall display","total_ms":1990,
        "llm_ms":1000,"tool_ms_total":225,"iterations":2,"cache_read_tokens":900,"cache_creation_tokens":100,
        "tool_calls":[{"name":"weather","ms":225}]}"""
    private val full = """{"summary":{"turns":89,"avg_total_ms":2170,"avg_llm_ms":1640,"p95_total_ms":4300,
        "cache_read_total":9000,"cache_create_total":1000,"cache_hit_rate":0.9,"per_day":[${days.joinToString()}]},
        "tools":[{"name":"weather","count":17,"avg_ms":182},{"name":"set_light","count":6,"avg_ms":104}],
        "turns":[$turn,${turn.replace("1990","2010")},${turn.replace("\"Hall display\"", "null")}]}"""
    private val longTool = "Check the current forecast and return the temperature, wind speed, humidity and " +
        "precipitation for a selected area. The forecast includes hourly and daily details for outdoor planning."
    @Volatile private var report = full
    @Volatile private var status = 200
    @Volatile private var hold = false

    @Before fun setup() {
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
                if (path.startsWith(root)) {
                    if (request.getHeader("Authorization") != "Bearer synthetic") return MockResponse().setResponseCode(401)
                    if (hold) gate.await(15, TimeUnit.SECONDS)
                    if (status != 200) return MockResponse().setResponseCode(status).setBody("private error")
                        .addHeader("Location", "$url/leak")
                }
                val body = when (path) {
                    "/api/status" -> """{"agent":{"healthy":true,"name":"Selene","sessions":{"active_sessions":3,"max_size":64}},
                        "database":{"connected":true},"llm":{"healthy":false,"reason":"timeout","error":"private"},
                        "mcp":{"connected_servers":["garden"],"tools_by_server":{"garden":1},
                        "configured_servers":["garden","lights","music"],"failed_servers":{"music":"private"},
                        "reconnecting_servers":["lights"],"disconnected_servers":{"lights":"private"}}}"""
                    "/api/tools" -> """{"tools_by_server":{"garden":[{"name":"weather","description":"$longTool",
                        "parameters":{"properties":{"area":{"type":"string"},"unit":{"default":"private"}},"required":["area"]}}],
                        "music":[{"name":"play_track"}]}}"""
                    "/api/stt/health", "/api/vision/health", "/api/comfy/health" -> """{"status":"ok"}"""
                    "$root/provider" -> """{"provider":"anthropic","model":"demo-model","since":"2026-12-17T15:00:00Z"}"""
                    "$root/metrics" -> report
                    else -> return MockResponse().setResponseCode(404)
                }
                return MockResponse().setBody(body)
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
        assertTrue(requests.none { it.path == "/leak" || it.path!!.startsWith("/api/metrics") ||
            it.path!!.startsWith("/api/system") || it.path!!.startsWith("/ws/logs") })
        assertTrue(reads.all { it.getHeader("Cache-Control") == "no-store" && it.method == "GET" })
        assertTrue(requests.none { !it.path!!.startsWith("/api/companion/pairing/") && it.getHeader("Authorization") != null })
    }

    private fun open(name: String = "Metrics", block: ActivityScenario<MainActivity>.() -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val more = (hasText("More") or hasContentDescription("More")) and isSelectable()
            ui.waitUntil(10_000) {
                shadowOf(android.os.Looper.getMainLooper()).idle()
                Snapshot.sendApplyNotifications()
                ui.onAllNodes(more).fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(reads.isEmpty())
            ui.onNode(more).assertHeightIsAtLeast(48.dp).performClick()
            ui.onNode(hasSetTextAction()).performTextReplacement(name.take(5))
            ui.onNodeWithText(name).performClick()
            scenario.block()
        }
    }
    private fun ActivityScenario<MainActivity>.render(name: String) {
        ui.waitForIdle()
        onActivity { renderScreen(name, it, "hc17") }
        Snapshot.sendApplyNotifications()
    }
    private fun scroll(text: String) {
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text))
        ui.onNodeWithText(text).performScrollTo().assertIsDisplayed()
    }
    private fun retry() = ui.onNodeWithText("Retry").performClick()
    private fun refresh() = ui.onNodeWithContentDescription("Refresh").performClick()

    @Test fun reportTextContrast() {
        for (scheme in listOf(HavenLightColors, HavenDarkColors, dynamicLightColorScheme(app), dynamicDarkColorScheme(app))) {
            with(scheme) {
                val pairs = listOf(onPrimary to primary, onSecondaryContainer to secondaryContainer,
                    onTertiaryContainer to tertiaryContainer, onSurface to surface, onSurfaceVariant to background,
                    primary to background, primary to surface, secondary to background, secondary to surface,
                    onAction to action, onPrimaryContainer to primaryContainer, secondary to surfaceContainerLow,
                    mint to surface, blue to surface, tertiary to surface, onErrorContainer to errorContainer)
                pairs.forEach { (ink, paper) ->
                    val a = ink.luminance()
                    val b = paper.luminance()
                    val ratio = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
                    assertTrue("$ink on $paper has contrast $ratio", ratio >= 4.5f)
                }
            }
        }
    }

    @Test fun systemAndCatalog() = open("System health") {
        ui.awaitContent("Chat provider")
        ui.onNodeWithText("anthropic\ndemo-model").assertExists()
        ui.onNodeWithText("Probe timed out").assertIsDisplayed()
        ui.onNodeWithText("Connected 1 · Unavailable 2").assertExists()
        ui.onNodeWithText("private", substring = true).assertDoesNotExist()
        render("system")
        ui.awaitContent("Online · Private jobs unavailable")
        ui.onNodeWithText("Ask about an image or clip").performScrollTo()
        render("services")
        ui.onNodeWithText("Tools").performScrollTo().performClick()
        ui.awaitContent("2 tools")
        ui.onNodeWithText("Reconnecting").assertExists()
        ui.onNodeWithText(longTool).performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Inputs for weather").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        ui.onNode(hasText("area") and hasText("Required")).assertExists()
        ui.onNode(hasText("unit") and hasText("Optional")).assertExists()
        ui.onNodeWithText("private", substring = true).assertDoesNotExist()
        render("tools")
        scroll("play_track")
        ui.onNodeWithText("Connection failed").assertExists()
        ui.onNode(hasSetTextAction()).performTextReplacement("ligh")
        ui.onNodeWithText("lights").assertExists()
        ui.onNodeWithText("No matches").assertDoesNotExist()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.awaitContent("Chat provider")
        ui.onNodeWithText("Metrics").performScrollTo().performClick()
        ui.awaitContent("Turns today")
        assertEquals(listOf("$root/provider","$root/provider","$root/metrics"), reads.map { it.path })
    }

    @Test fun householdActivityAndTurnDetails() = open {
        ui.awaitContent("Turns today")
        render("light")
        onActivity { assertTrue(it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) }
        ui.onNodeWithText("90.0%").assertExists()
        val daily = ui.onNodeWithText(dateButton)
        daily.assertHeightIsAtLeast(48.dp).assertHasClickAction().assert(hasStateDescription("Collapsed")).performClick()
        daily.assert(hasStateDescription("Expanded"))
        ui.onNode(hasText("2026-12-15") and hasText("0 turns")).performScrollTo()
        ui.onNodeWithText("0 turns").assertIsDisplayed()
        ui.onNodeWithText("2026-12-07").assertExists()
        render("days")
        daily.performScrollTo().performClick()
        scroll("By device")
        ui.onNodeWithText("17 calls · 182 ms average").assertExists()
        scroll("Recent turns")
        ui.onNodeWithText("Latest sample · 3 turns").assertExists()
        ui.onNodeWithText("2 turns · 2.00 s average", substring = true).assertExists()
        ui.onNodeWithText("1 turn · 1.99 s average", substring = true).assertExists()
        render("devices")
        ui.onAllNodes(hasText("Unattributed") and hasClickAction()).onFirst()
            .performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        scroll("Iterations")
        ui.onAllNodesWithText("225 ms").assertCountEquals(2)
        ui.onNodeWithText("900 read · 100 written").performScrollTo().assertIsDisplayed()
        render("turn")
        assertEquals(1, reads.size)
    }

    @Test fun deniedOfflineAndRetry() {
        status = 403
        open {
            ui.awaitContent(app.getString(R.string.ops_denied))
            render("denied")
            for (code in listOf(307, 404, 503, 401)) {
                status = code
                retry()
                ui.awaitContent(app.getString(when (code) {
                    401 -> R.string.room_revoked
                    404 -> R.string.ops_upgrade
                    else -> R.string.ops_offline
                }))
                ui.onNodeWithText("private error").assertDoesNotExist()
            }
            assertEquals(5, reads.size)
        }
    }

    @Test fun malformedDatesEmptyPartialAndRecovery() {
        report = full.replace("2026-12-10", "2026-12-11")
        open {
            ui.awaitContent(app.getString(R.string.ops_offline))
            report = """{"summary":null,"turns":[],"tools":[]}"""
            retry()
            ui.awaitContent("No turns recorded")
            ui.onNodeWithText("No tool calls in the last 7 days").assertExists()
            ui.onNodeWithText("Turns today").assertDoesNotExist()
            render("partial")
            report = full.replace(":0.9,",":null,").replace("9000,", "0,").replace("1000,", "0,")
            refresh()
            ui.awaitContent("No cache data")
            report = full.replace(":0.9,",":0.0,").replace("9000,", "0,")
            refresh()
            ui.awaitContent("0.0%")
        }
    }

    @Test fun loadingAndWallSwitchCancel() {
        hold = true
        open {
            ui.onNode(hasProgressBarRangeInfo(androidx.compose.ui.semantics.ProgressBarRangeInfo.Indeterminate)).assertExists()
            ui.waitUntil(5000) { reads.isNotEmpty() }
            ui.onNodeWithText("Loading household metrics…").assertIsDisplayed()
            render("loading")
            runBlocking { settings.setWallDisplayEnabled(true) }
            ui.awaitContent("Conversations")
            gate.countDown()
            ui.waitForIdle()
            ui.onNodeWithText("Turns today").assertDoesNotExist()
            assertEquals(1, reads.size)
        }
    }

    @Test fun backgroundRechecksAndErasesReport() = open {
        ui.awaitContent("Turns today")
        status = 403
        moveToState(Lifecycle.State.CREATED)
        moveToState(Lifecycle.State.RESUMED)
        ui.awaitContent(app.getString(R.string.ops_denied))
        ui.onNodeWithText("Turns today").assertDoesNotExist()
        status = 200
        retry()
        ui.awaitContent("Turns today")
        ui.mainClock.advanceTimeBy(121_000)
        ui.awaitContent(app.getString(R.string.ops_expired))
        ui.onNodeWithText("Turns today").assertDoesNotExist()
    }

    @Test fun fullSampleWithMotionDisabled() {
        val key = Settings.Global.ANIMATOR_DURATION_SCALE
        val previous = Settings.Global.getFloat(app.contentResolver, key, 1f)
        try {
            Settings.Global.putFloat(app.contentResolver, key, 0f)
            assertFalse(android.animation.ValueAnimator.areAnimatorsEnabled())
            val calls = (1..10).map { """{"name":"tool_$it","count":$it,"avg_ms":180}""" }.reversed()
            val entries = (1..50).map { turn.replace("Hall display", "Landing") }
            report = full.substringBefore("\"tools\"") +
                """"tools":[${calls.joinToString()}],"turns":[${entries.joinToString()}]}"""
            open {
                ui.awaitContent("Turns today")
                scroll("tool_1")
                scroll("Latest sample · 50 turns")
                ui.onNode(hasScrollToIndexAction()).performScrollToIndex(52)
                ui.onAllNodes(hasText("Landing") and hasClickAction()).onLast().performScrollTo().performClick()
                scroll("Iterations")
                assertEquals(1, reads.size)
            }
        } finally {
            Settings.Global.putFloat(app.contentResolver, key, previous)
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.5f)
    fun narrowHealthAndLongToolDescription() = open("System health") {
        ui.awaitContent("Chat provider")
        render("narrow-system")
        ui.onNodeWithText("Tools").performScrollTo().performClick()
        ui.awaitContent("2 tools")
        ui.onNode(hasSetTextAction()).performTextReplacement("forecast")
        scroll(longTool)
        ui.onNodeWithText("Inputs for weather").performScrollTo().performClick()
        scroll("unit")
        render("narrow-tools")
    }

    @Test fun lockedAndMismatchedOrigin() {
        val lock = shadowOf(app.getSystemService(KeyguardManager::class.java))
        lock.setIsDeviceLocked(true)
        try {
            open {
                ui.awaitContent(app.getString(R.string.ops_locked))
                assertTrue(reads.isEmpty())
            }
        } finally {
            lock.setIsDeviceLocked(false)
        }
        runBlocking { settings.update("http://localhost:1", "Other") }
        open {
            ui.awaitContent(app.getString(R.string.ops_pair))
            assertTrue(reads.isEmpty())
        }
    }

    @Test @Config(qualifiers = "+night")
    fun nightAndRotation() = open {
        ui.awaitContent("Turns today")
        render("night")
        status = 401
        recreate()
        ui.awaitContent(app.getString(R.string.room_revoked))
        ui.onNodeWithText("Turns today").assertDoesNotExist()
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.3f)
    fun narrow() = open {
        ui.awaitContent("Turns today")
        render("narrow")
        ui.onNodeWithText(dateButton).performScrollTo().performClick()
        ui.onNodeWithText("2026-12-07").performScrollTo().assertIsDisplayed()
        render("narrow-dates")
    }

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun dynamic() {
        runBlocking { settings.setDynamicColor(true) }
        open {
            ui.awaitContent("Turns today")
            render("dynamic")
            scroll("By device")
            render("dynamic-tools")
        }
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun tablet() = open {
        ui.awaitContent("Turns today")
        render("tablet")
    }
}
