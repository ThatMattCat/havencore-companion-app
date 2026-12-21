package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.net.StudioHttpError
import ai.havencore.companion.pairing.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.*
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

internal fun List<RoomAlert>.prioritized(now: Instant, zone: ZoneId, options: DisplayPreferences) =
    filter { it.eligible(now, zone, options) }.sortedWith(
        compareByDescending<RoomAlert> { it.kind }.thenByDescending { it.start }.thenBy { it.id },
    )

/** One foreground assignment. Keep events and camera frames out of saved state. */
internal class RoomAlerts(private val controller: DisplayController) {
    var events by mutableStateOf(emptyList<RoomAlert>())
        private set
    var offline by mutableStateOf(false)
        private set
    private var api: DisplayAlertApi? = null

    fun dismiss(event: RoomAlert) {
        if (events.firstOrNull() != event) return
        events = events - event
        api?.let { controller.dismiss(it, event) }
    }

    suspend fun frame(event: RoomAlert) = checkNotNull(api).frame(event)

    fun clear() {
        events = emptyList()
        api = null
    }

    fun expire(event: RoomAlert) {
        events = events - event
    }

    suspend fun run(room: Dashboard, options: DisplayPreferences) {
        while (currentCoroutineContext().isActive) {
            try {
                val service = api ?: withContext(Dispatchers.IO) { controller.alerts(room) }
                api = service
                val fresh = service.poll()
                currentCoroutineContext().ensureActive()
                events = fresh.prioritized(Instant.now(), ZoneId.systemDefault(), options)
                    .filterNot(controller::isDismissed)
                offline = false
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                clear()
                offline = true
                if ((e as? StudioHttpError)?.code in listOf(401, 403, 409)) controller.refresh()
            }
            delay(if (offline) 5_000 else 2_000)
        }
    }
}

@Composable
internal fun rememberRoomAlerts(controller: DisplayController, now: ZonedDateTime): RoomAlerts? {
    val room = controller.state.room ?: return null
    val options = controller.state.preferences
    if (!room.alerts || !options.allowAlerts(now.hour)) return null
    val session = controller.session
    val alerts = remember(controller, session, room.pairing_id, room.assignment, options.dayStart, options.nightStart,
        options.quietAlerts, options.alertCamera, now.zone) { RoomAlerts(controller) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(alerts) {
        val job = scope.launch {
            if (controller.session === session) alerts.run(room, options)
        }
        onPauseOrDispose {
            job.cancel()
            alerts.clear()
        }
    }
    // A hanging poll must not extend any occurrence, including a queued one.
    for (event in alerts.events) key(event.id) {
        LaunchedEffect(event) {
            delay(Duration.between(Instant.now(), event.end).toMillis().coerceIn(0, 45_000))
            alerts.expire(event)
        }
    }
    return alerts
}
