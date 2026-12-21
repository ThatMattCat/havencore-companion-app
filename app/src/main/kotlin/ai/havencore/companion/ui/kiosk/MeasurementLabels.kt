package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R.string as S
import android.content.Context
import android.icu.number.NumberFormatter
import android.icu.number.Precision
import android.icu.util.MeasureUnit
import java.util.Locale

internal fun Context.measurementName(kind: String?): String? {
    val resource = when (kind) {
        "temperature" -> S.grid_temperature
        "humidity" -> S.grid_humidity
        "battery" -> S.grid_battery
        "power" -> S.grid_power
        "energy" -> S.grid_energy
        "current" -> S.grid_current
        "voltage" -> S.grid_voltage
        "carbon_dioxide" -> S.grid_co2
        "illuminance" -> S.grid_illuminance
        "pressure", "atmospheric_pressure" -> S.grid_pressure
        "wind_speed" -> S.grid_wind
        "rainfall", "precipitation" -> S.grid_rain
        else -> return null
    }
    return getString(resource)
}

// TalkBack gets the same rounded quantity with localized unit names, including plurals.
internal fun Context.describe(title: String, reading: Measurement): String? =
    describeQuantity(reading)?.let { getString(S.grid_accessible, title, it) }

internal fun Context.describeQuantity(reading: Measurement, locale: Locale = Locale.getDefault()): String? {
    val unit = when (reading.unit) {
        "°C" -> MeasureUnit.CELSIUS
        "°F" -> MeasureUnit.FAHRENHEIT
        "%" -> MeasureUnit.PERCENT
        "W" -> MeasureUnit.WATT
        "kW" -> MeasureUnit.KILOWATT
        "kWh" -> MeasureUnit.KILOWATT_HOUR
        "V" -> MeasureUnit.VOLT
        "A" -> MeasureUnit.AMPERE
        "ppm" -> MeasureUnit.PART_PER_MILLION
        "lx" -> MeasureUnit.LUX
        "hPa" -> MeasureUnit.HECTOPASCAL
        "mph" -> MeasureUnit.MILE_PER_HOUR
        "km/h" -> MeasureUnit.KILOMETER_PER_HOUR
        "m/s" -> MeasureUnit.METER_PER_SECOND
        "mm" -> MeasureUnit.MILLIMETER
        "in" -> MeasureUnit.INCH
        else -> return null
    }
    val amount = NumberFormatter.withLocale(locale).unit(unit)
        .unitWidth(NumberFormatter.UnitWidth.FULL_NAME)
        .precision(Precision.fixedFraction(reading.number.scale().coerceIn(0, 6)))
        .format(reading.number).toString()
    return when {
        !reading.tiny -> amount
        reading.number.signum() > 0 -> getString(S.grid_less, amount)
        else -> getString(S.grid_more, amount)
    }
}
