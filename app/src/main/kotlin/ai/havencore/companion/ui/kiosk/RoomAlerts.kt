package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.net.StudioHttpError
import ai.havencore.companion.pairing.*
import android.app.KeyguardManager
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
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

/** One foreground assignment. */
internal class RoomAlerts(
    private val controller: DisplayController,
    private val room: Dashboard,
    private val options: DisplayPreferences,
    private val unlocked: () -> Boolean,
) {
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

    suspend fun frame(event: RoomAlert): android.graphics.Bitmap {
        fun allowed() = unlocked() && events.firstOrNull() == event &&
            event.eligible(Instant.now(), ZoneId.systemDefault(), options) &&
            room.alert_camera && options.alertCamera
        check(allowed())
        return checkNotNull(api).frame(event).also { check(allowed()) }
    }

    fun clear() {
        events = emptyList()
        api = null
    }

    fun expire(event: RoomAlert) {
        events = events - event
    }

    private suspend fun poll() {
        while (currentCoroutineContext().isActive) {
            val fresh = try {
                val service = api ?: withContext(Dispatchers.IO) { controller.alerts(room) }
                api = service
                val result = service.poll()
                currentCoroutineContext().ensureActive()
                offline = false
                result
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                offline = true
                if ((e as? StudioHttpError)?.code in listOf(401, 403, 409)) {
                    clear()
                    controller.refresh()
                }
                emptyList()
            }
            events = if (!unlocked()) emptyList() else fresh
                .prioritized(Instant.now(), ZoneId.systemDefault(), options).filterNot(controller::isDismissed)
            delay(if (offline) 5_000 else 2_000)
        }
    }

    suspend fun run() = coroutineScope {
        if (!unlocked()) return@coroutineScope
        if (room.alerts && options.alerts) launch { poll() }
        while (isActive) {
            delay(500)
            if (!unlocked()) {
                clear()
                cancel()
            }
        }
    }
}

@Composable
internal fun rememberRoomAlerts(controller: DisplayController, now: ZonedDateTime): RoomAlerts? {
    val room = controller.state.room ?: return null
    val options = controller.state.preferences
    if (!(room.alerts && options.alerts) || !options.allowAlerts(now.hour)) return null
    val session = controller.session
    val lock = LocalContext.current.getSystemService(KeyguardManager::class.java)
    val alerts = remember(controller, session, room.pairing_id, room.assignment, room.alerts, room.alert_camera,
        options.alerts, options.alertCamera, options.quietAlerts, options.dayStart, options.nightStart, now.zone) {
        RoomAlerts(controller, room, options) { !lock.isDeviceLocked && !lock.isKeyguardLocked }
    }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(alerts) {
        val job = scope.launch {
            if (controller.session === session) alerts.run()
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
