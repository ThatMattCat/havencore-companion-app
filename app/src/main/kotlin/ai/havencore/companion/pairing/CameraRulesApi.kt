package ai.havencore.companion.pairing

import ai.havencore.companion.net.StudioHttpError
import ai.havencore.companion.net.limitedText
import ai.havencore.companion.net.studioRequest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody

@Serializable
internal data class RuleAccess(val schema_version: Int, val edit: List<String>, val receive: List<String>) {
    val cameras get() = (edit + receive).distinct()
}

@Serializable
internal data class RuleWindow(val start: String = "22:00", val end: String = "07:00", val days: List<Int> = (0..6).toList())

@Serializable
internal data class RuleWhen(
    @SerialName("class") val activity: String = "person", val modes: List<String> = listOf("away", "sleeping"),
    val schedule: RuleWindow? = null, val presence: String? = null, val count: Int? = null,
    val identity: String? = null, val contact: String? = null, val event: String? = null,
    val dwell_s: Int? = null, val line: String? = null, val direction: String? = null,
)

@Serializable
internal data class RuleAction(val kind: String = "history", val priority: String = "normal") {
    val outcome get() = if (priority == "high") "priority" else kind
}

@Serializable
internal data class CameraRule(
    val camera: String, val id: String, val zone: String? = null,
    @SerialName("when") val conditions: RuleWhen = RuleWhen(), val action: RuleAction = RuleAction(),
    val rank: Int = 0, val cooldown_s: Int = 0,
)

@Serializable
internal data class RulePolicy(
    val schema_version: Int, val delivery: String, val timezone: String, val presence_max_age_s: Int,
    val sleep: RuleWindow? = null, val quiet_hours: RuleWindow? = null, val rules: List<CameraRule>,
)

@Serializable
internal data class RuleSettings(
    val schema_version: Int, val camera: String, val revision: Long,
    val settings: RulePolicy? = null, val opted_in: Boolean? = null,
)

@Serializable internal data class RuleSample(val rule: String?, val at: String)

@Serializable
internal data class RuleChange(
    val schema_version: Int = 1, val camera: String, val expected: Long, val action: String,
    val settings: RulePolicy? = null, val sample: RuleSample? = null, val review: String? = null,
    val opted_in: Boolean? = null,
)

@Serializable internal class RuleHome(val local: String, val mode: String, val presence: String)
@Serializable internal class RuleFact(val kind: String, val zone: String? = null, val line: String? = null,
                                      val direction: String? = null, val duration_ms: Int? = null)
@Serializable internal class RuleFacts(val camera: String, val label: String, val count: Int? = null,
    val identity: String? = null, val contact: String, val spatial: List<RuleFact>)
@Serializable internal class RuleCheck(val rule_id: String, val rank: Int, val reason: String,
                                       val cooldown_s: Int, val remaining_s: Int)
@Serializable internal class RuleResult(
    val household: RuleHome, val facts: RuleFacts, val delivery: String, val rule_id: String? = null,
    val outcome: String, val effective: String, val quiet: Boolean, val checks: List<RuleCheck>,
    val facts_blocked: Boolean = false,
)
@Serializable internal class RuleCase(val case: String, val before: RuleResult, val after: RuleResult)
@Serializable internal class RuleReview(val schema_version: Int, val camera: String, val revision: Long,
                                        val review: String, val cases: List<RuleCase>,
                                        val unsupported: Map<String, String>? = null)

internal class CameraRulesApi(
    client: OkHttpClient, private val saved: Pairing, private val oneShot: (String) -> RequestBody,
) {
    // Round-trip every policy field. Unknown editable fields require an app upgrade.
    private val json = Json { encodeDefaults = true }
    private val results = Json { ignoreUnknownKeys = true }
    private val http = client.newBuilder().cache(null).addInterceptor { chain ->
        val reply = chain.proceed(chain.request())
        if (reply.isSuccessful && reply.code != 200) {
            reply.close()
            throw StudioHttpError(reply.code)
        }
        reply
    }.build()

    private suspend fun request(path: String, change: RuleChange? = null): String {
        require(httpsOrigin(saved.origin) == saved.origin)
        val builder = Request.Builder().url("${saved.origin}/api/companion/pairing/camera-rules$path")
            .header("Authorization", "Bearer ${saved.credential}").header("Cache-Control", "no-store")
        if (change != null) {
            require(setupName.matches(change.camera) && change.expected > 0)
            val body = json.encodeToString(change)
            require(body.toByteArray().size <= 262144)
            builder.post(oneShot(body))
        }
        return http.studioRequest(builder.build()) { it.limitedText() }
    }

    suspend fun access() = json.decodeFromString<RuleAccess>(request("/access")).also { a ->
        require(a.schema_version == 1 && a.cameras.all(setupName::matches))
        for (ids in listOf(a.edit, a.receive)) require(ids.size <= 64 && ids.distinct() == ids)
    }

    suspend fun load(camera: String, access: RuleAccess): RuleSettings {
        require(camera in access.cameras && setupName.matches(camera))
        return json.decodeFromString<RuleSettings>(request("?camera=$camera")).also { s ->
            require(s.schema_version == 1 && s.camera == camera && s.revision > 0)
            require((s.opted_in != null) == (camera in access.receive))
            require((s.settings != null) == (camera in access.edit))
            s.settings?.let { p ->
                require(p.schema_version == 1 && p.delivery == "dry_run" && p.rules.size <= 128)
                require(p.rules.all { it.camera == camera && setupName.matches(it.id) })
            }
        }
    }

    suspend fun preview(change: RuleChange): RuleReview {
        require(change.action == "preview" && change.review == null)
        return results.decodeFromString<RuleReview>(request("", change)).also { r ->
            require(r.schema_version == 1 && r.camera == change.camera && r.revision == change.expected)
            require(Regex("[0-9]{10}[.][0-9a-f]{64}").matches(r.review))
            require(r.cases.map { it.case } == listOf("home","away","sleeping","missing","conflict","stale"))
            r.unsupported?.let { missing ->
                val ids = change.settings!!.rules.map { it.id }
                require(missing.keys.all { it in ids })
                if (missing.isNotEmpty()) require(r.cases.all { it.after.facts_blocked })
            }
            for (row in r.cases) for (result in listOf(row.before, row.after)) {
                if (result.facts_blocked) require(result.effective !in listOf("notify", "priority", "digest"))
                require(result.delivery == "dry_run" && result.facts.camera == r.camera && result.checks.size <= 128)
            }
        }
    }

    suspend fun save(change: RuleChange) {
        require(change.action == "consent" || (change.action == "save" && change.review != null))
        val receipt = json.decodeFromString<RuleSettings>(request("", change))
        require(receipt.schema_version == 1 && receipt.camera == change.camera && receipt.revision == change.expected + 1)
    }
}
