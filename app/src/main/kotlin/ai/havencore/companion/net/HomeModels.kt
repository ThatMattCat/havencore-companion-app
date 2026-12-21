package ai.havencore.companion.net

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

@Serializable
internal data class SystemHealth(
    val agent: Agent,
    val database: Connection,
    val llm: ModelProbe? = null,
    val mcp: Servers? = null,
) {
    @Serializable data class Agent(val name: String, val healthy: Boolean, val sessions: Sessions? = null)
    @Serializable data class Sessions(val active_sessions: Int, val max_size: Int)
    @Serializable data class Connection(val connected: Boolean)
    @Serializable data class ModelProbe(val healthy: Boolean, val models: Models? = null, val reason: String? = null)
    @Serializable data class Models(val data: List<Model> = emptyList())
    @Serializable data class Model(val id: String)

    @Serializable
    data class Servers(
        @SerialName("connected_servers") val connected: List<String>? = null,
        @SerialName("configured_servers") val configured: List<String> = emptyList(),
        @SerialName("reconnecting_servers") val reconnecting: List<String> = emptyList(),
        @SerialName("tools_by_server") val counts: Map<String, Int> = emptyMap(),
        @SerialName("failed_servers") private val failed: Map<String, String> = emptyMap(),
        @SerialName("disconnected_servers") private val disconnected: Map<String, String> = emptyMap(),
    ) {
        // Only expose transport states and server names. Exception text can contain addresses.
        val unavailable get() = (failed.keys + disconnected.keys + configured + reconnecting) - connected.orEmpty().toSet()
        fun failedToStart(server: String) = server in failed
    }

    val healthy get() = agent.healthy && database.connected && llm?.healthy == true &&
        mcp?.connected != null && mcp.unavailable.isEmpty()
}

@Serializable
internal data class Domain(val domain: String, val active: Int, val total: Int)

@Serializable
internal data class Tool(
    val name: String, val description: String? = null, private val parameters: JsonObject? = null,
) {
    // Display only the top-level field names. Never render defaults, examples or raw schemas.
    val inputs: Map<String, Boolean> get() {
        val fields = parameters?.get("properties") as? JsonObject ?: return emptyMap()
        val required = parameters["required"] as? JsonArray
        return fields.keys.associateWith { required?.contains(JsonPrimitive(it)) == true }
    }
}

@Serializable
internal data class ToolCatalog(
    @SerialName("tools_by_server") val servers: Map<String, List<Tool>>,
) {
    val total get() = servers.values.sumOf { it.size }
}

@Serializable
internal data class EventSummary(
    @SerialName("runs_last_24h_by_source") val counts: Map<String, Int>,
)

@Serializable internal data class HomeEntities(val domains: List<Domain>)
@Serializable internal data class RecentChats(val conversations: List<ConversationSummary>)
