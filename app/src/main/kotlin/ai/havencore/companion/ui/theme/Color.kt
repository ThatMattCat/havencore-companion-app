package ai.havencore.companion.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// HavenCore services/agent/frontend/src/lib/theme.css. The dashboard distinguishes
// lavender links and selection from the deeper violet used behind white button text.
private val Action = Color(0xFF6955D9)
private val Accent = Color(0xFFB7A9FF)
private val Canvas = Color(0xFF0C0E16)
private val Panel = Color(0xFF151823)
private val Heading = Color(0xFFF5F6FE)
private val Text = Color(0xFFE2E5F3)
private val Secondary = Color(0xFFBBC1D4)
private val Muted = Color(0xFF969FBA)
private val Edge = Color(0xFF282D3E)
private val Raised = Color(0xFF1B1F2E)

val HavenDarkColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF17162C),
    primaryContainer = Color(0xFF292540),
    onPrimaryContainer = Color(0xFFDAD3FF),
    inversePrimary = Action,
    secondary = Secondary,
    onSecondary = Panel,
    secondaryContainer = Edge,
    onSecondaryContainer = Text,
    tertiary = Color(0xFFFFBD70),
    onTertiary = Color(0xFF392100),
    tertiaryContainer = Color(0xFF382B21),
    onTertiaryContainer = Color(0xFFFFC789),
    error = Color(0xFFFF939D),
    onError = Color(0xFF4A111E),
    errorContainer = Color(0xFF401F2C),
    onErrorContainer = Color(0xFFFFB6BD),
    background = Canvas,
    onBackground = Heading,
    surface = Panel,
    onSurface = Heading,
    surfaceVariant = Raised,
    onSurfaceVariant = Secondary,
    surfaceTint = Color(0xFF997DFF),
    surfaceDim = Canvas,
    surfaceBright = Color(0xFF383E55),
    surfaceContainerLowest = Canvas,
    surfaceContainerLow = Color(0xFF10121C),
    surfaceContainer = Panel,
    surfaceContainerHigh = Raised,
    surfaceContainerHighest = Color(0xFF202435),
    inverseSurface = Text,
    inverseOnSurface = Panel,
    outline = Muted,
    outlineVariant = Edge,
    scrim = Color(0xFF03050D),
)

// The web palette is dark only. Keep Android's day mode with darker ink on pale panels.
val HavenLightColors = lightColorScheme(
    primary = Color(0xFF5942C2),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEAE5FF),
    onPrimaryContainer = Color(0xFF422B98),
    inversePrimary = Accent,
    secondary = Color(0xFF535971),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE7E9F5),
    onSecondaryContainer = Color(0xFF313751),
    tertiary = Color(0xFF865000),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFEACC),
    onTertiaryContainer = Color(0xFF713D00),
    error = Color(0xFFAE283F),
    onError = Color.White,
    errorContainer = Color(0xFFFFE1E5),
    onErrorContainer = Color(0xFF88132D),
    background = Color(0xFFF6F6FC),
    onBackground = Panel,
    surface = Color.White,
    onSurface = Panel,
    surfaceVariant = Color(0xFFEDEEF8),
    onSurfaceVariant = Color(0xFF484E66),
    surfaceTint = Action,
    surfaceDim = Color(0xFFDEDFEB),
    surfaceBright = Color.White,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFCFCFF),
    surfaceContainer = Color(0xFFF3F3FB),
    surfaceContainerHigh = Color(0xFFEDEEF8),
    surfaceContainerHighest = Color(0xFFE6E7F2),
    inverseSurface = Raised,
    inverseOnSurface = Heading,
    outline = Color(0xFF6B7089),
    outlineVariant = Color(0xFFDADBEA),
    scrim = Color(0xFF03050D),
)

// Additional dashboard roles. Use Android's paired roles for wallpaper palettes.
internal val ColorScheme.action: Color
    get() = if (background == Canvas || background == HavenLightColors.background) Action else primary
internal val ColorScheme.onAction: Color
    get() = if (action == Action) Color.White else onPrimary
internal val ColorScheme.mint: Color
    get() = when (background) {
        Canvas -> Color(0xFF57DCB0)
        HavenLightColors.background -> Color(0xFF006C52)
        else -> tertiary
    }
internal val ColorScheme.blue: Color
    get() = when (background) {
        Canvas -> Color(0xFF78BAFF)
        HavenLightColors.background -> Color(0xFF155DA8)
        else -> secondary
    }

// Fixed artwork, matching the layered highlights of .orb in the dashboard theme.
internal object SeleneArt {
    val ice = Color(0xFF77D6FF)
    val lilac = Color(0xFFAF94FC)
    val violet = Color(0xFF624DE7)
    val rose = Color(0xFFF8ADFF)
    val shadow = Color(0xFF4536AB)
    val pearl = Color(0xFFC5DDFF)
    val highlight = Color.White
}
