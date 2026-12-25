package ai.havencore.companion.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

// Navigation and control paths from the dashboard's @lucide/svelte 0.577.0.
// See assets/licenses/Lucide-LICENSE.txt. Compose Icon supplies the tint.
internal object DashboardIcons {
    private fun icon(name: String, vararg paths: String) =
        ImageVector.Builder(name, 22.dp, 22.dp, 24f, 24f).apply {
            for (path in paths) addPath(
                PathParser().parsePathString(path).toNodes(),
                stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            )
        }.build()

    val LayoutDashboard = icon("layout-dashboard",
        "M4 3 H9 a1 1 0 0 1 1 1 V11 a1 1 0 0 1 -1 1 H4 a1 1 0 0 1 -1 -1 V4 a1 1 0 0 1 1 -1 Z",
        "M15 3 H20 a1 1 0 0 1 1 1 V7 a1 1 0 0 1 -1 1 H15 a1 1 0 0 1 -1 -1 V4 a1 1 0 0 1 1 -1 Z",
        "M15 12 H20 a1 1 0 0 1 1 1 V20 a1 1 0 0 1 -1 1 H15 a1 1 0 0 1 -1 -1 V13 a1 1 0 0 1 1 -1 Z",
        "M4 16 H9 a1 1 0 0 1 1 1 V20 a1 1 0 0 1 -1 1 H4 a1 1 0 0 1 -1 -1 V17 a1 1 0 0 1 1 -1 Z",
    )
    val MessagesSquare = icon("messages-square",
        "M16 10a2 2 0 0 1-2 2H6.828a2 2 0 0 0-1.414.586l-2.202 2.202A.71.71 0 0 1 2 14.286V4a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2z",
        "M20 9a2 2 0 0 1 2 2v10.286a.71.71 0 0 1-1.212.502l-2.202-2.202A2 2 0 0 0 17.172 19H10a2 2 0 0 1-2-2v-1",
    )
    val FlaskConical = icon("flask-conical",
        "M14 2v6a2 2 0 0 0 .245.96l5.51 10.08A2 2 0 0 1 18 22H6a2 2 0 0 1-1.755-2.96l5.51-10.08A2 2 0 0 0 10 8V2",
        "M6.453 15h11.094",
        "M8.5 2h7",
    )
    val Cpu = icon("cpu",
        "M12 20v2",
        "M12 2v2",
        "M17 20v2",
        "M17 2v2",
        "M2 12h2",
        "M2 17h2",
        "M2 7h2",
        "M20 12h2",
        "M20 17h2",
        "M20 7h2",
        "M7 20v2",
        "M7 2v2",
        "M6 4 H18 a2 2 0 0 1 2 2 V18 a2 2 0 0 1 -2 2 H6 a2 2 0 0 1 -2 -2 V6 a2 2 0 0 1 2 -2 Z",
        "M9 8 H15 a1 1 0 0 1 1 1 V15 a1 1 0 0 1 -1 1 H9 a1 1 0 0 1 -1 -1 V9 a1 1 0 0 1 1 -1 Z",
    )
    val LayoutGrid = icon("layout-grid",
        "M4 3 H9 a1 1 0 0 1 1 1 V9 a1 1 0 0 1 -1 1 H4 a1 1 0 0 1 -1 -1 V4 a1 1 0 0 1 1 -1 Z",
        "M15 3 H20 a1 1 0 0 1 1 1 V9 a1 1 0 0 1 -1 1 H15 a1 1 0 0 1 -1 -1 V4 a1 1 0 0 1 1 -1 Z",
        "M15 14 H20 a1 1 0 0 1 1 1 V20 a1 1 0 0 1 -1 1 H15 a1 1 0 0 1 -1 -1 V15 a1 1 0 0 1 1 -1 Z",
        "M4 14 H9 a1 1 0 0 1 1 1 V20 a1 1 0 0 1 -1 1 H4 a1 1 0 0 1 -1 -1 V15 a1 1 0 0 1 1 -1 Z",
    )
    val MessageSquarePlus = icon("message-square-plus",
        "M22 17a2 2 0 0 1-2 2H6.828a2 2 0 0 0-1.414.586l-2.202 2.202A.71.71 0 0 1 2 21.286V5a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2z",
        "M12 8v6",
        "M9 11h6",
    )
    val Mic = icon("mic",
        "M12 19v3",
        "M19 10v2a7 7 0 0 1-14 0v-2",
        "M12 2 H12 a3 3 0 0 1 3 3 V12 a3 3 0 0 1 -3 3 H12 a3 3 0 0 1 -3 -3 V5 a3 3 0 0 1 3 -3 Z",
    )
    val History = icon("history",
        "M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8",
        "M3 3v5h5",
        "M12 7v5l4 2",
    )
    val Zap = icon("zap",
        "M4 14a1 1 0 0 1-.78-1.63l9.9-10.2a.5.5 0 0 1 .86.46l-1.92 6.02A1 1 0 0 0 13 10h7a1 1 0 0 1 .78 1.63l-9.9 10.2a.5.5 0 0 1-.86-.46l1.92-6.02A1 1 0 0 0 11 14z",
    )
    val Brain = icon("brain",
        "M12 18V5",
        "M15 13a4.17 4.17 0 0 1-3-4 4.17 4.17 0 0 1-3 4",
        "M17.598 6.5A3 3 0 1 0 12 5a3 3 0 1 0-5.598 1.5",
        "M17.997 5.125a4 4 0 0 1 2.526 5.77",
        "M18 18a4 4 0 0 0 2-7.464",
        "M19.967 17.483A4 4 0 1 1 12 18a4 4 0 1 1-7.967-.517",
        "M6 18a4 4 0 0 1-2-7.464",
        "M6.003 5.125a4 4 0 0 0-2.526 5.77",
    )
    val ShieldCheck = icon("shield-check",
        "M20 13c0 5-3.5 7.5-7.66 8.95a1 1 0 0 1-.67-.01C7.5 20.5 4 18 4 13V6a1 1 0 0 1 1-1c2 0 4.5-1.2 6.24-2.72a1.17 1.17 0 0 1 1.52 0C14.51 3.81 17 5 19 5a1 1 0 0 1 1 1z",
        "m9 12 2 2 4-4",
    )
    val Wrench = icon("wrench",
        "M14.7 6.3a1 1 0 0 0 0 1.4l1.6 1.6a1 1 0 0 0 1.4 0l3.106-3.105c.32-.322.863-.22.983.218a6 6 0 0 1-8.259 7.057l-7.91 7.91a1 1 0 0 1-2.999-3l7.91-7.91a6 6 0 0 1 7.057-8.259c.438.12.54.662.219.984z",
    )
    val Settings2 = icon("settings-2",
        "M14 17H5",
        "M19 7h-9",
        "M14 17 a3 3 0 1 0 6 0 a3 3 0 1 0 -6 0 Z",
        "M4 7 a3 3 0 1 0 6 0 a3 3 0 1 0 -6 0 Z",
    )
    val AudioLines = icon("audio-lines",
        "M2 10v3",
        "M6 6v11",
        "M10 3v18",
        "M14 8v7",
        "M18 5v13",
        "M22 10v3",
    )
    val Image = icon("image",
        "M5 3 H19 a2 2 0 0 1 2 2 V19 a2 2 0 0 1 -2 2 H5 a2 2 0 0 1 -2 -2 V5 a2 2 0 0 1 2 -2 Z",
        "M7 9 a2 2 0 1 0 4 0 a2 2 0 1 0 -4 0 Z",
        "m21 15-3.086-3.086a2 2 0 0 0-2.828 0L6 21",
    )
    val ScanEye = icon("scan-eye",
        "M3 7V5a2 2 0 0 1 2-2h2",
        "M17 3h2a2 2 0 0 1 2 2v2",
        "M21 17v2a2 2 0 0 1-2 2h-2",
        "M7 21H5a2 2 0 0 1-2-2v-2",
        "M11 12 a1 1 0 1 0 2 0 a1 1 0 1 0 -2 0 Z",
        "M18.944 12.33a1 1 0 0 0 0-.66 7.5 7.5 0 0 0-13.888 0 1 1 0 0 0 0 .66 7.5 7.5 0 0 0 13.888 0",
    )
    val Film = icon("film",
        "M5 3 H19 a2 2 0 0 1 2 2 V19 a2 2 0 0 1 -2 2 H5 a2 2 0 0 1 -2 -2 V5 a2 2 0 0 1 2 -2 Z",
        "M7 3v18", "M3 7.5h4", "M3 12h18", "M3 16.5h4", "M17 3v18", "M17 7.5h4", "M17 16.5h4",
    )
    val Cctv = icon("cctv",
        "M16.75 12h3.632a1 1 0 0 1 .894 1.447l-2.034 4.069a1 1 0 0 1-1.708.134l-2.124-2.97",
        "M17.106 9.053a1 1 0 0 1 .447 1.341l-3.106 6.211a1 1 0 0 1-1.342.447L3.61 12.3a2.92 2.92 0 0 1-1.3-3.91L3.69 5.6a2.92 2.92 0 0 1 3.92-1.3z",
        "M2 19h3.76a2 2 0 0 0 1.8-1.1L9 15",
        "M2 21v-4",
        "M7 9h.01",
    )
    val Activity = icon("activity",
        "M22 12h-2.48a2 2 0 0 0-1.93 1.46l-2.35 8.36a.25.25 0 0 1-.48 0L9.24 2.18a.25.25 0 0 0-.48 0l-2.35 8.36A2 2 0 0 1 4.49 12H2",
    )
    val SlidersHorizontal = icon("sliders-horizontal",
        "M10 5H3",
        "M12 19H3",
        "M14 3v4",
        "M16 17v4",
        "M21 12h-9",
        "M21 19h-5",
        "M21 5h-7",
        "M8 10v4",
        "M8 12H3",
    )
    val Bell = icon("bell",
        "M10.268 21a2 2 0 0 0 3.464 0",
        "M3.262 15.326A1 1 0 0 0 4 17h16a1 1 0 0 0 .74-1.673C19.41 13.956 18 12.499 18 8A6 6 0 0 0 6 8c0 4.499-1.411 5.956-2.738 7.326",
    )
    val UsersRound = icon("users-round",
        "M18 21a8 8 0 0 0-16 0",
        "M5 8 a5 5 0 1 0 10 0 a5 5 0 1 0 -10 0 Z",
        "M22 20c0-3.37-2-6.5-4-8a5 5 0 0 0-.45-8.3",
    )
    val ScanFace = icon("scan-face",
        "M3 7V5a2 2 0 0 1 2-2h2",
        "M17 3h2a2 2 0 0 1 2 2v2",
        "M21 17v2a2 2 0 0 1-2 2h-2",
        "M7 21H5a2 2 0 0 1-2-2v-2",
        "M8 14s1.5 2 4 2 4-2 4-2",
        "M9 9h.01",
        "M15 9h.01",
    )
    val UserRoundSearch = icon("user-round-search",
        "M5 8 a5 5 0 1 0 10 0 a5 5 0 1 0 -10 0 Z",
        "M2 21a8 8 0 0 1 10.434-7.62",
        "M15 18 a3 3 0 1 0 6 0 a3 3 0 1 0 -6 0 Z",
        "m22 22-1.9-1.9",
    )
    val ChartNoAxesCombined = icon("chart-no-axes-combined",
        "M12 16v5",
        "M16 14v7",
        "M20 10v11",
        "m22 3-8.646 8.646a.5.5 0 0 1-.708 0L9.354 8.354a.5.5 0 0 0-.707 0L2 15",
        "M4 18v3",
        "M8 14v7",
    )
    val Sparkles = icon("sparkles",
        "M11.017 2.814a1 1 0 0 1 1.966 0l1.051 5.558a2 2 0 0 0 1.594 1.594l5.558 1.051a1 1 0 0 1 0 1.966l-5.558 1.051a2 2 0 0 0-1.594 1.594l-1.051 5.558a1 1 0 0 1-1.966 0l-1.051-5.558a2 2 0 0 0-1.594-1.594l-5.558-1.051a1 1 0 0 1 0-1.966l5.558-1.051a2 2 0 0 0 1.594-1.594z",
        "M20 2v4",
        "M22 4h-4",
        "M2 20 a2 2 0 1 0 4 0 a2 2 0 1 0 -4 0 Z",
    )
    val RefreshCw = icon("refresh-cw",
        "M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8",
        "M21 3v5h-5",
        "M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16",
        "M8 16H3v5",
    )
    val ArrowUp = icon("arrow-up",
        "m5 12 7-7 7 7",
        "M12 19V5",
    )
    val Search = icon("search",
        "m21 21-4.34-4.34",
        "M3 11 a8 8 0 1 0 16 0 a8 8 0 1 0 -16 0 Z",
    )
    val ChevronRight = icon("chevron-right",
        "m9 18 6-6-6-6",
    )
}
