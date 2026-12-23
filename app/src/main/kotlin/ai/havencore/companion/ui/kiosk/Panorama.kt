package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R
import ai.havencore.companion.ui.theme.HavenDarkColors
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Radius
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/** Frame the lake between the clock and controls, even in the 72 dp header. */
@Composable
internal fun Panorama(modifier: Modifier, background: Color, centered: Boolean, stacked: Boolean) {
    val art = ImageBitmap.imageResource(R.drawable.lake_night)
    val night = HavenDarkColors
    Spacer(modifier.drawWithCache {
        val w = size.width
        val h = size.height
        val sky = night.onPrimary
        // The horizon is 76% down the original. Keep the cabins and their reflections
        // in frame, extending the aurora into the margins of panoramic layouts.
        val aspect = art.width.toFloat() / art.height
        val width = maxOf(w * .42f, h * 3.55f).coerceAtMost(w).coerceAtLeast(h * aspect)
        val center = if (centered) .5f else .43f
        val height = width / aspect
        val left = if (width >= w) (w - width) / 2 else (center * w - width / 2).coerceIn(0f, w - width)
        val top = (h - height) * .76f
        val position = IntOffset(left.roundToInt(), top.roundToInt())
        val frame = IntSize(width.roundToInt(), height.roundToInt())
        val clear = sky.copy(alpha = 0f)
        val mask = Brush.horizontalGradient(
            0f to sky, .15f to sky.copy(alpha = .75f), .36f to clear,
            .82f to clear, .92f to sky.copy(alpha = .36f), 1f to sky,
            startX = left, endX = left + width,
        )
        val contrast = if (stacked) Brush.verticalGradient(
            0f to night.scrim.copy(alpha = .26f), .55f to night.scrim.copy(alpha = .56f), .79f to clear,
        ) else Brush.horizontalGradient(
            0f to night.scrim.copy(alpha = .48f), (center - .13f) to night.scrim.copy(alpha = .50f),
            center to clear, 1f to clear,
        )
        val moon = Offset(left + width * .5f, h * .29f)
        val radius = h * .081f
        val halo = Brush.radialGradient(listOf(night.onPrimaryContainer.copy(.65f), clear), moon, radius * 3.8f)
        val disc = Brush.radialGradient(listOf(night.onSurface, night.onPrimaryContainer),
            moon - Offset(radius * .3f, radius * .4f), radius * 1.6f)
        val edge = Brush.verticalGradient(listOf(clear, background.copy(alpha = .24f)), startY = h * .86f)
        // Only sample the star field above the first peaks. Never repeat a ridge at the edges.
        val stars = IntSize(art.width, (art.height * .16f).roundToInt())
        val skyScale = maxOf(w / stars.width, h / stars.height)
        val skySize = IntSize((stars.width * skyScale).roundToInt(), (stars.height * skyScale).roundToInt())
        onDrawBehind {
            clipRect {
                drawRect(sky)
                drawImage(art, dstOffset = position, dstSize = frame)
                drawRect(mask)
                drawImage(art, srcSize = stars, dstSize = skySize, alpha = .42f, blendMode = BlendMode.Screen)
                if (!stacked) {
                    drawCircle(halo, radius * 3.8f, moon)
                    drawCircle(disc, radius, moon)
                }
                drawRect(contrast)
                drawRect(edge)
            }
        }
    })
}

/** Keep the controls on a stable surface over the changing mountain crop. */
@Composable
internal fun HeaderControls(illustrated: Boolean, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = Radius.pill,
        color = colors.surface.copy(alpha = if (illustrated) .87f else .96f),
        contentColor = colors.onSurface,
        border = if (illustrated) BorderStroke(Layout.Border, HavenDarkColors.onSurface.copy(.3f)) else null,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) { content() }
    }
}
