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
import java.time.Instant

@Serializable
internal data class CameraAlert(
    val id: String, val delivery_id: String, val observed_at: String, val expires_at: String,
    val camera: String, val visit_id: String, val label: String, val outcome: String, val count: Int,
    val posted: Boolean,
) {
    val expiry get() = Instant.parse(expires_at)

    fun current(now: Instant): Boolean {
        val observed = Instant.parse(observed_at)
        return observed <= now && now < expiry && if (outcome == "digest")
            expiry <= now.plusSeconds(900) && expiry <= observed.plusSeconds(4_560)
        else expiry <= observed.plusSeconds(300)
    }

    fun checkAccess(access: VisitAccess) {
        access.checkCamera(camera)
        access.checkLabels(camera, listOf(label))
    }
}

@Serializable
internal class CameraFeed(
    val schema_version: Int, val pairing_id: String, val items: List<CameraAlert>, val can_register: Boolean = false,
) {
    fun active(now: Instant = Instant.now()) = items.filter { it.current(now) }.sortedByDescending { Instant.parse(it.observed_at) }
}

internal class CameraAlertApi(
    client: OkHttpClient, private val saved: Pairing, private val oneShot: (String) -> RequestBody,
) {
    private val http = client.newBuilder().cache(null).addInterceptor { chain ->
        val result = chain.proceed(chain.request())
        if (result.isSuccessful && result.code != (if (chain.request().method == "GET") 200 else 204)) {
            result.close()
            throw StudioHttpError(result.code)
        }
        result
    }.build()

    private fun request(path: String = ""): Request.Builder {
        require(httpsOrigin(saved.origin) == saved.origin)
        return Request.Builder().url("${saved.origin}/api/companion/pairing/camera-alerts$path")
            .header("Authorization", "Bearer ${saved.credential}").header("Cache-Control", "no-store")
    }

    suspend fun poll() = http.studioRequest(request().build(), 5) { body ->
        val feed = Json.decodeFromString<CameraFeed>(body.limitedText())
        check(feed.pairing_id == saved.id && feed.schema_version == 1)
        check(feed.items.distinctBy { it.id }.size == feed.items.size)
        check(feed.items.distinctBy { it.delivery_id }.size == feed.items.size)
        feed.items.forEach {
            uuid(it.id)
            uuid(it.delivery_id)
            uuid(it.visit_id)
            check(serviceId.matches(it.camera) && serviceId.matches(it.label))
            check(it.outcome in listOf("notify", "priority", "digest"))
            check(it.count > 0 && (it.outcome == "digest" || it.count == 1))
            check(Instant.parse(it.observed_at) < it.expiry)
        }
        feed
    }

    suspend fun register(endpoint: String?) {
        val body = oneShot(Json.encodeToString(mapOf("endpoint" to endpoint)))
        http.studioRequest(request().post(body).build(), 4) { Unit }
    }

    suspend fun receipt(delivery: String) {
        http.studioRequest(request("/${uuid(delivery)}").delete().build(), 4) { Unit }
    }
}
