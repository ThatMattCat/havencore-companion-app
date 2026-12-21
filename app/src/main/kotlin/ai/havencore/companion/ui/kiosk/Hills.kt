package ai.havencore.companion.ui.kiosk

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path

// A quiet horizon shared by the clock and voice states. Keep the sky clear for captions.
@Composable
internal fun Hills(modifier: Modifier, night: Boolean, low: Boolean = false) {
    val blue = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val ridge = minOf(h * (if (low) .15f else .3f), w * .28f)
        if (night) {
            for ((x, y) in listOf(.09f to .19f, .16f to .24f, .23f to .09f, .84f to .12f, .9f to .31f)) {
                drawCircle(blue.copy(alpha = .5f), ridge * .012f, Offset(w * x, h * y))
            }
        }
        fun hill(left: Float, midLeft: Float, midRight: Float, right: Float, alpha: Float) {
            val path = Path().apply {
                moveTo(0f, h - ridge * left)
                cubicTo(w * .35f, h - ridge * midLeft, w * .58f, h - ridge * midRight, w, h - ridge * right)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(path, blue.copy(alpha = alpha))
        }
        hill(.54f, .32f, 1.38f, .84f, .16f)
        hill(.94f, .96f, .14f, .4f, .28f)
        hill(.15f, .04f, .39f, .66f, .44f)
    }
}
