package ai.havencore.companion.pairing

import ai.havencore.companion.data.SettingsRepository
import ai.havencore.companion.push.CameraNotifications
import ai.havencore.companion.net.StudioHttpError
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant

/** Store only pending receipt IDs and deadlines, never camera content or a push endpoint. */
@Serializable
private class Receipts(
    val pending: MutableMap<String, Long> = mutableMapOf(),
    var registered: String? = null,
)

internal class CameraInbox(
    private val pairing: PairingController,
    private val settings: SettingsRepository,
    private val display: StateFlow<Boolean>,
    private val notifications: CameraNotifications,
    private val file: ProtectedFile,
) {
    private val scope = CoroutineScope(Dispatchers.IO)
    private val mutex = Mutex()

    private data class Phone(val id: String, val origin: String, val enabled: Boolean, val endpoint: String?)

    private val phone = combine(pairing.state.filterNot { it.busy }, display, settings.wallDisplayEnabledFlow,
        settings.configFlow, combine(settings.pushEnabledFlow, settings.pushEndpointFlow, ::Pair)
    ) { state, kiosk, wall, config, push ->
        if (kiosk || wall || state.id == null || state.origin == null ||
            httpsOrigin(config.baseUrl) != state.origin) null
        else Phone(state.id, state.origin, push.first, push.second)
    }.distinctUntilChanged()

    fun observe(appScope: CoroutineScope) {
        appScope.launch(Dispatchers.IO) { phone.collectLatest { sync() } }
    }

    fun refresh() {
        scope.launch { sync() }
    }

    suspend fun sync(updateEndpoint: Boolean = true) = mutex.withLock {
        try {
            val target = phone.first()
            if (target == null || !target.enabled) notifications.reconcile(emptyList())
            if (target == null) return@withLock
            val receipts = file.read()?.let { Json.decodeFromString<Receipts>(it) } ?: Receipts()
            fun persist() = file.write(Json.encodeToString(receipts))
            val api = pairing.cameraAlerts(target.origin, target.id)
            if (!target.enabled) {
                if (receipts.registered == target.id) {
                    api.register(null)
                    receipts.registered = null
                    persist()
                }
                return@withLock
            }
            val feed = api.poll()
            if (phone.first() != target) return@withLock
            val active = feed.active()
            notifications.reconcile(active)
            if (receipts.pending.entries.removeAll { it.value <= System.currentTimeMillis() }) persist()
            for (item in active) {
                if (item.posted) continue
                if (phone.first() != target) return@withLock
                if (!item.current(Instant.now())) continue
                if (item.delivery_id !in receipts.pending) {
                    if (!notifications.post(target.id, item)) continue
                    receipts.pending[item.delivery_id] = item.expiry.toEpochMilli()
                    persist()
                }
                try {
                    api.receipt(item.delivery_id)
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    if ((e as? StudioHttpError)?.code in listOf(401, 403, 409)) throw e
                    // Retry the receipt on the next snapshot even if the user dismissed the notice.
                }
            }
            if (!updateEndpoint || phone.first() != target) return@withLock
            val endpoint = target.endpoint.takeIf { feed.can_register }
            if (endpoint != null || receipts.registered == target.id) {
                try {
                    // A lost registration reply must not strand the topic on disable.
                    if (endpoint != null && receipts.registered != target.id) {
                        receipts.registered = target.id
                        persist()
                    }
                    api.register(endpoint)
                    if (endpoint == null) {
                        receipts.registered = null
                        persist()
                    }
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    if ((e as? StudioHttpError)?.code == 401) throw e
                    // Optional hints. The next resume can still reconcile by HTTPS.
                }
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            notifications.reconcile(emptyList())
        }
    }
}
