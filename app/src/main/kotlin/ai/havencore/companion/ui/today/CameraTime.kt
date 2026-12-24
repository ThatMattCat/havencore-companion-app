package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource as label
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun faceTime(iso: String) = iso.asInstant()?.let { cameraTimestamp(it, FormatStyle.SHORT) }
    ?: label(S.today_time_unknown)

internal fun cameraTimestamp(instant: Instant, style: FormatStyle): String {
    val local = instant.atZone(ZoneId.systemDefault())
    // Keep a day period with the clock and preserve localized date order.
    val time = DateTimeFormatter.ofLocalizedTime(style).format(local)
    return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, style).format(local)
        .replace(time, time.replace(' ', '\u00a0'))
}
