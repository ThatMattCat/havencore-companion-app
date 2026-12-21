package ai.havencore.companion.ui.kiosk

import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/** Static layers, generated only on size or palette changes. Coordinates follow the builder's 400-unit sky. */
@Composable
internal fun Panorama(modifier: Modifier, background: Color, scenic: Boolean, stacked: Boolean) {
    val colors = MaterialTheme.colorScheme
    val night = background.luminance() < .5f
    val blue = colors.primary
    val light = if (night) colors.onPrimaryContainer else colors.surface
    val shade = if (night) background else lerp(colors.surface, colors.primaryContainer, .52f)
    val deep = if (night) colors.onPrimary else colors.onPrimaryContainer
    val glow = if (night) light else colors.tertiaryContainer
    val horizon = lerp(blue, glow, if (night) .23f else .92f)
    Spacer(modifier.drawWithCache {
        val w = size.width
        val h = size.height
        val u = h / 400f
        val random = Random(47)
        fun rand() = random.nextFloat()
        val sun = Offset(w * when {
            stacked -> .8f
            scenic -> .55f
            else -> .52f
        }, h * .34f)
        val r = minOf(u * (if (scenic) 54 else 63), w * .064f)

        fun ridge(vararg points: Pair<Float, Int>, trees: Int = 0): Path {
            val path = Path().apply { moveTo(0f, h) }
            val forest = Path()
            for (i in 1..points.lastIndex) {
                val (a, start) = points[i - 1]
                val (b, end) = points[i]
                val steps = ((b - a) * w / maxOf(1f, 3 * u)).toInt().coerceAtLeast(1)
                for (j in 0..steps) {
                    val t = j.toFloat() / steps
                    val x = w * (a + t * (b - a))
                    val y = u * (start + t * (end - start) + 2 * sin(x / u * .14f) + rand() * 4)
                    path.lineTo(x, y)
                    if (trees == 0 || rand() < .3f) continue
                    val seed = rand()
                    val height = trees * u * (.12f + seed * seed) * minOf(1f, abs(x - sun.x) * 2.3f / w)
                    val dx = height * .17f
                    forest.apply {
                        moveTo(x, y - height)
                        lineTo(x + dx * .65f, y - height * .36f)
                        lineTo(x + dx * .28f, y - height * .45f)
                        lineTo(x + dx, y + 4 * u)
                        lineTo(x - dx, y + 4 * u)
                        lineTo(x - dx * .28f, y - height * .45f)
                        lineTo(x - dx * .65f, y - height * .36f)
                        close()
                    }
                }
            }
            path.lineTo(w, h)
            path.close()
            path.addPath(forest)
            return path
        }
        val far = ridge(0f to 220, .18f to 164, .29f to 222, .34f to 195, .41f to 243,
            .51f to 209, .64f to 260, .73f to 221, .84f to 164, .92f to 218, 1f to 178)
        val hills = ridge(0f to 232, .15f to 208, .28f to 243, .35f to 221, .45f to 257,
            .49f to 241, .59f to 272, .74f to 254, .86f to 196, 1f to 223)
        val shore = ridge(0f to 188, .15f to 234, .36f to 230, .52f to 274, .68f to 287,
            .8f to 260, 1f to 180, trees = 12)
        val pines = ridge(0f to 172, .18f to 220, .36f to 261, .54f to 311, .59f to 316,
            .63f to 419, .71f to 419, .76f to 322, .89f to 271, 1f to 210, trees = 32)
        val near = ridge(0f to 226, .28f to 280, .49f to 336, .61f to 364, .63f to 410,
            .76f to 410, .8f to 359, .91f to 310, 1f to 260, trees = 76)
        val stars = List(if (night) (w / u / 7).toInt() else 0) { Offset(rand() * w, rand() * .59f * h) }
        val reflection = List(90) { Offset(sun.x + (rand() - .5f) * r * 2, h * (.72f + rand() * .26f)) }
        val sky = Brush.verticalGradient(listOf(if (night) background else lerp(blue, light, .55f),
            lerp(colors.primaryContainer, blue, .18f), horizon), endY = h * .62f)
        val lake = Brush.verticalGradient(listOf(lerp(blue, light, .42f), deep), startY = h * .72f)
        val mist = Brush.radialGradient(listOf(light, glow.copy(.55f), glow.copy(0f)), sun, r * 5f)
        val pearl = Brush.radialGradient(listOf(light, lerp(light, glow, .6f), if (night) blue else glow),
            sun - Offset(r * .3f, r * .3f), r * 1.4f)
        val wash = Brush.horizontalGradient(listOf(shade, shade.copy(.79f), shade.copy(0f)), endX = w * (if (stacked) .8f else .51f))
        val fade = Brush.verticalGradient(listOf(background.copy(0f), background), startY = h * .76f)
        onDrawBehind {
            drawRect(sky)
            stars.forEachIndexed { i, point ->
                drawCircle(light, u * (if (i % 15 == 0) 2f else 1f), point, alpha = .72f)
            }
            drawRect(mist)
            drawCircle(pearl, r, sun)
            if (night) {
                drawCircle(blue, r * .14f, sun - Offset(.58f, .34f) * r, alpha = .5f)
                drawCircle(blue, r * .19f, sun + Offset(.51f, .49f) * r, alpha = .5f)
            }
            drawPath(far, lerp(blue, deep, .15f))
            drawPath(hills, lerp(blue, deep, .35f))
            drawPath(shore, lerp(blue, deep, .57f))
            drawRect(lake, Offset(0f, .72f * h), Size(w, h * .28f))
            reflection.forEach { drawLine(light, it, it + Offset(r * .44f, 0f), u, alpha = .22f) }
            drawPath(pines, lerp(blue, deep, .83f))
            drawPath(near, lerp(deep, background, .13f))
            drawRect(wash)
            drawRect(fade)
        }
    })
}
