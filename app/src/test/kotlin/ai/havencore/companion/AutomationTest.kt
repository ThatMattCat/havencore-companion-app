package ai.havencore.companion

import ai.havencore.companion.net.TodayApi
import ai.havencore.companion.pairing.*
import android.view.WindowManager
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h840dp-mdpi")
class AutomationTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val settings get() = app.container.settings
    private val server = MockWebServer()
    private val url get() = server.url("/").toString().trimEnd('/')
    private val id = "c482f11a-605b-4e11-b5d0-06fc90728569"
    private val path = "/api/companion/pairing/automations"
    private val requests = ConcurrentLinkedQueue<RecordedRequest>()
    private val gate = CountDownLatch(1)
    private val review = "$path/runs/$id/review"
    private val decide = "$path/runs/$id/decide"
    private val tasks = "/api/companion/pairing/reminders"
    private val writes get() = requests.filter { it.path in listOf(decide, "$path/change", "$tasks/$id") }
    private val proof = "62c315a9-4a2e-4e23-bbe1-4848d7565aa1"
    private val title = "Close the studio for the night"
    private val routine = "Morning briefing"
    private val now = "2026-12-20T19:30:00Z"
    private val next = "2026-12-21T09:00:00Z"
    @Volatile private var state = "awaiting_confirmation"
    @Volatile private var held = false
    @Volatile private var denied = false
    @Volatile private var failure = 0
    @Volatile private var disabled = false
    @Volatile private var expired = false
    @Volatile private var readOnly = false
    @Volatile private var done = false
    @Volatile private var wrongTarget = false
    @Volatile private var edited = false

    private fun RecordedRequest.json() = Json.parseToJsonElement(body.clone().readUtf8()).jsonObject
    private fun row() = """{"id":"$id","kind":"briefing","name":"${if (edited) "At sunrise" else routine}","enabled":${!disabled},
        "schedule_cron":"0 9 * * *","next_fire_at":"$next","autonomy_level":"observe",
        "revision":"${if (disabled || edited) 2 else 1}","actions":${if (readOnly) "[]" else """["edit","run","disable","delete"]"""}}"""
    private fun run(): String {
        val pending = state == "awaiting_confirmation"
        val outcome = if (pending) "pending" else if (state == "ok") "executed" else "skipped_denied"
        val response = if (pending) "null" else if (state == "ok") "\"approved\"" else "\"denied\""
        return """{"id":"$id","kind":"act","status":"$state","summary":"$title","trigger_source":"cron",
            "triggered_at":"$now","decision_deadline":"2026-12-20T19:35:00Z","confirmation_response":$response,"action_audit":[{"tool":"ha_control_light",
            "args":{"entity_id":"light.studio","state":"off"},"rationale":"No motion for 30 minutes.",
            "outcome":"$outcome","result":${if (state == "ok") "\"Studio light off\"" else "null"}}]}"""
    }

    private fun respond(request: RecordedRequest): String {
        val pending = state == "awaiting_confirmation"
        return when (request.path) {
            path -> """{"status":{"running":true,"paused":false,"timezone":"UTC","rate_limit_per_hour":30,
                "runs_last_hour":4,"deferred_runs_pending":2,"mqtt_connected":true},"revision":"01",
                "manage":${!readOnly},"admin":${!readOnly},"reminders":true,"events":{"mqtt":2,"cron":4},
                "items":[${row()},{"id":"$proof","name":"Landing motion after sunset","kind":"watch",
                "trigger":"mqtt","enabled":false,"revision":"2"}],
                "awaiting":[${if (pending) run() else ""}],"recent":[]}"""
            review -> {
                if (!pending) return """{"run":${run()}}"""
                if (readOnly) return """{"run":${run()},"blocked":"grant"}"""
                return """{"run":${run()},"server_time":"$now","deadline":"2026-12-20T19:35:00Z","proof":"$proof",
                    "expires_at":"${if (expired) now else "2026-12-20T19:31:30Z"}",
                    "evidence":{"light.studio":{"state":"on","updated":"2026-12-20T19:01:00Z"}}}"""
            }
            decide -> {
                state = if (request.json().getValue("approved").jsonPrimitive.boolean) "ok" else "confirmation_denied"
                val result = if (wrongTarget) run().replace("light.studio", "light.hall") else run()
                """{"run":$result}"""
            }
            "$path/forecast" -> """{"next_fire_at":"$next"}"""
            "$path/change" -> {
                val change = request.json()
                val action = change.getValue("action").jsonPrimitive.content
                if (action == "disable") disabled = true
                if (action == "edit") edited = true
                if (action == "create") {
                    val key = change.getValue("id").jsonPrimitive.content
                    return """{"action":"create","id":"$key","item":{"id":"$key","kind":"reminder",
                        "enabled":true,"revision":"2","schedule_cron":"0 9 * * *","next_fire_at":"$next",
                        "config":{"one_shot":true}}}"""
                }
                """{"action":"$action","id":"$id","item":${row()}}"""
            }
            tasks -> """{"tasks":[{"task_id":"$id","delivery_id":"$proof","created_at":"$now","body":"",
                "state":"${if (done) "done" else "posted"}","title":"${if (done) "" else "Water the basil"}"}]}"""
            "$tasks/$id" -> {
                done = true
                """{"task_id":"$id","delivery_id":"$proof","state":"done"}"""
            }
            else -> if (request.path == "$path/runs") """{"runs":[${run()}]}""" else """{"runs":[]}"""
        }
    }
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
                if (!request.path!!.startsWith(path) && !request.path!!.startsWith(tasks)) return MockResponse().setResponseCode(404)
                if (request.getHeader("Authorization") != "Bearer synthetic") return MockResponse().setResponseCode(401)
                if (held && request.path == decide) gate.await(15, TimeUnit.SECONDS)
                val status = if (denied) 403 else if (request.path == path) 0 else failure
                if (status != 0) return MockResponse().setResponseCode(status).setBody("private error")
                    .addHeader("Retry-After", "0").addHeader("Location", "$url/leak")
                return MockResponse().setBody(respond(request))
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
        assertTrue(requests.none { it.path == "/leak" || it.path!!.startsWith("/api/autonomy") })
        assertTrue(requests.none { !it.path!!.startsWith("/api/companion/pairing/") && it.getHeader("Authorization") != null })
        assertTrue(requests.none { it.path!!.contains(proof) })
    }

    private fun tap(text: String) = ui.onAllNodesWithText(text).onLast().performClick()
    private fun await(text: String) = ui.awaitContent(text)
    private fun ActivityScenario<MainActivity>.render(name: String) {
        ui.waitForIdle()
        onActivity { renderScreen(name, it, "hc15") }
        Snapshot.sendApplyNotifications()
    }
    private fun sheet(name: String, title: String) {
        val root = ui.onAllNodesWithText(title).onLast().fetchSemanticsNode().root as androidx.compose.ui.platform.ViewRootForTest
        ui.runOnIdle { renderView(name, root.view, "hc15") }
    }

    private fun open(block: ActivityScenario<MainActivity>.() -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            await("More")
            ui.onNode(hasText("More") and isSelectable()).performClick()
            ui.onNode(hasSetTextAction()).performTextReplacement("autonomy")
            tap("Routines")
            await("Review run")
            scenario.block()
        }
    }

    @Test fun homeReviewCancelAndApproveOnce() {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Review run")
            tap("Review run")
            await("Approve once")
            sheet("review", "Approve once")
            tap("Approve once")
            await("Run these steps once?")
            tap("Cancel")
            assertTrue(writes.isEmpty())
            tap("Approve once")
            await("Run these steps once?")
            sheet("confirm", "Run these steps once?")
            held = true
            tap("Approve once")
            await("Checking the outcome…")
            it.recreate()
            await("Checking the outcome…")
            gate.countDown()
            await("Studio light off")
            sheet("receipt", "Studio light off")
            assertEquals(proof, writes.single().json().getValue("proof").jsonPrimitive.content)
            ui.onNodeWithText("Approve once").assertDoesNotExist()
            tap("Close")
            await("Today")
        }
    }

    @Test @Config(qualifiers = "+night")
    fun declineAndInspectAgenda() = open {
        render("dark")
        onActivity { assertTrue(it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) }
        tap("Review run")
        await("Decline")
        sheet("night-review", "Decline")
        tap("Decline")
        await("Decline this run?")
        tap("Decline")
        await("Declined")
        assertFalse(writes.single().json().getValue("approved").jsonPrimitive.boolean)
        tap("Close")
        tap(routine)
        await("Disable")
        sheet("schedule", "Disable")
        tap("Disable")
        await("Confirm change")
        tap("Disable")
        await("Schedule updated.")
        assertEquals("1", writes.last().json().getValue("revision").jsonPrimitive.content)
        await("Enabled · 0 of 2")
    }

    @Test fun previewAndCreatePrivateReminder() = open {
        render("light")
        tap("New reminder")
        await("Preview schedule")
        ui.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("Check the seedlings")
        recreate()
        await("Check the seedlings")
        sheet("editor", "Preview schedule")
        tap("Preview schedule")
        await("Confirm change")
        sheet("preview", "Confirm change")
        tap("Cancel")
        assertTrue(writes.isEmpty())
        tap("Preview schedule")
        await("Confirm change")
        tap("Save schedule")
        await("Schedule updated.")
        val post = writes.single().json()
        assertEquals(next, post.getValue("next_fire_at").jsonPrimitive.content)
        assertTrue(post.getValue("one_shot").jsonPrimitive.boolean)
    }

    @Test fun competingAnswerNeedsFreshRead() = open {
        tap("Review run")
        await("Decline")
        tap("Decline")
        await("Decline this run?")
        failure = 409
        tap("Decline")
        await(app.getString(R.string.auto_stale))
        this@AutomationTest.state = "ok"
        failure = 0
        tap("Refresh")
        await("Studio light off")
        assertEquals(1, writes.size)
    }

    @Test fun uncertainRunNeverReplays() = open {
        tap(routine)
        tap("Run now")
        await("Confirm change")
        failure = 503
        tap("Run now")
        await(app.getString(R.string.auto_uncertain))
        render("uncertain")
        tap("Refresh")
        tap("Activity")
        failure = 0
        await("Filter activity")
        assertEquals(1, writes.size)
    }

    @Test fun expiredOrReadOnlyCannotApprove() {
        expired = true
        open {
            tap("Review run")
            await(app.getString(R.string.auto_check))
            ui.onNodeWithText("Approve once").assertDoesNotExist()
            readOnly = true
            tap("Refresh")
            await(app.getString(R.string.auto_decision_grant))
            ui.onNodeWithText("Decline").assertDoesNotExist()
            assertTrue(writes.isEmpty())
        }
    }

    @Test fun recheckAccessAfterPause() = open {
        tap("Review run")
        await("Approve once")
        tap("Approve once")
        await("Run these steps once?")
        moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        denied = true
        moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        await(app.getString(R.string.auto_denied))
        ui.onNodeWithText("Approve once").assertDoesNotExist()
        assertTrue(writes.isEmpty())
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.3f)
    fun narrowScheduleAndReview() = open {
        render("narrow")
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(routine))
        ui.onNodeWithText(routine).assertIsDisplayed()
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        tap("Review run")
        await("Approve once")
        ui.onNodeWithText("Approve once").performScrollTo().assertIsDisplayed()
        sheet("large-text", "Approve once")
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun tabletActivityAndEngine() = open {
        render("tablet")
        tap("Activity")
        await(title)
        render("activity")
        tap("Filter activity")
        tap("Warmup")
        await(app.getString(R.string.auto_none))
        assertTrue(requests.any { it.path == "$path/runs?kind=warmup" })
        tap("Clear filters")
        await(title)
        tap("Engine")
        await("Hourly limit")
        render("engine")
        tap("Pause automations")
        await("Confirm change")
        tap("Cancel")
        assertTrue(writes.isEmpty())
    }

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun dynamicTasks() {
        runBlocking { settings.setDynamicColor(true) }
        open {
            render("dynamic")
            tap("Tasks")
            await("Water the basil")
            tap("Water the basil")
            await("Snooze 10 min")
            sheet("task", "Snooze 10 min")
            tap("Done")
            await("Completed reminder")
            assertEquals("done", writes.single().json().getValue("action").jsonPrimitive.content)
        }
    }

    @Test fun editKeepsOriginalRevisionAndInspectsNextFire() = open {
        tap(routine)
        tap("Edit schedule")
        await("Preview schedule")
        ui.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("At sunrise")
        tap("Preview schedule")
        await("Confirm change")
        tap("Save schedule")
        await("Schedule updated.")
        await("At sunrise")
        val body = writes.single().json()
        assertEquals("1", body.getValue("revision").jsonPrimitive.content)
        assertEquals(next, body.getValue("next_fire_at").jsonPrimitive.content)
        assertFalse("config" in body)
    }

    @Test fun mismatchedReceiptIsNotSuccess() = open {
        tap("Review run")
        await("Approve once")
        tap("Approve once")
        await("Run these steps once?")
        wrongTarget = true
        tap("Approve once")
        await(app.getString(R.string.auto_uncertain))
        ui.onNodeWithText("Studio light off").assertDoesNotExist()
        assertEquals(1, writes.size)
    }

    @Test fun noRedirectOrFallback() = open {
        failure = 307
        tap("Review run")
        await(app.getString(R.string.auto_offline))
        ui.onNodeWithText("Approve once").assertDoesNotExist()
        assertTrue(writes.isEmpty())
    }

    @Test fun wallDoesNotFetchSchedulesOrPlans() {
        runBlocking { settings.setWallDisplayEnabled(true) }
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Conversations")
            assertTrue(requests.none { r -> r.path!!.startsWith(path) })
        }
    }
}
