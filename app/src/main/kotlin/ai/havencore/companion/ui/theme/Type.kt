package ai.havencore.companion.ui.theme

import ai.havencore.companion.R
import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

// The dashboard's DM Sans variable face, bundled for offline startup and kiosks.
@OptIn(ExperimentalTextApi::class)
private val DmSans = FontFamily(
    listOf(400, 500, 600, 700).map { weight ->
        Font(R.font.dm_sans, weight = FontWeight(weight),
            variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
    }
)

private fun style(size: Int, line: Int, weight: Int, tracking: Double = 0.0) = TextStyle(
    fontFamily = DmSans, fontWeight = FontWeight(weight),
    fontSize = size.sp, lineHeight = line.sp, letterSpacing = tracking.em,
)

val HavenTypography = Typography(
    displayLarge = style(57, 64, 600, -.045),
    displayMedium = style(45, 52, 600, -.045),
    displaySmall = style(36, 44, 600, -.04),
    headlineLarge = style(30, 36, 600, -.04),
    headlineMedium = style(26, 32, 600, -.035),
    headlineSmall = style(22, 28, 600, -.035),
    titleLarge = style(18, 24, 600, -.025),
    titleMedium = style(16, 22, 600, -.02),
    titleSmall = style(14, 20, 600, -.01),
    bodyLarge = style(16, 24, 400),
    bodyMedium = style(14, 20, 400),
    bodySmall = style(12, 16, 400),
    labelLarge = style(14, 20, 600),
    labelMedium = style(12, 16, 500),
    labelSmall = style(11, 16, 500),
)
