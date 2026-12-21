package ai.havencore.companion.ui.kiosk

import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser

// The builder's 48-unit line drawings. Reuse the paths across all tiles and sizes.
private fun outline(data: String) = PathParser().parsePathString(data).toPath()
private val bulb = outline("M18 32C18 27 12 26 12 19A12 12 0 0 1 36 19C36 26 30 27 30 32Z")
private val filament = outline("M18 37h12m-10 5h8m-4-10V22m-4-3 4 3 4-3")
private val rays = outline("M24 1v2M7 6l2 2m30 0 2-2M3 19h3m36 0h3M7 31l3-2m28 0 3 2")
private val blade = outline("M20 22C14 17 13 7 24 4c6-2 13 3 10 8-2 3-7 2-9 8")
private val rocker = outline("M16 4h16q8 0 8 8v24q0 8-8 8H16q-8 0-8-8V12q0-8 8-8Z" +
    "M19 11h10q4 0 4 4v18q0 4-4 4H19q-4 0-4-4V15q0-4 4-4Z")
private val lever = outline("M15 22h18v11q0 4-4 4H19q-4 0-4-4ZM22 30h4")
private val thermometer = outline("M18 26V10a6 6 0 0 1 12 0v16a10 10 0 1 1-12 0ZM24 17v17m12-22h4m-4 7h2")
private val droplet = outline("M24 4C21 11 10 21 10 29a14 14 0 0 0 28 0C38 21 27 11 24 4ZM17 29q0 7 7 7")
private val bolt = outline("M27 4 9 28h13l-2 16 19-25H25Z")
private val door = outline("M5 43h38M10 43V9a4 4 0 0 1 4-4h20a4 4 0 0 1 4 4v34M16 43V11h16v32M26 27h1.5")

@Composable
internal fun TileIcon(kind: TileKind, on: Boolean, ink: Color, modifier: Modifier) {
    val icon = when (kind) {
        TileKind.Weather -> Icons.Rounded.Cloud
        TileKind.Camera -> Icons.Rounded.Videocam
        TileKind.Player -> Icons.Rounded.MusicNote
        TileKind.Automation -> Icons.Rounded.Schedule
        TileKind.Battery -> Icons.Rounded.BatteryStd
        TileKind.Other, TileKind.Sensor -> Icons.Rounded.Sensors
        else -> null
    }
    if (icon != null) return Icon(icon, null, modifier, tint = ink)
    Canvas(modifier) {
        val stroke = Stroke(2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun line(path: Path, fill: Float = 0f) {
            if (fill > 0f) drawPath(path, ink, alpha = fill)
            drawPath(path, ink, style = stroke)
        }
        scale(size.minDimension / 48, pivot = Offset.Zero) {
            when (kind) {
                TileKind.Light -> {
                    line(bulb, if (on) .25f else .06f)
                    line(filament)
                    if (on) line(rays)
                }
                TileKind.Fan -> {
                    repeat(3) { rotate(120f * it, Offset(24f, 24f)) { line(blade, .25f) } }
                    drawCircle(ink, 4f, Offset(24f, 24f), style = stroke)
                }
                TileKind.Switch -> {
                    line(rocker)
                    rotate(if (on) 180f else 0f, Offset(24f, 24f)) { line(lever, .24f) }
                }
                TileKind.Climate, TileKind.Temperature -> {
                    line(thermometer)
                    drawCircle(ink, 3f, Offset(24f, 34f))
                }
                TileKind.Humidity -> line(droplet, .12f)
                TileKind.Power -> line(bolt, .14f)
                TileKind.Door -> line(door)
                else -> Unit
            }
        }
    }
}
