package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.Cell
import ai.havencore.companion.pairing.LayoutDocument
import ai.havencore.companion.pairing.Reading
import ai.havencore.companion.pairing.Tile
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

internal enum class TileGroup(val title: Int) {
    All(S.grid_all), Readings(S.grid_readings), Lights(S.room_lights), Climate(S.grid_climate),
    Fans(S.room_fans), Switches(S.room_switches), Cameras(S.camera_list), Other(S.grid_other),
}

/** Presentation and supported interactions. A tile can only narrow a live grant. */
internal enum class TileKind(
    val group: TileGroup = TileGroup.Readings, val rows: Int = 1,
) {
    Temperature, Humidity, Power, Battery, Door, Weather, Sensor,
    Light(TileGroup.Lights, 2), Climate(TileGroup.Climate, 2),
    Fan(TileGroup.Fans, 2), Switch(TileGroup.Switches, 2),
    Camera(TileGroup.Cameras, 3), Player(TileGroup.Other), Automation(TileGroup.Other), Other(TileGroup.Other);

    companion object {
        private val domains = mapOf(
            "light" to Light, "climate" to Climate, "fan" to Fan, "switch" to Switch,
            "weather" to Weather, "media_player" to Player, "automation" to Automation,
            "camera" to Camera,
        )
        private val sensors = mapOf(
            "temperature" to Temperature, "humidity" to Humidity, "power" to Power,
            "energy" to Power, "battery" to Battery,
        )

        fun resolve(row: Reading) = when (row.domain) {
            "sensor" -> sensors[row.device_class] ?: when (row.unit) {
                "°F", "°C" -> Temperature
                "W", "kW", "kWh" -> Power
                else -> Sensor
            }
            "binary_sensor" -> when (row.kind ?: row.device_class) {
                "door", "opening", "garage_door", "window" -> Door
                else -> Sensor
            }
            else -> domains[row.domain] ?: Other
        }
    }
}

internal data class DeviceTile(
    val tile: Tile, val row: Reading, val title: String, val duplicate: Boolean,
) {
    val kind = TileKind.resolve(row)
    val reading = if (row.domain == "sensor" && !row.unavailable) {
        row.state.toBigDecimalOrNull()?.takeIf { it.scale() in -300..300 }?.let {
            measurement(it, row.unit, row.device_class, tile.precision)
        }
    } else null
    val controls = if (tile.entity_id == row.entity_id) tile.actions.filter(row::can) else emptyList()
    val writable = controls.isNotEmpty()
}

/** Resolve before filtering. Channel, real area and ordinal only appear for collisions. */
internal fun LayoutDocument.devices(
    readings: List<Reading>, unnamed: String, measurement: (String?) -> String? = { null },
): List<DeviceTile> {
    val byId = readings.associateBy { it.entity_id }
    val rows = tiles.map { byId[it.entity_id] ?: Reading(it.entity_id, unnamed, "unavailable") }
    fun String?.usable() = this?.trim()?.takeIf { it.isNotEmpty() }
    fun channel(row: Reading) = row.name.usable()?.takeUnless { it == row.entity_id }
    val names = tiles.mapIndexed { i, tile ->
        tile.label.usable() ?: rows[i].device_name.usable() ?: channel(rows[i]) ?: unnamed
    }
    fun collisions(labels: List<String>) = labels.indices.groupBy { labels[it].lowercase() }
        .values.filter { it.size > 1 }.flatten().toSet()

    val siblings = collisions(names)
    val channels = names.mapIndexed { i, name ->
        if (i !in siblings) return@mapIndexed name
        val detail = channel(rows[i])?.takeUnless { name.equals(it, true) } ?: measurement(rows[i].device_class)
        when {
            detail == null || name.equals(detail, true) -> name
            detail.startsWith("$name ", true) -> detail
            else -> "$name · $detail"
        }
    }
    val matching = collisions(channels)
    val located = channels.mapIndexed { i, name ->
        val area = rows[i].area_name.usable()
        if (i in matching && area != null) "$name · $area" else name
    }
    val unresolved = collisions(located)
    val used = located.mapTo(mutableSetOf()) { it.lowercase() }
    return tiles.mapIndexed { i, tile ->
        var title = located[i]
        if (i in unresolved) {
            var ordinal = 1
            do { title = "${located[i]} · ${ordinal++}" } while (!used.add(title.lowercase()))
        }
        DeviceTile(tile, rows[i], title, i in unresolved)
    }
}

/** Pack a filter independently. When appending tiles keep the saved prefix in place. */
internal fun placeTiles(
    devices: List<DeviceTile>, columns: Int, filtered: Boolean, adding: Boolean = false,
): Map<String, Cell> {
    var occupied = Occupancy(columns)
    val saved = mutableMapOf<String, Cell>()
    if (!filtered) {
        for (item in devices) {
            val cell = item.tile.grids[columns.toString()] ?: break
            if (!occupied.reserve(item.tile.entity_id, cell)) break
            saved[item.tile.entity_id] = cell
        }
        if (saved.size == devices.size) return saved
        if (!adding) {
            saved.clear()
            occupied = Occupancy(columns)
        }
    }
    return devices.associate { item ->
        val id = item.tile.entity_id
        val width = minWidth(id, columns)
        val height = minHeight(id)
        // On a nearly full grid the remaining gaps may be single cells.
        val cell = saved[id] ?: (occupied.free(width, maxOf(item.kind.rows, height))
            ?: checkNotNull(occupied.free(width, height))).also { check(occupied.reserve(id, it)) }
        id to cell
    }
}

internal fun sensorDigits(kind: String?, unit: String?, hint: Int? = null): Int = when {
    kind in setOf("temperature", "humidity", "battery", "brightness", "fan_percentage",
        "carbon_dioxide", "illuminance") || unit in setOf("°C", "°F", "lx", "W", "hPa") -> 0
    kind in setOf("precipitation", "rainfall") && unit == "in" -> 2
    kind in setOf("wind_speed", "voltage") || unit == "V" ||
        kind in setOf("precipitation", "rainfall") && unit == "mm" -> 1
    kind == "current" || unit in setOf("A", "kW", "kWh") -> 2
    else -> hint?.coerceIn(0, 6) ?: 2
}

/** Formatting is one way. Commands always use Reading.target and Reading.step directly. */
internal fun measurement(
    value: BigDecimal, unit: String?, kind: String?, precision: Int? = null,
    hint: Int? = null, exact: Boolean = false,
): Measurement {
    val digits = if (exact) value.stripTrailingZeros().scale().coerceAtLeast(0)
        else precision?.coerceIn(0, 6) ?: sensorDigits(kind, unit, hint)
    val rounded = value.setScale(digits, RoundingMode.HALF_UP)
    val tiny = value.signum() != 0 && rounded.signum() == 0
    val number = when {
        tiny -> BigDecimal.valueOf(value.signum().toLong(), digits)
        precision != null && !exact -> rounded
        else -> rounded.stripTrailingZeros()
    }
    return Measurement(number, unit, tiny)
}

internal data class Measurement(val number: BigDecimal, val unit: String?, val tiny: Boolean) {
    fun display(locale: Locale = Locale.getDefault()): String {
        val format = if (unit == "%") NumberFormat.getPercentInstance(locale) else NumberFormat.getNumberInstance(locale)
        format.isGroupingUsed = false
        format.maximumFractionDigits = number.scale().coerceAtLeast(0)
        format.minimumFractionDigits = format.maximumFractionDigits
        val prefix = if (!tiny) "" else if (number.signum() > 0) "<" else ">"
        val digits = prefix + format.format(if (unit == "%") number.movePointLeft(2) else number)
        return when {
            unit.isNullOrBlank() || unit == "%" -> digits
            unit.startsWith("°") -> digits + unit
            else -> "$digits $unit"
        }
    }
}

internal fun formatReading(
    value: BigDecimal, unit: String?, kind: String?, precision: Int? = null,
    locale: Locale = Locale.getDefault(), hint: Int? = null, exact: Boolean = false,
) = measurement(value, unit, kind, precision, hint, exact).display(locale)
