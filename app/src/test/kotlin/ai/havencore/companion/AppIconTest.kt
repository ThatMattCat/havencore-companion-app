package ai.havencore.companion

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.view.ContextThemeWrapper
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toBitmap
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35], qualifiers = "mdpi")
class AppIconTest {
    private val app get() = getApplicationContext<Application>()
    private fun launcher(id: Int) = app.getDrawable(id) as AdaptiveIconDrawable

    // A horizontal scan should cross both walls and the transparent diamond.
    private fun checkCutout(image: Bitmap) {
        val mid = image.width / 2
        val row = (0 until image.width).map { Color.alpha(image.getPixel(it, mid)) >= 128 }
        assertEquals(
            listOf(false, true, false, true, false),
            row.filterIndexed { i, ink -> i == 0 || ink != row[i - 1] },
        )
        assertEquals(0, Color.alpha(image.getPixel(mid, mid)))
        val left = row.indexOf(true)
        val roof = mid - (mid - left) * 3 / 4
        assertTrue(Color.alpha(image.getPixel(mid, roof)) >= 128)
        assertEquals(0, Color.alpha(image.getPixel(left, roof)))
    }

    @Test fun bothAdaptiveIconsKeepTheSameSilhouetteInsideTheSafeCircle() {
        for (id in listOf(R.mipmap.ic_launcher, R.mipmap.ic_launcher_round)) {
            val icon = launcher(id)
            val color = icon.foreground.toBitmap(108, 108)
            val mono = requireNotNull(icon.monochrome).toBitmap(108, 108)
            val background = icon.background.toBitmap(108, 108)
            checkCutout(mono)
            assertEquals(Color.WHITE, color.getPixel(54, 54))
            assertTrue(Color.red(color.getPixel(40, 54)) > Color.red(color.getPixel(68, 54)))
            for (y in 0..107) for (x in 0..107) {
                val pixel = color.getPixel(x, y)
                val alpha = Color.alpha(pixel)
                val mask = Color.alpha(mono.getPixel(x, y))
                if (alpha == 0 && mask == 0) continue
                // Only the white diamond should disappear from the single-color version.
                if (alpha < 255 || mask == 255) {
                    assertTrue("Different silhouettes at ($x,$y): $alpha vs $mask", abs(alpha - mask) <= 16)
                } else if (mask == 0) {
                    assertEquals("Cutout outside diamond at ($x,$y)", Color.WHITE, pixel)
                }
                if (alpha == 255) {
                    assertTrue("Low contrast at ($x,$y)",
                        ColorUtils.calculateContrast(pixel, background.getPixel(x, y)) >= 3.0)
                }
                val dx = x + 0.5 - 54
                val dy = y + 0.5 - 54
                assertTrue("Outside 66 dp safe circle at ($x,$y)", dx * dx + dy * dy <= 33 * 33)
            }
        }
    }

    @Test fun notificationKeepsItsNegativeSpaceAtSmallSizes() {
        for (size in listOf(16, 22, 24)) {
            checkCutout(app.getDrawable(R.drawable.ic_push_small)!!.toBitmap(size, size))
        }
    }

    @Test fun lightArtwork() = render("light")

    @Test @Config(qualifiers = "+night")
    fun darkArtwork() = render("dark")

    // Draw the packaged resources at mdpi. The masks and wallpaper tints are
    // fixtures because Robolectric doesn't run an OEM launcher or System UI.
    private fun render(name: String) {
        val theme = ContextThemeWrapper(app, app.applicationInfo.theme)
        val attrs = theme.obtainStyledAttributes(intArrayOf(
            android.R.attr.windowSplashScreenBackground,
            android.R.attr.windowSplashScreenAnimatedIcon,
            android.R.attr.windowSplashScreenIconBackgroundColor,
        ))
        val background = attrs.getColor(0, Color.TRANSPARENT)
        val splash = requireNotNull(attrs.getDrawable(1))
        val plate = attrs.getColor(2, Color.TRANSPARENT)
        attrs.recycle()
        val image = Bitmap.createBitmap(448, 240, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        canvas.drawColor(background)
        val light = name == "light"
        assertEquals(light, Color.luminance(background) > 0.5f)
        val size = if (background == plate) 288 else 240
        canvas.drawCircle(120f, 120f, 80f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = plate })
        canvas.drawBitmap(splash.toBitmap(size, size), 120f - size / 2, 120f - size / 2, null)
        assertEquals(Color.WHITE, image.getPixel(120, 120))

        for (round in listOf(true, false)) {
            val icon = launcher(if (round) R.mipmap.ic_launcher_round else R.mipmap.ic_launcher)
            val ink = Color.parseColor(if (light) "#382153" else "#A2F5DC")
            val paper = Color.parseColor(if (light) "#EAD9FF" else "#06483C")
            val themed = AdaptiveIconDrawable(ColorDrawable(paper), requireNotNull(icon.monochrome)
                .mutate().apply { setTint(ink) })
            val x = if (round) 292f else 380f
            canvas.drawTile(icon, round, x, 50f)
            canvas.drawTile(themed, round, x, 126f)
            assertEquals(paper, image.getPixel(x.toInt(), 126))
            assertEquals(ink, image.getPixel(x.toInt() - 12, 126))
        }
        listOf(16, 22, 24).forEachIndexed { i, side ->
            val glyph = app.getDrawable(R.drawable.ic_push_small)!!.mutate()
            glyph.setTint(if (light) Color.BLACK else Color.WHITE)
            canvas.drawBitmap(glyph.toBitmap(side, side), 280f + i * 56 - side / 2, 196f - side / 2, null)
        }
        val folder = File("build/reports/hc07").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun Canvas.drawTile(icon: AdaptiveIconDrawable, round: Boolean, x: Float, y: Float) {
        val mask = Path().apply {
            if (round) addCircle(24f, 24f, 24f, Path.Direction.CW) else {
                moveTo(24f, 0f)
                cubicTo(44f, 0f, 48f, 4f, 48f, 24f)
                cubicTo(48f, 44f, 44f, 48f, 24f, 48f)
                cubicTo(4f, 48f, 0f, 44f, 0f, 24f)
                cubicTo(0f, 4f, 4f, 0f, 24f, 0f)
            }
        }
        save()
        translate(x - 24f, y - 24f)
        drawPath(mask, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(icon.toBitmap(48, 48), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        })
        restore()
    }
}
