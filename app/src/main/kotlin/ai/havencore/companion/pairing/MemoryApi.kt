package ai.havencore.companion.pairing

import ai.havencore.companion.net.limitedText
import ai.havencore.companion.net.studioRequest
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.util.UUID
import java.util.concurrent.TimeUnit

@Serializable
internal enum class Layer { L2, L3, L4 }

@Serializable
internal data class MemoryEntry(
    val id: String, val revision: String, val tier: Layer, val text: String,
    val importance: Int, val pending: Boolean, val has_sources: Boolean,
    val timestamp: String? = null, val rationale: String? = null,
    val proposed_at: String? = null, val score: Double? = null,
)

@Serializable
internal class MemoryStats(
    val l2_count: Int, val l3_count: Int, val l4_count: Int,
    val pending_proposals: Int, val l4_est_tokens: Int,
)

@Serializable internal class MemoryRun(val triggered_at: String?, val status: String?, val summary: String?)
@Serializable internal class Phase(val phase: String, val since: String? = null)

@Serializable
internal class MemoryPage(
    val manage: Boolean,
    val entries: List<MemoryEntry>,
    val next: String? = null,
    val stats: MemoryStats? = null,
    val phase: Phase? = null,
    val runs: List<MemoryRun>? = null,
)

@Serializable
internal class MemorySource(val text: String, val timestamp: String?, val archived: Boolean)

@Serializable
internal class Sources(val id: String, val revision: String, val sources: List<MemorySource>, val missing: Int)

@Serializable private class Selection(val id: String, val revision: String)
@Serializable private class Pending(val pending: Int)
@Serializable private class Receipt(val action: String, val id: String, val deleted: Boolean = false, val entry: MemoryEntry? = null)

@Serializable
internal class MemoryQuery(val section: String, val cursor: String? = null, val q: String = "", val tiers: List<Layer> = emptyList())

@Serializable
internal class MemoryChange(
    val action: String, val id: String, val revision: String?,
    val text: String? = null, val importance: Int? = null,
)

internal class MemoryApi(client: OkHttpClient, private val saved: Pairing) {
    private val client = client.newBuilder().readTimeout(40, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }

    private suspend inline fun <reified T> request(path: String, payload: String? = null): T {
        require(httpsOrigin(saved.origin) == saved.origin)
        val builder = Request.Builder().url("${saved.origin}/api/companion/pairing/memory$path")
            .header("Authorization", "Bearer ${saved.credential}").header("Cache-Control", "no-store")
        if (payload != null) builder.post(object : RequestBody() {
            override fun contentType() = "application/json".toMediaType()
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) { sink.writeUtf8(payload) }
        })
        return client.studioRequest(builder.build(), if (payload == null) 5 else 40) { json.decodeFromString<T>(it.limitedText()) }
    }

    suspend fun count() = request<Pending>("/count").pending.also { require(it >= 0) }

    suspend fun browse(query: MemoryQuery) = request<MemoryPage>("", json.encodeToString(query)).also { page ->
        require(page.entries.distinctBy { it.id }.size == page.entries.size)
        for (entry in page.entries) {
            require(entry.id == UUID.fromString(entry.id).toString() && entry.revision.matches(Regex("[a-f0-9]{64}")))
            require(!entry.pending || entry.tier == Layer.L3)
            require(when (query.section) {
                "proposals" -> entry.pending
                "search" -> entry.tier in query.tiers && entry.score?.isFinite() == true
                else -> entry.tier.name == query.section
            })
        }
    }

    suspend fun sources(entry: MemoryEntry): Sources {
        val body = json.encodeToString(Selection(entry.id, entry.revision))
        return request<Sources>("/sources", body).also {
            check(it.id == entry.id && it.revision == entry.revision)
        }
    }

    suspend fun change(command: MemoryChange) {
        val result = request<Receipt>("/change", json.encodeToString(command))
        check(result.action == command.action && result.id == command.id)
        if (command.action == "delete") {
            check(result.deleted && result.entry == null)
            return
        }
        val entry = checkNotNull(result.entry)
        check(!result.deleted && !entry.pending && entry.id == command.id && entry.revision != command.revision)
        check(when (command.action) {
            "add", "edit" -> entry.tier == Layer.L4 && entry.text == command.text && entry.importance == command.importance
            "approve" -> entry.tier == Layer.L4
            "reject", "demote" -> entry.tier == Layer.L3
            else -> false
        })
    }
}
