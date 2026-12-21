package ai.havencore.companion.pairing

import ai.havencore.companion.net.*
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink

@Serializable
internal class AutomationPage(
    val status: AutonomyStatus, val items: List<AgendaItem>, val awaiting: List<AutonomyRun>,
    val recent: List<AutonomyRun>, val events: Map<String, Int>, val revision: String,
    val manage: Boolean, val admin: Boolean, val reminders: Boolean,
)

@Serializable
internal data class ScheduleChange(
    val action: String, val id: String? = null, val revision: String? = null,
    val name: String? = null, val cron: String? = null, val next_fire_at: String? = null,
    val one_shot: Boolean = false,
)

@Serializable
private class ScheduleReceipt(
    val action: String, val id: String?, val item: AgendaItem? = null,
    val paused: Boolean? = null, val status: String? = null,
)

@Serializable internal class Evidence(val state: String, val updated: String)

@Serializable
internal class RunReview(
    val run: AutonomyRun, val deadline: String? = null, val server_time: String? = null,
    val blocked: String? = null, val evidence: Map<String, Evidence> = emptyMap(),
    val proof: String? = null, val expires_at: String? = null,
)

@Serializable
internal class PhoneTask(
    val task_id: String, val delivery_id: String, val state: String, val title: String, val body: String,
    val created_at: String, val snoozed_until: String? = null, val completed_at: String? = null,
)

internal data class RunFilters(val kind: String? = null, val status: String? = null, val source: String? = null)
@Serializable private class Tasks(val tasks: List<PhoneTask>)
@Serializable private class Runs(val runs: List<AutonomyRun>)
@Serializable private class Forecast(val next_fire_at: String)
@Serializable private class Answer(val proof: String, val approved: Boolean)

internal class AutomationApi(client: OkHttpClient, private val saved: Pairing) {
    private val http = client.newBuilder().readTimeout(40, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }

    private suspend inline fun <reified T> request(
        path: String, payload: String? = null, filters: RunFilters? = null,
    ): T {
        require(httpsOrigin(saved.origin) == saved.origin)
        val url = "${saved.origin}/api/companion/pairing/$path".toHttpUrl().newBuilder()
        filters?.kind?.let { url.addQueryParameter("kind", it) }
        filters?.status?.let { url.addQueryParameter("status", it) }
        filters?.source?.let { url.addQueryParameter("source", it) }
        val builder = Request.Builder().url(url.build())
            .header("Authorization", "Bearer ${saved.credential}").header("Cache-Control", "no-store")
        if (payload != null) builder.post(object : RequestBody() {
            override fun contentType() = "application/json".toMediaType()
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) { sink.writeUtf8(payload) }
        })
        return http.studioRequest(builder.build(), if (payload == null) 12 else 40) { json.decodeFromString<T>(it.limitedText()) }
    }

    suspend fun overview() = request<AutomationPage>("automations").also { page ->
        require(page.items.distinctBy { it.id }.size == page.items.size)
        page.items.forEach { require(it.id == UUID.fromString(it.id).toString() && !it.revision.isNullOrBlank()) }
    }

    suspend fun runs(filters: RunFilters) =
        request<Runs>("automations/runs", filters = filters).runs.distinctBy { it.id }

    suspend fun forecast(cron: String) =
        request<Forecast>("automations/forecast", json.encodeToString(mapOf("cron" to cron))).next_fire_at
            .also { Instant.parse(it) }

    suspend fun change(change: ScheduleChange): String? {
        val result = request<ScheduleReceipt>("automations/change", json.encodeToString(change))
        check(result.action == change.action && result.id == change.id)
        val item = result.item
        when (change.action) {
            "pause", "resume" -> check(result.paused == (change.action == "pause"))
            "delete" -> check(item == null)
            "run" -> check(!result.status.isNullOrBlank())
            else -> {
                check(item != null && item.id == change.id && item.revision != change.revision)
                when (change.action) {
                    "enable", "disable" -> check(item.enabled == (change.action == "enable"))
                    "create", "edit" -> {
                        check(item.cron == change.cron && item.nextFireAt == change.next_fire_at)
                        if (change.action == "edit") check(item.name == change.name)
                        else check(item.kind == "reminder" && item.config?.once == change.one_shot)
                    }
                }
            }
        }
        return result.status
    }

    suspend fun review(id: String) = request<RunReview>("automations/runs/${UUID.fromString(id)}/review", "{}").also {
        check(it.run.id == id)
        if (it.proof != null) {
            check(it.run.status == "awaiting_confirmation" && it.proof == UUID.fromString(it.proof).toString())
            check(Instant.parse(it.expires_at) <= Instant.parse(it.deadline))
            check(it.evidence.values.all { state -> state.state in listOf("on", "off") })
            if (it.blocked == null) {
                val steps = it.run.steps.orEmpty().filter { step -> step.outcome == "pending" }
                check(steps.isNotEmpty() && steps.all { step ->
                    step.tool == "ha_control_light" && step.args?.get("entity_id")?.let { id ->
                        (id as? JsonPrimitive)?.content in it.evidence
                    } == true
                })
            }
        }
    }

    suspend fun decide(review: RunReview, approved: Boolean): RunReview {
        val id = review.run.id
        val body = Answer(requireNotNull(review.proof), approved)
        return request<RunReview>("automations/runs/${UUID.fromString(id)}/decide", json.encodeToString(body)).also {
            check(it.run.id == id && it.proof == null)
            val before = review.run.steps.orEmpty()
            val after = it.run.steps.orEmpty()
            check(before.size == after.size)
            before.zip(after).forEach { (proposed, actual) ->
                check(proposed.tool == actual.tool && proposed.args == actual.args)
                if (proposed.outcome == "pending" && it.run.status == "ok") {
                    check(actual.outcome == "executed" && !actual.result.isNullOrBlank())
                }
            }
            check(when {
                !approved -> it.run.response == "denied" && it.run.status == "confirmation_denied"
                it.run.status == "error" -> it.run.response in listOf("approved", "blocked")
                else -> it.run.response == "approved" && it.run.status == "ok"
            })
        }
    }

    suspend fun tasks() = request<Tasks>("reminders").tasks
    suspend fun update(task: PhoneTask, done: Boolean) {
        val body = mapOf("delivery_id" to task.delivery_id, "action" to if (done) "done" else "snooze")
        val receipt = request<ReminderResult>("reminders/${UUID.fromString(task.task_id)}", json.encodeToString(body))
        check(receipt.task_id == task.task_id && receipt.state == if (done) "done" else "snoozed")
    }
}
