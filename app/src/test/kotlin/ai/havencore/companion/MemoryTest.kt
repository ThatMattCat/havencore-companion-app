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
class MemoryTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val settings get() = app.container.settings
    private val server = MockWebServer()
    private val url get() = server.url("/").toString().trimEnd('/')
    private val id = "c482f11a-605b-4e11-b5d0-06fc90728569"
    private val path = "/api/companion/pairing/memory"
    private val requests = ConcurrentLinkedQueue<RecordedRequest>()
    private val changes get() = requests.filter { it.path == "$path/change" }
    private val gate = CountDownLatch(1)
    private val revision = "a".repeat(64)
    private val suggestion = "The reading nook gets the most sunlight in the morning."
    private val fact = "Water the seedlings before lunch."
    private val episode = "The first seeds sprouted."
    private val summary = "New shoots appeared this week."
    private val stamp = "2026-12-19T11:45:00Z"
    @Volatile private var manageable = true
    @Volatile private var partial = false
    @Volatile private var failure = 0
    @Volatile private var delayed = ""
    @Volatile private var changed = ""
    @Volatile private var wrong = false
    @Volatile private var updated = fact

    private fun RecordedRequest.json() = Json.parseToJsonElement(body.clone().readUtf8()).jsonObject
    private fun row(text: String, tier: String, pending: Boolean = false, key: String = id, score: String = "null") =
        """{"id":"$key","revision":"${when (changed) { "" -> revision; "demote" -> "c".repeat(64); else -> "b".repeat(64) }}","text":"$text","tier":"$tier",
            "importance":3,"pending":$pending,"timestamp":"$stamp","proposed_at":"$stamp","score":$score,
            "rationale":"The same pattern came up in three morning notes.","has_sources":${tier == "L3"}}"""

    private fun respond(request: RecordedRequest): String {
        if (request.path == "$path/count") return """{"pending":${if (changed.isEmpty()) 1 else 0}}"""
        val body = request.json()
        val section = body["section"]?.jsonPrimitive?.content
        if (section == delayed || (delayed == "write" && request.path == "$path/change"))
            gate.await(15, TimeUnit.SECONDS)
        if (request.path == "$path/sources") return """{"id":"$id","revision":"$revision","missing":1,"sources":[
            {"text":"Morning light reached the chair.","archived":true,"timestamp":"$stamp"},
            {"text":"The room was shaded by noon.","archived":false,"timestamp":"$stamp"}]}"""
        if (request.path == "$path/change") {
            changed = body.getValue("action").jsonPrimitive.content
            val key = if (wrong) "other" else body.getValue("id").jsonPrimitive.content
            if (changed == "delete") return """{"action":"delete","id":"$key","deleted":true}"""
            updated = body["text"]?.jsonPrimitive?.content ?: suggestion
            val tier = if (changed == "demote" || changed == "reject") "L3" else "L4"
            return """{"action":"$changed","id":"$key","entry":${row(updated, tier, key = key)}}"""
        }
        val entries = when (section) {
            "proposals" -> if (changed.isEmpty()) row(suggestion, "L3", true) else ""
            "L4" -> if (changed == "demote") "" else row(updated, "L4")
            "L3" -> if (changed == "delete") "" else row(summary, "L3")
            "L2" -> row(if ("cursor" in body) "The next page" else episode, "L2")
            "search" -> row(summary, "L3", score = "0.873")
            else -> ""
        }
        val more = if (section == "L2" && "cursor" !in body) """"next":"$id",""" else ""
        val stats = if (partial) "null" else """{"l2_count":26,"l3_count":${if (changed == "delete") 0 else 8},"l4_count":${if (changed == "demote") 0 else 3},
            "pending_proposals":${if (changed.isEmpty()) 1 else 0},"l4_est_tokens":85}"""
        return """{$more"manage":$manageable,"stats":$stats,"entries":[$entries],
            "phase":{"phase":"learning","since":"$stamp"},
            "runs":[{"status":"ok","triggered_at":"$stamp","summary":"Combined two episodes."}]}"""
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
                if (!request.path!!.startsWith(path)) return MockResponse().setResponseCode(404)
                if (request.getHeader("Authorization") != "Bearer synthetic") return MockResponse().setResponseCode(401)
                if (failure != 0) return MockResponse().setResponseCode(failure).setBody("private error")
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
        assertTrue(requests.none { !it.path!!.startsWith(path) &&
            it.path != "/api/companion/pairing/automations" && it.getHeader("Authorization") != null })
        assertTrue(requests.none { it.path == "/leak" || it.path!!.startsWith("/api/memory/") })
    }

    private fun tap(text: String) = ui.onAllNodesWithText(text).onLast().performClick()
    private fun icon(text: String) = ui.onNodeWithContentDescription(text).performClick()
    private fun await(text: String) = ui.awaitContent(text)
    private fun type(value: String) = ui.onAllNodes(hasSetTextAction()).onLast().performTextReplacement(value)
    private fun layer(name: String) {
        tap("Browse layers")
        await("Memory layers")
        tap(name)
    }
    private fun ActivityScenario<MainActivity>.render(name: String) {
        ui.waitForIdle()
        onActivity { renderScreen(name, it, "hc14") }
        Snapshot.sendApplyNotifications()
    }
    private fun sheet(name: String, title: String) {
        val root = ui.onAllNodesWithText(title).onLast().fetchSemanticsNode().root as androidx.compose.ui.platform.ViewRootForTest
        ui.runOnIdle { renderView(name, root.view, "hc14") }
    }

    private fun open(block: ActivityScenario<MainActivity>.() -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            await("More")
            ui.onNode(hasText("More") and isSelectable()).performClick()
            type("memory")
            tap("Memory")
            await(suggestion)
            scenario.block()
        }
    }

    @Test fun homeCountSourcesReviewCancelAndApprove() {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Suggested memories")
            assertTrue(requests.none { r -> r.path == path })
            tap("Suggested memories")
            await(suggestion)
            it.onActivity { activity ->
                assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            }
            it.render("suggestions")
            tap(suggestion)
            await("View sources")
            tap("View sources")
            await("Morning light reached the chair.")
            await("The room was shaded by noon.")
            await("Unavailable sources · 1")
            ui.onNodeWithText("Archived episode", substring = true).assertExists()
            ui.onNodeWithText("Original episode", substring = true).assertExists()
            sheet("sources", "Unavailable sources · 1")
            tap("Hide sources")
            tap("Keep as summary")
            await("Confirm change")
            tap("Cancel")
            await("Keep in context")
            assertTrue(changes.isEmpty())
            tap("Keep in context")
            await("Confirm change")
            sheet("approve", "Confirm change")
            delayed = "write"
            tap("Keep in context")
            await("Checking your change…")
            it.render("pending")
            it.recreate()
            await("Checking your change…")
            gate.countDown()
            await("Summary moved to persistent memory.")
            await("No suggestions to review")
            assertEquals("approve", changed)
            assertEquals(revision, changes.single().json().getValue("revision").jsonPrimitive.content)
            icon("Back")
            await("Today")
            it.onActivity { activity ->
                assertEquals(0, activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    @Test @Config(qualifiers = "+night")
    fun draftRotationEditAndDemotion() = open {
        render("dark")
        tap("Browse layers")
        await("Memory layers")
        sheet("layers", "Memory layers")
        tap("Persistent")
        await(fact)
        render("persistent")
        tap(fact)
        tap("Edit fact")
        val draft = "Water the seedlings at sunrise."
        type(draft)
        recreate()
        await(draft)
        sheet("edit", "Review change")
        tap("Review change")
        await("Save fact")
        assertTrue(changes.isEmpty())
        sheet("preview", "Save fact")
        tap("Save fact")
        await("Persistent fact updated.")
        await(draft)
        assertEquals("edit", changed)
        tap(draft)
        tap("Move to summaries")
        await("Confirm change")
        tap("Move to summaries")
        await("Fact moved to summaries.")
        assertEquals("demote", changed)
        assertEquals(2, changes.size)
    }

    @Test fun searchFiltersAndLateResponse() = open {
        type("shoots")
        tap("Episodes")
        tap("Persistent")
        tap("Summaries")
        assertTrue(requests.none { it.path == path && "q" in it.json() })
        tap("Search")
        await(summary)
        render("search")
        val search = requests.last { it.path == path }.json()
        assertEquals("""["L3"]""", search.getValue("tiers").toString())
        assertEquals("shoots", search.getValue("q").jsonPrimitive.content)
        tap(summary)
        tap("View sources")
        await("The room was shaded by noon.")
        icon("Close")
        delayed = "search"
        type("private")
        tap("Search")
        await(app.getString(R.string.home_loading))
        ui.waitUntil(5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            requests.any { it.path == path && "private" in it.json().toString() }
        }
        icon("Clear search")
        await(suggestion)
        gate.countDown()
        ui.onNodeWithText(summary).assertDoesNotExist()
        assertTrue(requests.none { "private" in it.path!! })
    }

    @Test fun staleSummaryDeleteAndNoReplay() = open {
        layer("Summaries")
        await(summary)
        tap(summary)
        tap("Delete permanently")
        await(app.getString(R.string.memory_delete_summary))
        sheet("delete", "Confirm change")
        tap("Cancel")
        icon("Close")
        assertTrue(changes.isEmpty())
        for (status in listOf(409, 503, 0)) {
            failure = status
            tap(summary)
            tap("Delete permanently")
            await("Confirm change")
            tap("Delete permanently")
            if (status == 0) break
            await(app.getString(if (status == 409) R.string.memory_stale else R.string.memory_uncertain))
            ui.onNodeWithText(summary).assertDoesNotExist()
            render("failure-$status")
            failure = 0
            tap("Refresh")
            await(summary)
        }
        await("Memory deleted.")
        await("No memories in this layer")
        assertEquals(3, changes.size)
        render("empty")
    }

    @Test fun readOnlyDenialAndRevocation() {
        manageable = false
        open {
            await("Read only")
            tap(suggestion)
            ui.onNodeWithText("Keep in context").assertDoesNotExist()
            failure = 403
            tap("View sources")
            await(app.getString(R.string.memory_denied))
            ui.onNodeWithText(suggestion).assertDoesNotExist()
            render("denied")
            failure = 401
            tap("Retry")
            await(app.getString(R.string.room_revoked))
            assertTrue(changes.isEmpty())
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.3f)
    fun narrowAndMissingStats() {
        partial = true
        open {
            render("narrow")
            tap(suggestion)
            sheet("large-review", "View sources")
            icon("Close")
            type("seedlings")
            render("large-search")
        }
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun pagingAndActivity() = open {
        render("tablet")
        layer("Episodes")
        await(episode)
        tap("Next")
        await("The next page")
        layer("Summaries")
        await(summary)
        layer("Episodes")
        await("The next page")
        tap("Previous")
        await(episode)
        layer("Activity")
        await("Combined two episodes.")
        render("activity")
    }

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun recoverAndCheckReceipt() {
        runBlocking { settings.setDynamicColor(true) }
        open {
            render("dynamic")
            failure = 302
            icon("Refresh")
            await(app.getString(R.string.memory_failed))
            render("offline")
            failure = 0
            tap("Refresh")
            await(suggestion)
            wrong = true
            tap(suggestion)
            tap("Keep as summary")
            await("Confirm change")
            tap("Keep as summary")
            await(app.getString(R.string.memory_uncertain))
            assertEquals(1, changes.size)
        }
    }

    @Test fun addingRequiresNonblankTextAndReview() = open {
        layer("Persistent")
        await("Add fact")
        tap("Add fact")
        type("  ")
        ui.onNodeWithText("Review change").assertIsNotEnabled()
        val draft = "Seed trays go in the greenhouse."
        type(draft)
        tap("Review change")
        await("Save fact")
        tap("Cancel")
        await("Review change")
        assertTrue(changes.isEmpty())
        tap("Review change")
        tap("Save fact")
        await("Fact added to persistent memory.")
        assertEquals(draft, changes.single().json().getValue("text").jsonPrimitive.content)
        assertNotEquals(id, changes.single().json().getValue("id").jsonPrimitive.content)
    }

    @Test fun resumeRechecksAccessBeforeRestoringConfirmation() = open {
        tap(suggestion)
        tap("Keep in context")
        await("Confirm change")
        moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        failure = 403
        moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        await(app.getString(R.string.memory_denied))
        ui.onNodeWithText("Confirm change").assertDoesNotExist()
        ui.onNodeWithText(suggestion).assertDoesNotExist()
        assertTrue(changes.isEmpty())
    }

    @Test fun differentServerCannotUsePairingOrReadOldProposals() {
        runBlocking { settings.update("http://localhost:1", "Other") }
        ActivityScenario.launch(MainActivity::class.java).use {
            await("More")
            ui.onNode(hasText("More") and isSelectable()).performClick()
            type("memory")
            tap("Memory")
            await(app.getString(R.string.memory_origin))
            ui.onNodeWithText(suggestion).assertDoesNotExist()
            assertTrue(requests.none { r -> r.path!!.startsWith(path) })
        }
    }

    @Test fun pairedWallNeverFetchesMemories() {
        runBlocking { settings.setWallDisplayEnabled(true) }
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Conversations")
            assertTrue(requests.none { r -> r.path!!.startsWith(path) })
        }
    }
}
