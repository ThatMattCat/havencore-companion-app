package ai.havencore.companion.pairing

import kotlinx.serialization.Serializable
import java.time.Instant

/** Saved with the layout, never inherited from a personal wall display or another room. */
@Serializable
internal data class DisplayPreferences(
    val idleMinutes: Int = 5,
    val dayStart: Int = 7,
    val nightStart: Int = 22,
    val dayLevel: Int = 70,
    val nightLevel: Int = 20,
    val hills: Boolean = true,
    val wakeWord: Boolean = false,
    val motion: String? = null,
    val doorbell: String? = null,
    val audio: ReceiverOptions = ReceiverOptions(),
    // Older wakeWord grants only dismiss the clock. Never upgrade them to recording.
    val voice: Boolean = false,
    val handsFree: Boolean = false,
    val followUp: Boolean = false,
    val keepListening: Boolean = false,
    val onlineAnswers: Boolean = false,
    val avatar: Boolean = false,
    val alerts: Boolean = false,
    val alertCamera: Boolean = false,
    val cameraAlerts: Boolean = false,
    val publicPreviews: Boolean = false,
    val quietAlerts: Boolean = true,
    val managementGrant: String? = null,
    val liveCameras: Set<String> = emptySet(),
) {
    fun valid() = (alerts || !alertCamera) && (cameraAlerts || !publicPreviews) &&
        (voice || (!handsFree && !followUp && !onlineAnswers)) && (followUp || !keepListening) &&
        audio.limit in 1..100 &&
        idleMinutes in timeouts && dayStart in 0..23 && nightStart in 0..23 && dayStart != nightStart &&
        dayLevel in 10..100 && nightLevel in 10..100

    private fun daytime(hour: Int) = (hour - dayStart).mod(24) < (nightStart - dayStart).mod(24)

    fun allowAlerts(hour: Int) = (alerts || cameraAlerts) && (!quietAlerts || daytime(hour))

    fun brightness(hour: Int, idle: Boolean): Float {
        val level = if (daytime(hour)) dayLevel else nightLevel
        return level / if (idle) 200f else 100f
    }

    companion object {
        val timeouts = listOf(1, 5, 15, 30, 0)
    }
}

internal val Dashboard.cameraIds get() = dashboard?.tiles.orEmpty().filter {
    cameraId.matches(it.entity_id) && it.actions == listOf("stream")
}.map { it.entity_id }

internal fun DisplayPreferences.retainCameras(room: Dashboard, previousRevision: Long): DisplayPreferences {
    val retained = copy(cameraAlerts = cameraAlerts && room.camera_alerts,
        publicPreviews = publicPreviews && room.camera_alerts && room.camera_previews)
    if (liveCameras.isEmpty()) return retained
    val selected = room.cameraIds.toSet()
    return retained.copy(liveCameras = liveCameras.filterTo(mutableSetOf()) { id ->
        val row = room.entities.singleOrNull { it.entity_id == id } ?: return@filterTo false
        // A skipped publication could have removed and re-added this exact ID.
        // Older agents can establish continuity only across adjacent reads.
        id in selected && when (val since = row.stream_since_revision) {
            null -> room.revision - previousRevision in 0L..1L
            else -> since in 1L..previousRevision
        }
    })
}

internal fun Dashboard.canStream(id: String, options: DisplayPreferences): Boolean {
    val row = entities.singleOrNull { it.entity_id == id } ?: return false
    return revision > 0 && id in cameraIds && id in options.liveCameras &&
        row.camera_mode == "stream" && !row.unavailable && !row.controllable && row.liveActions.isEmpty()
}

internal val Reading.motionSource get() = domain == "binary_sensor" && kind == "motion"
internal val Reading.doorbellSource get() = domain == "automation"

/** A poll is a snapshot. Never treat the initial value or a recovered feed as an event. */
internal fun Dashboard.shouldWake(previous: Dashboard?, prefs: DisplayPreferences, now: Instant): Boolean {
    if (previous == null || previous.assignment != assignment || previous.revision != revision || previous.pairing_id != pairing_id) return false
    fun fresh(id: String?, source: (Reading) -> Boolean): Boolean {
        if (id == null) return false
        val before = previous.entities.singleOrNull { it.entity_id == id } ?: return false
        val after = entities.singleOrNull { it.entity_id == id } ?: return false
        if (!source(before) || !source(after) || after.state != "on" || before.unavailable) return false
        if (prefs.alerts && after.alert_source) return false
        if (after.motionSource && before.state != "off") return false
        return runCatching {
            val trigger = Instant.parse(after.triggered)
            // Automations can have no previous run. last_updated then bounds the first trigger.
            val baseline = Instant.parse(before.triggered ?: before.updated)
            trigger > baseline && trigger <= now && trigger > now.minusSeconds(30)
        }.getOrDefault(false)
    }
    return fresh(prefs.motion) { it.motionSource } || fresh(prefs.doorbell) { it.doorbellSource }
}
