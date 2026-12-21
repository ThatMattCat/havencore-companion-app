package ai.havencore.companion.pairing

import ai.havencore.companion.data.SettingsRepository
import ai.havencore.companion.push.PushNotifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

internal class ReminderInbox(
    private val store: PairingStore,
    private val controller: PairingController,
    private val settings: SettingsRepository,
    private val notifier: PushNotifier,
    private val api: PairingApi = PairingApi(),
    private val personal: () -> Boolean = { true },
) {
    private val mutex = Mutex()
    private val scope = CoroutineScope(Dispatchers.IO)

    fun observe(appScope: CoroutineScope) {
        appScope.launch {
            combine(controller.state.filterNot { it.busy }, settings.pushEndpointFlow, settings.pushEnabledFlow,
                settings.wallDisplayEnabledFlow) { pairing, endpoint, enabled, wall ->
                if (pairing.id != null && enabled && !wall) pairing.id to endpoint else null
            }.distinctUntilChanged().collect {
                if (it != null) refresh()
                else notifier.reconcile(emptySet())
            }
        }
    }

    fun refresh() {
        scope.launch { sync() }
    }

    private suspend fun enabled() = personal() && settings.pushEnabledFlow.first() && !settings.wallDisplayEnabled()

    // Serialize with pickup so a response from before a tap cannot repost the
    // notification after the outcome commits. True requests system backoff.
    suspend fun submit(change: ReminderAction): Boolean = mutex.withLock {
        try {
            val saved = store.read()
            if (saved != null && saved.id == change.pairingId && saved.reminders && enabled()) {
                val result = api.submit(saved, change)
                // Done can overtake a redelivery. A stale Snooze must leave it visible.
                if (result?.state == "done") notifier.cancel(result.delivery_id)
            }
            notifier.cancel(change.deliveryId)
            false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Denied) {
            notifier.reconcile(emptySet())
            false
        } catch (_: Exception) {
            true
        }
    }

    suspend fun sync() = mutex.withLock {
        try {
            if (!enabled()) return@withLock
            val saved = store.read()?.takeIf { it.reminders } ?: return@withLock
            val active = api.pickup(saved, settings.pushEndpointFlow.first())
                .filter { Instant.parse(it.expires_at).isAfter(Instant.now()) }
            if (!enabled() || store.read()?.id != saved.id) return@withLock
            notifier.reconcile(active.mapTo(mutableSetOf()) { it.id })
            for (item in active) {
                if (item.posted) continue
                if (!enabled() || store.read()?.id != saved.id) break
                if (notifier.notifyReminder(item, saved.id)) api.acknowledge(saved, item.id)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Denied) {
            notifier.reconcile(emptySet())
        } catch (_: Exception) {
            // Leave unacknowledged entries for the next hint or foreground resume.
        }
    }
}
