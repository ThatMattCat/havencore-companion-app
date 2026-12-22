package ai.havencore.companion.pairing

import ai.havencore.companion.net.StudioHttpError
import ai.havencore.companion.net.limitedText
import ai.havencore.companion.net.studioRequest
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody

internal val setupName = Regex("[a-z][a-z0-9_]{0,47}")

@Serializable internal data class SetupAccess(val schema_version: Int, val config_cameras: List<String>)
@Serializable internal data class SetupInput(val id: String, val label: String)

internal typealias Polygon = List<List<Double>>

@Serializable
internal data class Shape(
    val id: String, val polygon: Polygon? = null, val points: Polygon? = null, val min_score: Double? = null,
) {
    val vertices get() = requireNotNull(points ?: polygon)
}

@Serializable
internal data class Geometry(val zones: List<Shape>, val masks: List<Shape>, val lines: List<Shape>) {
    fun validate() {
        for (group in listOf(zones, masks, lines)) {
            require(group.size <= 16 && group.distinctBy { it.id }.size == group.size)
            group.forEach { shape ->
                require(setupName.matches(shape.id))
                if (group === lines) require(shape.points?.size == 2 && shape.polygon == null)
                else require(shape.polygon?.size in 3..32 && shape.points == null)
                shape.vertices.forEach { require(it.size == 2 && it.all { v -> v in 0.0..1.0 }) }
            }
        }
    }
}

@Serializable
internal data class SetupDraft(
    val profile: String, val capture: Map<String, Int>, val min_score: Double?,
    val ha_inputs: List<SetupInput>, val reverse_streams: Boolean,
    val listen: Boolean, val sounds: List<String>, val max_bytes: Long,
    val retention: Map<String, Int>, val geometry: Geometry? = null, val save_profile: String? = null,
)

@Serializable
internal data class Effective(
    val enabled: Boolean, val profile: String, val inputs: List<String>,
    val reverse_streams: Boolean, val listen: Boolean, val sounds: List<String>, val max_bytes: Long,
    val known_seconds: Int, val unidentified_seconds: Int, val thumbnail_seconds: Int, val clip_seconds: Int,
    val detect_fps: Int? = null, val pre_roll_s: Int? = null, val post_roll_s: Int? = null,
    val ring_mib: Int? = null, val min_score: Double? = null, val origins: Map<String, String> = emptyMap(),
)

@Serializable
internal class SetupCamera(
    val id: String, val adapter: String, val video: Boolean, val main: Boolean,
    val max_fps: Int, val microphone: Boolean, val sounds: List<String>, val inputs: List<SetupInput>,
    val effective: Effective?, val draft: SetupDraft, val host_masks: List<Polygon>, val projected: Boolean,
)

@Serializable
internal class SetupSettings(
    val schema_version: Int, val revision: Long, val camera: SetupCamera, val history: List<Long>,
    val profiles: List<String>,
)

@Serializable
internal data class Walk(val axis: String, val offset: Double, val reverse: Boolean)

@Serializable
internal data class SetupChange(
    val camera: String, val expected: Long, val action: String, val schema_version: Int,
    val draft: SetupDraft? = null, val name: String? = null, val replay: Walk? = null,
    val role: String? = null, val restore: Long? = null, val review: String? = null,
)

@Serializable
internal class WalkResult(val samples: Int, val masked: Int, val outside: Int, val facts: List<WalkFact>)

@Serializable
internal class WalkFact(
    val kind: String, val at_ms: Int, val zone: String? = null, val line: String? = null,
    val direction: String? = null, val duration_ms: Int? = null,
)

@Serializable internal class Replay(val before: WalkResult?, val after: WalkResult?)

@Serializable
internal class SetupPreview(
    val schema_version: Int, val camera: String, val before: Effective?, val after: Effective,
    val previous_examples: List<String>, val examples: List<String>, val keep_readers: Boolean,
    val mask_changed: Boolean, val may_uncover: Boolean, val replay: Replay?,
    val blocked: Boolean, val review: String?,
)

@Serializable
internal class StreamTest(
    val schema_version: Int, val camera: String, val role: String, val width: Int, val height: Int,
)

@Serializable
private class Revision(val schema_version: Int, val camera: String, val revision: Long)

/** Uses only the origin-bound personal pairing client, including its non-replayable request body. */
internal class CameraSetupApi(
    client: OkHttpClient, private val saved: Pairing, private val oneShot: (String) -> RequestBody,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = client.newBuilder().cache(null).addInterceptor { chain ->
        val reply = chain.proceed(chain.request())
        if (reply.isSuccessful && reply.code != 200) {
            reply.close()
            throw StudioHttpError(reply.code)
        }
        reply
    }.build()

    private suspend inline fun <reified T> request(path: String, change: SetupChange? = null): T {
        require(httpsOrigin(saved.origin) == saved.origin)
        val builder = Request.Builder().url("${saved.origin}/api/companion/pairing/camera-setup$path")
            .header("Authorization", "Bearer ${saved.credential}").header("Cache-Control", "no-store")
        if (change != null) {
            require(setupName.matches(change.camera) && change.expected > 0)
            val body = json.encodeToString(change)
            require(body.toByteArray().size <= 65536)
            builder.post(oneShot(body))
        }
        return http.studioRequest(builder.build(), 30) { json.decodeFromString<T>(it.limitedText()) }
    }

    suspend fun access() = request<SetupAccess>("/access").also { access ->
        val ids = access.config_cameras
        require(access.schema_version == 1 && ids.size in 1..64 && ids.distinct() == ids && ids.all(setupName::matches))
    }

    suspend fun load(camera: String): SetupSettings {
        require(setupName.matches(camera))
        return request<SetupSettings>("?camera=$camera").also {
            require(it.schema_version == 1 && it.camera.id == camera && it.revision > 0)
            require(it.history.all { n -> n in 1 until it.revision } && it.history.size <= 50)
            val row = it.camera
            require(row.draft.profile in it.profiles && it.profiles.all(setupName::matches))
            require(row.draft.retention.keys == setOf("known", "unidentified", "thumbnail", "clip"))
            require(row.video == (row.draft.geometry != null) && row.draft.save_profile == null)
            row.draft.geometry?.validate()
            row.host_masks.forEach { mask ->
                require(mask.size in 3..32 && mask.all { p -> p.size == 2 && p.all { v -> v in 0.0..1.0 } })
            }
        }
    }

    suspend fun test(change: SetupChange) = request<StreamTest>("", change).also {
        require(it.schema_version == 1 && it.camera == change.camera && it.role == change.role)
        require(it.width > 0 && it.height > 0)
    }

    suspend fun preview(change: SetupChange) = request<SetupPreview>("", change).also {
        require(it.schema_version == 1 && it.camera == change.camera)
        require(if (it.blocked) it.review == null else it.review?.matches(Regex("[0-9a-f]{64}")) == true)
    }

    suspend fun save(change: SetupChange): Long {
        require(change.action == "pause" || change.action == "publish" && change.review != null)
        val result = request<Revision>("", change)
        require(result.schema_version == 1 && result.camera == change.camera && result.revision > change.expected)
        return result.revision
    }
}
