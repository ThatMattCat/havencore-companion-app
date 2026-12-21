package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.ui.theme.HavenTokens.Motion
import ai.havencore.companion.voice.avatar.AvatarPhase
import ai.havencore.companion.voice.avatar.MouthShape
import android.animation.ValueAnimator
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.testTag
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

internal enum class MoonExpression(val smile: Float) {
    Neutral(.35f), Thinking(.05f), Happy(1f), Concerned(-.5f), Sad(-1f)
}

// Only the room voice cues belong here. Captions and room data stay in the panel.
internal data class MoonFace(
    val phase: AvatarPhase = AvatarPhase.Idle,
    val expression: MoonExpression = MoonExpression.Neutral,
    val mouth: MouthShape = MouthShape.Closed,
)

@Composable
internal fun KioskAvatar(face: MoonFace, modifier: Modifier, level: Float = 0f, drift: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val art = remember(colors) { MoonArt(colors) }
    val motion = ValueAnimator.areAnimatorsEnabled()
    val listening = if (face.phase == AvatarPhase.Listening) 1f else 0f
    val thinking = if (face.phase == AvatarPhase.Thinking) 1f else 0f
    val smile = face.expression.smile
    val attention = if (motion) animateFloatAsState(listening, tween(Motion.Standard), label = "listen") else null
    val gaze = if (motion) animateFloatAsState(thinking, tween(Motion.Slow), label = "look up") else null
    val mood = if (motion) animateFloatAsState(smile, tween(Motion.Standard), label = "smile") else null
    val peak = if (motion) animateFloatAsState(level, tween(Motion.Instant), label = "mic") else null
    val idle = if (motion && drift && face.phase == AvatarPhase.Idle) {
        rememberInfiniteTransition(label = "Selene").animateFloat(0f, 1f,
            infiniteRepeatable(tween(Motion.MoonDrift, easing = LinearEasing)), label = "float")
    } else null

    // Read the animation clock at draw time. Neither the clock nor the captions
    // need to recompose on every frame of a blink.
    Canvas(modifier.testTag("kioskMoon")) {
        val unit = size.minDimension / 320f
        if (unit <= 0f) return@Canvas
        val cycle = idle?.value ?: 0f
        val bob = sin(cycle * 2 * PI).toFloat()
        val blink = (1f - abs(cycle - .64f) * Motion.MoonDrift / Motion.Instant).coerceAtLeast(0f)
        val lift = attention?.value ?: listening
        val look = gaze?.value ?: thinking
        val expression = mood?.value ?: smile
        val tilt = -5f * (expression - MoonExpression.Neutral.smile) - 6f * look + bob
        withTransform({
            translate(center.x, center.y)
            scale(unit, unit, Offset.Zero)
            translate(0f, -5f * bob - 4f * lift)
        }) {
            with(art) {
                halo(lift, peak?.value ?: 0f)
                rotate(tilt, Offset.Zero) {
                    disk(lift)
                    translate(10f * look, -16f * look) {
                        eye(-1f, lift, look, expression, blink)
                        eye(1f, lift, look, expression, blink)
                        lips(expression, if (motion) face.mouth else MouthShape.Closed)
                    }
                }
            }
        }
    }
}

// Brushes and paths share a centered 320-unit canvas across all three sizes.
private class MoonArt(colors: ColorScheme) {
    private val night = colors.background.luminance() < .5f
    private val pearl = if (night) colors.inverseSurface else colors.surface
    // Dynamic palettes can put light content on a dark primary container even
    // by day. Keep the moon light and its features dark in either polarity.
    private val blue = if (night) colors.inversePrimary else colors.primary
    private val ice = when {
        night -> colors.primary
        colors.primaryContainer.luminance() > .5f -> colors.primaryContainer
        else -> lerp(pearl, blue, .2f)
    }
    private val ink = when {
        night -> colors.onPrimary
        colors.onPrimaryContainer.luminance() < .15f -> colors.onPrimaryContainer
        else -> colors.onSurface
    }
    private val lilac = lerp(ice, if (night) colors.error else colors.errorContainer, .28f)
    private val light = if (night) ice else blue
    private val glow = Brush.radialGradient(
        0f to light.copy(alpha = .6f), .59f to light.copy(alpha = .35f),
        1f to light.copy(alpha = 0f), center = Offset.Zero, radius = 150f)
    private val stone = Brush.radialGradient(
        0f to pearl, .45f to lerp(pearl, ice, .25f), .71f to ice,
        .83f to lilac, .95f to lerp(blue, lilac, .49f), 1f to ice,
        center = Offset(-37f, -46f), radius = 160f)
    private val rim = Brush.linearGradient(
        listOf(light, if (night) pearl else lerp(lilac, blue, .49f), light),
        Offset(-96f, -80f), Offset(66f, 119f))
    private val crescent = Path().apply {
        moveTo(-69f, -108f)
        cubicTo(-215f, -15f, -66f, 215f, 88f, 90f)
        cubicTo(-62f, 197f, -194f, -8f, -69f, -108f)
    }
    private val star = Path().apply {
        moveTo(0f, -1.2f)
        quadraticTo(.1f, -.1f, .85f, 0f)
        quadraticTo(.1f, .1f, 0f, 1.2f)
        quadraticTo(-.1f, .1f, -.85f, 0f)
        quadraticTo(-.1f, -.1f, 0f, -1.2f)
    }
    private val iris = Brush.verticalGradient(listOf(ink, ink, blue, ice), -16f, 21f)
    private val pit = Brush.verticalGradient(listOf(lerp(blue, ice, .35f), ice), -1f, 1f)
    private val cheek = Brush.radialGradient(listOf(lilac, lilac.copy(alpha = 0f)), Offset.Zero, 1f)
    private val line = Path()
    private val pen = Stroke(4f, cap = StrokeCap.Round, join = StrokeJoin.Round)

    private fun DrawScope.spark(x: Float, y: Float, radius: Float) {
        translate(x, y) { scale(radius, pivot = Offset.Zero) { drawPath(star, light) } }
    }

    fun DrawScope.halo(lift: Float, level: Float) {
        val brightness = .48f + lift * (.22f + level * .3f)
        drawCircle(glow, 150f, Offset.Zero, alpha = brightness)
        drawPath(crescent, rim)
        drawCircle(light, 3.3f, Offset(-59f, -113f))
        spark(93f, -81f, 12f + level * 4f)
        spark(115f, -60f, 6f)
        drawCircle(light, 1.9f, Offset(110f, -100f))
        spark(-109f, 91f, 8f)
    }

    private fun DrawScope.crater(x: Float, y: Float, radius: Float, angle: Float) {
        withTransform({
            translate(x, y)
            rotate(angle, Offset.Zero)
            scale(radius * .68f, radius, Offset.Zero)
        }) {
            drawCircle(pearl, 1f, Offset(0f, .14f), alpha = .33f)
            drawCircle(pit, 1f, Offset.Zero, alpha = .74f)
        }
    }

    fun DrawScope.disk(lift: Float) {
        drawCircle(stone, 100f, Offset.Zero)
        drawCircle(pearl, 100f, Offset.Zero, alpha = .24f * lift)
        drawCircle(if (night) pearl else blue.copy(alpha = .4f), 100f, Offset.Zero, style = Stroke(1.25f))
        crater(-69f, -39f, 10f, 29f)
        crater(-55f, -54f, 4f, 45f)
        crater(-62f, -21f, 3f, 18f)
        crater(70f, 37f, 12f, 26f)
        crater(53f, 51f, 5f, 45f)
        crater(76f, 17f, 4f, 10f)
    }

    fun DrawScope.eye(side: Float, lift: Float, look: Float, smile: Float, blink: Float) {
        translate(side * 33f, 2f) {
            translate(7f * side, 23f) {
                scale(17f, 8f, Offset.Zero) { drawCircle(cheek, 1f, Offset.Zero, alpha = .74f) }
            }
            val worry = (-smile).coerceAtLeast(0f)
            if (worry > 0f) {
                line.reset()
                line.moveTo(-side * 10f, -26f)
                line.quadraticTo(0f, -25f, side * 8f, -18f)
                drawPath(line, ink, alpha = worry, style = pen)
            }
            val openness = (1f + .2f * lift - .23f * smile - .28f * worry) * (1f - blink)
            if (openness < .16f) {
                drawLine(ink, Offset(-9f, 0f), Offset(9f, 0f), pen.width, StrokeCap.Round)
            } else scale(1f, openness, pivot = Offset.Zero) {
                drawOval(iris, Offset(-10f, -16f), Size(20f, 32f))
                drawCircle(pearl, 4f + lift, Offset(-2.5f + 4f * look, -7f - 2f * look))
                drawCircle(ice, 1.8f, Offset(4f, 5f))
            }
        }
    }

    // The playback scheduler already interpolates the five vowel weights.
    // Use them directly so lips never trail a stop or a gap in the audio.
    fun DrawScope.lips(smile: Float, shape: MouthShape) = with(shape) {
        val width = 11f + 5f * i + 3f * e - 5f * u - 3f * o
        val open = 15f * a + 4f * i + 8f * u + 9f * e + 12f * o
        val curve = (smile * 10f + 2f) * (1f - u - o)
        val y = 27f - curve * .4f
        line.reset()
        line.moveTo(-width, y)
        line.cubicTo(-width * .7f, y + curve - open, width * .7f, y + curve - open, width, y)
        if (open > 0f) {
            line.cubicTo(width, y + curve + open, -width, y + curve + open, -width, y)
            drawPath(line, ink)
        }
        drawPath(line, ink, style = pen)
    }
}
