package ai.havencore.companion.pairing

import kotlinx.serialization.Serializable
import java.time.Instant
import kotlin.math.abs

internal fun displayActions(domain: String) = when (domain) {
    "light" -> listOf("power", "brightness")
    "fan" -> listOf("power", "speed")
    "switch" -> listOf("power")
    "climate" -> listOf("target")
    else -> emptyList()
}

private fun legacyActions(domain: String) = when (domain) {
    "light" -> listOf("power")
    "climate" -> listOf("target")
    else -> emptyList()
}

@Serializable
internal data class Dashboard(
    val pairing_id: String,
    val assignment: String,
    val area_id: String,
    val room: String,
    val entities: List<Reading>,
    val alerts: Boolean = false,
    val alert_camera: Boolean = false,
    val revision: Long = 0,
    val dashboard: LayoutDocument? = null,
    val management: String? = null,
    val camera_alerts: Boolean = false,
    val camera_previews: Boolean = false,
    val voice_chat: Boolean = false,
) {
    fun grants(row: Reading): List<String> = if (dashboard == null) legacyActions(row.domain)
        else dashboard.tiles.singleOrNull { it.entity_id == row.entity_id }?.actions.orEmpty()

    fun checkAccess(row: Reading) {
        val allowed = grants(row)
        if (row.domain == "camera") {
            check(cameraId.matches(row.entity_id) && allowed == listOf("stream"))
            check(!row.controllable && row.liveActions.isEmpty())
            return
        }
        check(allowed.distinct() == allowed && displayActions(row.domain).containsAll(allowed))
        check(allowed.containsAll(row.liveActions) && row.controllable == row.liveActions.isNotEmpty())
    }
}

@Serializable
internal data class Reading(
    val entity_id: String,
    val name: String,
    val state: String,
    val updated: String? = null,
    val controllable: Boolean = false,
    val unit: String? = null,
    val current: Double? = null,
    val target: Double? = null,
    val minimum: Double? = null,
    val maximum: Double? = null,
    val step: Double? = null,
    val brightness: Int? = null,
    val title: String? = null,
    val triggered: String? = null,
    val kind: String? = null,
    val area_id: String? = null,
    val area_name: String? = null,
    val device_name: String? = null,
    val device_class: String? = null,
    val alert_source: Boolean = false,
    val actions: List<String>? = null,
    val speed: Int? = null,
    val speed_count: Int? = null,
    val camera_mode: String? = null,
    val stream_since_revision: Long? = null,
) {
    val domain get() = entity_id.substringBefore('.')
    val unavailable get() = state in listOf("unknown", "unavailable", "stale")
    // Older feeds had one boolean. It must never imply speed, brightness or new power grants.
    val liveActions get() = actions ?: if (controllable) legacyActions(domain) else emptyList()
    val level get() = when (domain) {
        "fan" -> speed
        "light" -> brightness
        else -> null
    }
    val levelCount get() = if (domain == "light") 100 else speed_count?.takeIf { it in 2..100 } ?: 0

    fun can(action: String): Boolean {
        if (!controllable || unavailable || updated.isNullOrEmpty() ||
            action !in displayActions(domain) || action !in liveActions) return false
        return when (action) {
            "power" -> state == "on" || state == "off"
            "brightness", "speed" -> state == "on" && level in 1..100 && levelCount > 0
            "target" -> state in listOf("heat", "cool", "auto") && step != null && step > 0 &&
                minimum != null && maximum != null && target != null && target in minimum..maximum
            else -> false
        }
    }
    val writable get() = liveActions.any(::can)

    fun levelCommand(room: Dashboard, percent: Int): DisplayCommand? {
        val action = if (domain == "fan") "speed" else "brightness"
        if (action !in room.grants(this) || !can(action) || percent == level ||
            percent !in 1..100 || levelAt(positionOf(percent)) != percent) return null
        return DisplayCommand(room.assignment, entity_id, updated!!, room.revision,
            brightness = percent.takeIf { domain == "light" }, speed = percent.takeIf { domain == "fan" })
    }

    // HA truncates the percentage of each ordered speed. Round up to recover its index.
    fun positionOf(percent: Int) = (percent * levelCount + 99) / 100
    fun levelAt(position: Int) = position * 100 / levelCount

    fun command(room: Dashboard, direction: Int = 0): DisplayCommand? {
        val action = if (domain == "climate") "target" else "power"
        if (action !in room.grants(this)) return null
        return command(room.assignment, direction)?.copy(revision = room.revision)
    }

    fun command(assignment: String, direction: Int = 0): DisplayCommand? {
        if (can("power")) return DisplayCommand(assignment, entity_id, updated!!, power = state != "on")
        if (!can("target") || direction != 1 && direction != -1) return null
        val next = target!!.toBigDecimal() + step!!.toBigDecimal() * direction.toBigDecimal()
        if (next.toDouble() !in minimum!!..maximum!!) return null
        return DisplayCommand(assignment, entity_id, updated!!, target = next.toDouble())
    }
}

@Serializable
internal data class DisplayCommand(
    val assignment: String,
    val entity_id: String,
    val expected_updated: String,
    val revision: Long = 0,
    val power: Boolean? = null,
    val target: Double? = null,
    val brightness: Int? = null,
    val speed: Int? = null,
    val expected_area: String? = null,
) {
    fun confirmedBy(result: DisplayResult): Boolean {
        val row = result.entity
        if (result.outcome != "confirmed" || row.entity_id != entity_id || row.unavailable) return false
        if (!runCatching { Instant.parse(row.updated).isAfter(Instant.parse(expected_updated)) }.getOrDefault(false)) {
            return false
        }
        return when {
            power != null -> row.state == (if (power) "on" else "off")
            speed != null -> row.can("speed") && row.speed == speed
            brightness != null -> row.can("brightness") && row.brightness == brightness
            else -> row.can("target") && target != null && row.target != null && abs(row.target - target) < 0.00001
        }
    }
}

@Serializable
internal data class DisplayResult(val outcome: String, val entity: Reading)
