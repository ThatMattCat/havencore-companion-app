package ai.havencore.companion.net

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

@Serializable
data class AutonomyStatus(
    val running: Boolean,
    val paused: Boolean,
    @SerialName("mqtt_connected") val mqttConnected: Boolean? = null,
    @SerialName("runs_last_hour") val runsLastHour: Int? = null,
    @SerialName("deferred_runs_pending") val deferred: Int? = null,
    val timezone: String? = null,
    @SerialName("rate_limit_per_hour") val hourlyCap: Int? = null,
)

@Serializable
data class AgendaConfig(
    @SerialName("confirmation_timeout_sec") val timeoutSeconds: Int? = null,
    @SerialName("one_shot") val once: Boolean = false,
)

@Serializable
data class AgendaItem(
    val id: String,
    val kind: String,
    val name: String? = null,
    val enabled: Boolean,
    val config: AgendaConfig? = null,
    @SerialName("next_fire_at") val nextFireAt: String? = null,
    @SerialName("last_fired_at") val lastFiredAt: String? = null,
    @SerialName("schedule_cron") val cron: String? = null,
    @SerialName("autonomy_level") val level: String? = null,
    val trigger: String? = null,
    val revision: String? = null,
    val actions: List<String> = emptyList(),
)

@Serializable
data class ActionStep(
    val tool: String? = null,
    val rationale: String? = null,
    val outcome: String? = null,
    val args: JsonObject? = null,
    val result: String? = null,
    val error: String? = null,
)

@Serializable
data class AutonomyRun(
    val id: String,
    val kind: String,
    val status: String,
    @SerialName("agenda_item_id") val itemId: String? = null,
    val summary: String? = null,
    val error: String? = null,
    @SerialName("triggered_at") val triggeredAt: String? = null,
    @SerialName("completed_at") val completedAt: String? = null,
    @SerialName("scheduled_for") val scheduledFor: String? = null,
    @SerialName("action_audit") val steps: List<ActionStep>? = null,
    @SerialName("trigger_source") val source: String? = null,
    @SerialName("notified_via") val delivery: String? = null,
    @SerialName("confirmation_response") val response: String? = null,
    @SerialName("decision_deadline") val deadline: String? = null,
)

@Serializable
data class MemoryProposal(
    val id: String,
    val text: String,
    @SerialName("proposal_rationale") val rationale: String? = null,
    @SerialName("proposed_at") val proposedAt: String? = null,
)

@Serializable private data class AgendaResponse(val items: List<AgendaItem>)
@Serializable private data class RunsResponse(val runs: List<AutonomyRun>)
@Serializable private data class ProposalsResponse(val proposals: List<MemoryProposal>)

// null means this endpoint failed. A successful empty list is a different UI state.
data class TodaySnapshot(
    val status: AutonomyStatus?,
    val items: List<AgendaItem>?,
    val awaiting: List<AutonomyRun>?,
    val recent: List<AutonomyRun>?,
    val proposals: List<MemoryProposal>?,
    val fetchedAt: Instant,
    val scoped: Boolean = false,
    val pendingCount: Int? = null,
) {
    val unavailable get() = status == null && items == null && awaiting == null &&
        recent == null && proposals == null && pendingCount == null
}

class TodayApi(client: OkHttpClient) {
    private val http = client.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()

    suspend fun load(baseUrl: String, privateCount: (suspend () -> Int?)? = null): TodaySnapshot = coroutineScope {
        // Enqueue the review queue before optional integrations use the per-host HTTP slots.
        val status = async(start = CoroutineStart.UNDISPATCHED) { get<AutonomyStatus>(baseUrl, "autonomy/status") }
        val items = async(start = CoroutineStart.UNDISPATCHED) { get<AgendaResponse>(baseUrl, "autonomy/items") }
        val awaiting = async(start = CoroutineStart.UNDISPATCHED) { get<RunsResponse>(baseUrl, "autonomy/runs/awaiting") }
        val recent = async(start = CoroutineStart.UNDISPATCHED) { get<RunsResponse>(baseUrl, "autonomy/runs?limit=20") }
        val memories = async(start = CoroutineStart.UNDISPATCHED) {
            if (privateCount == null) get<ProposalsResponse>(baseUrl, "memory/l4/proposals") else null
        }
        val count = async { privateCount?.invoke() }
        TodaySnapshot(
            status = status.await(),
            items = items.await()?.items,
            awaiting = awaiting.await()?.runs,
            recent = recent.await()?.runs,
            proposals = memories.await()?.proposals,
            fetchedAt = Instant.now(),
            scoped = privateCount != null,
            pendingCount = count.await(),
        )
    }

    internal suspend fun service(url: String, name: String) = get<ServiceStatus>(url, "$name/health")

    internal suspend fun health(url: String) = get<SystemHealth>(url, "status")

    internal suspend fun tools(url: String) = get<ToolCatalog>(url, "tools")

    internal suspend fun domains(url: String) = get<HomeEntities>(url, "ha/entities/summary")?.domains

    internal suspend fun sources(url: String) =
        get<EventSummary>(url, "autonomy/events/summary")?.counts

    internal suspend fun conversations(url: String) =
        get<RecentChats>(url, "conversations?limit=5&offset=0")?.conversations
            ?.filter { it.session_id.isNotBlank() }
            ?.distinctBy { it.session_id }?.take(5)

    private suspend inline fun <reified T> get(baseUrl: String, path: String): T? {
        val request = try {
            Request.Builder().url("${baseUrl.trimEnd('/')}/api/$path").build()
        } catch (_: IllegalArgumentException) {
            return null
        }
        return suspendCancellableCoroutine { continuation ->
            val call = http.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resume(null)

                override fun onResponse(call: Call, response: Response) {
                    val value = try {
                        response.use {
                            if (!it.isSuccessful) null
                            else HavenJson.decodeFromString<T>(it.body?.string().orEmpty())
                        }
                    } catch (_: IOException) {
                        null
                    } catch (_: IllegalArgumentException) {
                        null
                    }
                    continuation.resume(value)
                }
            })
        }
    }
}
