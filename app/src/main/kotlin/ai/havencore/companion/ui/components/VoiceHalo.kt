package ai.havencore.companion.ui.components

import ai.havencore.companion.ui.theme.HavenTokens
import android.animation.ValueAnimator
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke

/** Open ring shared by the mic and player. Leave space in the center for the control. */
@Composable
internal fun VoiceHalo(modifier: Modifier, level: Float = 0f) {
    val color = MaterialTheme.colorScheme.primary
    val strength by animateFloatAsState(
        if (ValueAnimator.areAnimatorsEnabled()) level.coerceIn(0f, 1f) else 0f,
        tween(HavenTokens.Motion.Instant), label = "voice-level")
    Canvas(modifier) {
        val width = size.minDimension * (0.035f + strength * 0.025f)
        val inset = width / 2
        drawArc(color.copy(alpha = 0.6f + strength * 0.4f), -62f, 304f, false,
            topLeft = Offset(inset, inset), size = Size(size.width - width, size.height - width),
            style = Stroke(width, cap = StrokeCap.Round))
        drawCircle(color, width * 0.8f, Offset(center.x, width))
    }
}
