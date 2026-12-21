package ai.havencore.companion.pairing

import ai.havencore.companion.net.ToolCallTiming
import ai.havencore.companion.net.limitedText
import ai.havencore.companion.net.studioRequest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant
import java.time.LocalDate

@Serializable
internal class ActiveProvider(val provider: String, val model: String?, val since: String?)

@Serializable
internal class DailyActivity(val day: String, val turns: Int)

@Serializable
internal class Performance(
    val turns: Int, val avg_total_ms: Int, val avg_llm_ms: Int, val p95_total_ms: Int,
    val cache_read_total: Long, val cache_create_total: Long, val cache_hit_rate: Double?,
    val per_day: List<DailyActivity>,
)

@Serializable internal class ToolUsage(val name: String, val count: Int, val avg_ms: Int)

@Serializable
internal class TurnTime(
    val created_at: String, val device_name: String?, val total_ms: Int, val llm_ms: Int,
    val tool_ms_total: Int, val iterations: Int, val tool_calls: List<ToolCallTiming>,
    val cache_read_tokens: Long, val cache_creation_tokens: Long,
)

@Serializable
internal class MetricsReport(
    val summary: Performance?, val tools: List<ToolUsage>?, val turns: List<TurnTime>?,
) {
    fun validate() {
        require(summary != null || tools != null || turns != null)
        summary?.run {
            require(turns >= 0 && avg_total_ms >= 0 && avg_llm_ms >= 0 && p95_total_ms >= 0)
            require(cache_hit_rate == null || cache_hit_rate in 0.0..1.0)
            require(cache_read_total >= 0 && cache_create_total >= 0)
            require(per_day.size == 14 && per_day.all { it.turns >= 0 })
            require(per_day.map { LocalDate.parse(it.day) }.zipWithNext().all { (a, b) -> a.plusDays(1) == b })
        }
        require(tools.orEmpty().size <= 10 && turns.orEmpty().size <= 50)
        tools?.forEach { require(it.name.isNotBlank() && it.count > 0 && it.avg_ms >= 0) }
        turns?.forEach {
            Instant.parse(it.created_at)
            require(it.total_ms >= 0 && it.llm_ms >= 0 && it.tool_ms_total >= 0 && it.iterations >= 0)
            require(it.cache_read_tokens >= 0 && it.cache_creation_tokens >= 0)
            require(it.tool_calls.all { call -> call.name.isNotBlank() && call.ms >= 0 })
        }
    }
}

internal class OperationsApi(client: OkHttpClient, private val saved: Pairing) {
    private val http = client.newBuilder().cache(null).build()
    private val json = Json { ignoreUnknownKeys = true }

    private suspend inline fun <reified T> read(path: String): T {
        require(httpsOrigin(saved.origin) == saved.origin)
        val request = Request.Builder().url("${saved.origin}/api/companion/pairing/operations/$path")
            .header("Authorization", "Bearer ${saved.credential}").header("Cache-Control", "no-store").build()
        return http.studioRequest(request) { json.decodeFromString<T>(it.limitedText()) }
    }

    suspend fun provider() = read<ActiveProvider>("provider").also {
        require(it.provider.isNotBlank())
        it.since?.let(Instant::parse)
    }

    suspend fun metrics() = read<MetricsReport>("metrics").also { it.validate() }
}
