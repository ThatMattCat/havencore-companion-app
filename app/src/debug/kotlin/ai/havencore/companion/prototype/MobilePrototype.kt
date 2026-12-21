package ai.havencore.companion.prototype

import ai.havencore.companion.R.string as S
import ai.havencore.companion.ui.components.Banner
import ai.havencore.companion.ui.components.BannerSeverity
import ai.havencore.companion.ui.components.StatusPill
import ai.havencore.companion.ui.theme.HavenCoreTheme
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview

internal enum class Tab(@StringRes val title: Int, val icon: ImageVector) {
    Home(S.demo_home, Icons.Rounded.Home),
    Chat(S.demo_chat, Icons.Rounded.ChatBubbleOutline),
    Create(S.demo_create, Icons.Rounded.GraphicEq),
    Devices(S.demo_devices, Icons.Rounded.Devices),
    More(S.demo_more, Icons.Rounded.GridView),
}

internal enum class Feed { Ready, Loading, Empty, Partial, Stale, Failed }

// Interactive design study only. No activity, app container, permission requests or I/O.
@Preview(name = "Evening", widthDp = 390, heightDp = 840, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Day", widthDp = 390, heightDp = 840, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_NO)
@Composable
private fun PreviewMobile() {
    HavenCoreTheme { MobilePrototype() }
}

@Preview(name = "Disconnected", widthDp = 320, heightDp = 680, fontScale = 1.3f)
@Composable
private fun PreviewOffline() {
    HavenCoreTheme(darkTheme = true) { MobilePrototype(initialFeed = Feed.Stale) }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun MobilePrototype(initialFeed: Feed = Feed.Ready, micDenied: Boolean = false) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    var detail by rememberSaveable { mutableIntStateOf(0) }
    var feed by rememberSaveable { mutableStateOf(initialFeed) }
    var pinned by rememberSaveable { mutableStateOf(true) }
    var voice by rememberSaveable { mutableStateOf(false) }
    val pages = rememberSaveableStateHolder()
    fun switchTo(next: Tab) {
        detail = 0
        voice = false
        tab = next
    }
    fun open(id: Int) {
        when (id) {
            S.demo_recent -> switchTo(Tab.Chat)
            S.demo_rooms -> switchTo(Tab.Devices)
            S.demo_studio -> switchTo(Tab.Create)
            S.demo_mic -> {
                switchTo(Tab.Chat)
                voice = true
            }
            else -> detail = id
        }
    }
    BackHandler(enabled = detail != 0 || voice || tab != Tab.Home) {
        when {
            detail != 0 -> detail = 0
            voice -> voice = false
            else -> switchTo(Tab.Home)
        }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            // Limit line length on wide personal displays. Wall mode keeps its separate entry.
            Column(Modifier.widthIn(max = HavenTokens.Hero.Disc * 5).fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    pages.SaveableStateProvider(if (detail == 0) tab.name else "detail") {
                        when {
                            detail != 0 -> Detail(detail, feed == Feed.Stale) { detail = 0 }
                            tab == Tab.Home -> Home(feed, pinned, ::open) { feed = Feed.Ready }
                            tab == Tab.Chat -> Chat(voice, micDenied, { voice = it }, ::open)
                            tab == Tab.Create -> Studio(pinned) { pinned = !pinned }
                            tab == Tab.Devices -> Devices(feed == Feed.Stale)
                            else -> Directory(::open)
                        }
                    }
                }
                if (!WindowInsets.isImeVisible) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets(0),
                    ) {
                        Tab.entries.forEach { item ->
                            val selected = tab == item
                            val compact = LocalDensity.current.fontScale > 1.35f
                            NavigationBarItem(
                                selected = selected,
                                onClick = { switchTo(item) },
                                icon = { Icon(item.icon, if (compact) label(item.title) else null) },
                                label = if (compact) null else ({
                                    // Use the item width for its label, including M3's inner gutters.
                                    Text(
                                        label(item.title),
                                        Modifier.requiredWidth(Space.xxl + Space.xl + Space.sm),
                                        textAlign = TextAlign.Center,
                                        style = if (LocalDensity.current.fontScale > 1.15f)
                                            MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                                    )
                                }),
                                colors = NavigationBarItemDefaults.colors(
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Halo() {
    val ink = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(HavenTokens.Hero.Icon)) {
        val d = size.minDimension
        drawCircle(ink.copy(alpha = .12f))
        drawArc(ink, -45f, 270f, false, center * .28f, size * .72f,
            style = Stroke(width = d * .09f, cap = StrokeCap.Round))
        drawCircle(ink, radius = d * .15f)
    }
}

@Composable
internal fun Heading(@StringRes title: Int, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = Space.md),
        horizontalArrangement = Arrangement.spacedBy(Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Halo()
        Text(label(title), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold)
        trailing()
    }
}

@Composable
internal fun Destination(@StringRes title: Int, icon: ImageVector, open: (Int) -> Unit, subtitle: Int? = null) {
    Row(
        Modifier.fillMaxWidth().clickable { open(title) }.minimumInteractiveComponentSize()
            .padding(vertical = Space.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(label(title), style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) Text(label(subtitle), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.secondary)
    }
}

private val destinations = listOf(
    S.demo_recent to Icons.Rounded.ChatBubbleOutline, S.demo_history to Icons.Rounded.History,
    S.demo_studio to Icons.Rounded.GraphicEq, S.demo_transcribe to Icons.Rounded.Mic,
    S.demo_image to Icons.Rounded.Palette, S.demo_vision to Icons.Rounded.ImageSearch,
    S.demo_rooms to Icons.Rounded.Devices, S.demo_cameras to Icons.Rounded.Videocam,
    S.demo_people to Icons.Rounded.People, S.demo_detections to Icons.Rounded.Face,
    S.demo_unknowns to Icons.Rounded.PersonSearch, S.demo_memory to Icons.Rounded.Layers,
    S.demo_routines to Icons.Rounded.Schedule, S.demo_tools to Icons.Rounded.Build,
    S.demo_system to Icons.Rounded.MonitorHeart, S.demo_metrics to Icons.Rounded.Insights,
    S.demo_settings to Icons.Rounded.Settings,
)

@Composable
private fun Directory(open: (Int) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    Column(Modifier.padding(horizontal = Space.xl)) {
        Heading(S.demo_more)
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(label(S.demo_search)) }, leadingIcon = { Icon(Icons.Rounded.Search, null) })
        val matches = destinations.filter { label(it.first).contains(query.trim(), ignoreCase = true) }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = Space.md)) {
            if (matches.isEmpty()) Text(label(S.demo_no_match))
            matches.forEach { (title, icon) -> Destination(title, icon, open) }
        }
    }
}

@Composable
private fun Devices(stale: Boolean) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Space.xl)) {
        Heading(S.demo_rooms)
        if (stale) Banner(BannerSeverity.Warning, label(S.demo_offline))
        Text(label(S.demo_room_summary), style = MaterialTheme.typography.headlineMedium)
        Text(label(S.demo_device_detail), Modifier.padding(vertical = Space.xl))
    }
}

@Composable
private fun Detail(title: Int, stale: Boolean, back: () -> Unit) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(Space.xl),
        verticalArrangement = Arrangement.spacedBy(Space.lg),
    ) {
        IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, label(S.demo_back)) }
        Text(label(title), style = MaterialTheme.typography.headlineMedium)
        if (title == S.demo_run) {
            StatusPill(label(if (stale) S.demo_stale else S.demo_pending),
                MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
            Text(label(S.demo_question), style = MaterialTheme.typography.titleLarge)
            Text(label(S.demo_trace))
            Banner(BannerSeverity.Info, label(if (stale) S.demo_cached else S.demo_readonly))
        } else {
            Text(label(S.demo_limit))
        }
    }
}
