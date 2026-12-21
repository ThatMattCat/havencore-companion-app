package ai.havencore.companion.ui.today

import ai.havencore.companion.net.TodayApi
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue

class TodayFeedTest {
    private val server = "https://example.invalid/haven/"
    private val requests = ConcurrentLinkedQueue<String>()
    private val empty = mapOf(
        "autonomy/status" to """{"running":true,"paused":false,"timezone":"UTC"}""",
        "autonomy/items" to """{"items":[]}""",
        "autonomy/runs/awaiting" to """{"runs":[]}""",
        "autonomy/runs" to """{"runs":[]}""",
        "memory/l4/proposals" to """{"proposals":[]}""",
    )

    private fun load(responses: Map<String, String>, url: String = server): TodayFeed = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val path = request.url.encodedPath.removePrefix("/haven/api/")
            requests.add("${request.method} $path")
            val json = responses[path]
            if (json == "offline") throw IOException("server unavailable")
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(if (json == null) 503 else 200)
                .message("fixture")
                .body((json ?: "").toResponseBody())
                .build()
        }.build()
        TodayFeed(TodayApi(client).load(url), url)
    }

    @Test
    fun emptyIsDifferentFromUnavailableAndLoadsAreReadOnly() {
        val feed = load(empty)
        assertTrue(feed.empty)
        assertFalse(feed.snapshot.unavailable)
        assertEquals(5, requests.size)
        assertEquals(empty.keys.map { "GET $it" }.toSet(), requests.toSet())
        assertTrue(load(emptyMap()).snapshot.unavailable)
        assertTrue(load(empty, "not a url").snapshot.unavailable)
    }

    @Test
    fun partialFailurePreservesAgendaAndUsesRecentPendingAsFallback() {
        val feed = load(empty + mapOf(
            "autonomy/status" to "offline",
            "autonomy/runs/awaiting" to """{"wrong_field":[]}""",
            "autonomy/runs" to """{"runs":[{"id":"decide","kind":"act","status":"awaiting_confirmation"}]}""",
            "autonomy/items" to """{"items":[
                {"id":"a","enabled":true,"kind":"reminder","name":"Later","next_fire_at":"2026-12-21T11:00:00Z"},
                {"id":"b","enabled":true,"kind":"watch","next_fire_at":null},
                {"id":"c","enabled":false,"kind":"routine","next_fire_at":"2026-12-21T09:00:00Z"},
                {"id":"d","enabled":true,"kind":"warmup","next_fire_at":"2026-12-21T09:00:00Z"},
                {"id":"e","enabled":true,"kind":"briefing","next_fire_at":"2026-12-21T12:00:00+02:00"},
                {"id":"f","enabled":true,"kind":"routine","next_fire_at":"bad timestamp"}
            ]}""",
        ))
        assertNull(feed.snapshot.status)
        assertNull(feed.snapshot.awaiting)
        assertEquals(listOf("e", "a"), feed.upcoming.map { it.item.id })
        assertEquals("decide", feed.pending.single().id)
        assertTrue(feed.recent.isEmpty())
    }

    @Test
    fun decisionEstimateUsesMatchingItemOrStaysUnknown() {
        val feed = load(empty + mapOf(
            "autonomy/items" to """{"items":[
                {"id":"a","kind":"act","enabled":true,"config":{"confirmation_timeout_sec":600}},
                {"id":"b","kind":"act","enabled":true,"config":{}}
            ]}""",
            "autonomy/runs/awaiting" to """{"runs":[
                {"id":"run","kind":"act","status":"awaiting_confirmation",
                 "agenda_item_id":"a","triggered_at":"2026-12-20T19:00:00Z"}
            ]}""",
        ))
        val run = feed.pending.single()
        assertEquals("2026-12-20T19:10:00Z", feed.deadline(run).toString())
        assertEquals("2026-12-20T19:05:00Z", feed.deadline(run.copy(itemId = "b")).toString())
        assertNull(feed.deadline(run.copy(itemId = "missing")))
        assertNull(feed.deadline(run.copy(triggeredAt = null)))
    }

    @Test
    fun pendingDecisionsDoNotDuplicateOrResurrectCompletedRuns() {
        val feed = load(empty + mapOf(
            "autonomy/runs/awaiting" to """{"runs":[
                {"id":"done","kind":"act","status":"awaiting_confirmation"},
                {"id":"wait","kind":"act","status":"awaiting_confirmation",
                 "action_audit":[{"tool":"ha_control_light","args":{"brightness":42},"outcome":"pending"}]}
            ]}""",
            "autonomy/runs" to """{"runs":[
                {"id":"done","kind":"act","summary":null,"status":"ok","action_audit":null},
                {"id":"wait","kind":"act","status":"awaiting_confirmation"},
                {"id":"warm","kind":"warmup","status":"ok"}
            ]}""",
            "memory/l4/proposals" to """{"proposals":[
                {"id":"m","text":"Sample fact","proposal_rationale":"Repeated","tags":[]}
            ]}""",
        ))
        assertEquals("wait", feed.pending.single().id)
        assertEquals("ha_control_light", feed.pending.single().steps!!.single().tool)
        assertEquals("done", feed.recent.single().id)
        assertEquals("Repeated", feed.proposals.single().rationale)
        assertFalse(feed.empty)
    }
}
