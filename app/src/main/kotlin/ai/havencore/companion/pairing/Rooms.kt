package ai.havencore.companion.pairing

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.format.DateTimeParseException

@Serializable
internal data class RoomInventory(val areas_available: Boolean, val entities: List<HomeEntity>, val source_area: String? = null)

@Serializable
internal data class HomeEntity(
    val entity_id: String,
    val name: String,
    val state: String,
    val area_id: String? = null,
    val area: String? = null,
    val updated: String? = null,
    val last_changed: String? = null,
    val last_triggered: String? = null,
    val unit: String? = null,
    val controllable: Boolean = false,
    val dimmable: Boolean = false,
    val brightness_pct: Int? = null,
    val speed_control: Boolean = false,
    val power_control: Boolean = false,
    val speed_count: Int? = null,
    val percentage: Int? = null,
) {
    val domain get() = entity_id.substringBefore('.')
    val title get() = name.ifBlank { entity_id }
    val adjustable get() = domain == "light" && dimmable || domain == "fan" && speed_control
    val level get() = when (domain) {
        "light" -> brightness_pct
        "fan" -> percentage
        else -> null
    }
    val canChange get() = controllable && (power_control || adjustable) && !updated.isNullOrBlank() &&
        (state == "on" || state == "off") && domain in listOf("light", "switch", "fan")
}

@Serializable
internal data class HomeCommand(
    val entity_id: String,
    val expected_updated: String,
    val state: String,
    val brightness_pct: Int? = null,
    val percentage: Int? = null,
    val expected_area: String? = null,
    val local_room: Boolean = false,
) {
    fun confirmedBy(result: HomeResult): Boolean {
        val actual = result.entity
        val updated = actual.updated ?: return false
        val fresh = try {
            Instant.parse(updated).isAfter(Instant.parse(expected_updated))
        } catch (_: DateTimeParseException) {
            false
        }
        return fresh && result.outcome == "confirmed" && actual.entity_id == entity_id &&
            actual.state == state && (brightness_pct == null || actual.brightness_pct == brightness_pct) &&
            (percentage == null || actual.percentage == percentage)
    }
}

@Serializable
internal data class HomeResult(val outcome: String, val entity: HomeEntity)

internal class RoomError(val status: Int) : Exception()
