package ai.havencore.companion.pairing

import kotlinx.serialization.Serializable
import java.time.Instant
import java.util.UUID

// Never serialize DisplayPreferences onto the wire. Schedule boundaries affect quiet hours.
@Serializable
internal data class Appearance(
    val idle_minutes: Int,
    val hills: Boolean,
    val day_level: Int,
    val night_level: Int,
) {
    init {
        require(idle_minutes in DisplayPreferences.timeouts && day_level in 10..100 && night_level in 10..100)
    }

    fun applyTo(prefs: DisplayPreferences) = prefs.copy(
        idleMinutes = idle_minutes, hills = hills, dayLevel = day_level, nightLevel = night_level,
    )
}

internal fun DisplayPreferences.appearance() = Appearance(idleMinutes, hills, dayLevel, nightLevel)

internal data class PowerReading(val battery: Int? = null, val charging: Boolean? = null)

@Serializable
internal data class DisplayReport(
    val assignment: String,
    val grant_id: String,
    val battery: Int?,
    val charging: Boolean?,
    val reported: Appearance?,
)

@Serializable
internal data class DisplayUpdate(
    val pairing_id: String,
    val assignment: String,
    val grant_id: String,
    val pending: Appearance?,
)

@Serializable
internal data class ManagedDisplay(
    val pairing_id: String,
    val assignment: String,
    val grant_id: String,
    val revision: String,
    val label: String,
    val area_id: String,
    val last_contact: String?,
    val battery: Int?,
    val charging: Boolean?,
    val online: Boolean,
    val reported: Appearance?,
    val pending: Appearance?,
) {
    init {
        for (id in listOf(pairing_id, assignment, grant_id, revision)) require(UUID.fromString(id).toString() == id)
        require(label.isNotBlank() && area_id.isNotBlank())
        require(battery == null || battery in 0..100)
        last_contact?.let(Instant::parse)
        require((last_contact != null) == (reported != null))
        require(reported != null || (!online && pending == null && battery == null && charging == null))
    }
}

@Serializable
internal data class DisplayEdit(
    val assignment: String, val grant_id: String, val revision: String, val settings: Appearance,
)
