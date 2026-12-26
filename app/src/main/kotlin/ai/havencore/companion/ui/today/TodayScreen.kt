package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.ui.studio.*
import ai.havencore.companion.ui.components.Banner
import ai.havencore.companion.ui.components.BannerSeverity
import ai.havencore.companion.ui.components.HavenMark
import ai.havencore.companion.ui.components.LoadingState
import ai.havencore.companion.ui.theme.DashboardIcons
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ai.havencore.companion.NoticeLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun TodayScreen(
    vm: TodayViewModel,
    onHistory: () -> Unit,
    onDraft: (String) -> Unit,
    onNew: (voice: Boolean) -> Unit,
    onResume: (String) -> Unit,
    onSettings: () -> Unit,
    conversations: @Composable (back: () -> Unit) -> Unit,
    noticeLink: StateFlow<NoticeLink?> = MutableStateFlow(null),
) {
    val state by vm.dashboard.collectAsStateWithLifecycle()
    val data = state ?: return LoadingState()
    val pins by vm.pins.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(data) {
        data.sources.forEach { it.refresh() }
        onPauseOrDispose { data.sources.forEach { it.pause() } }
    }
    var openingChat by remember(data) { mutableStateOf(false) }
    key(data.url) {
        DashboardScreen(data, pins, { item, first -> vm.editPin(data.url, item, first) },
            onHistory, onDraft, onResume, onSettings, conversations, noticeLink) { voice ->
            if (!openingChat) scope.launch(Dispatchers.Main.immediate) {
                openingChat = true
                try {
                    vm.prepareNewChat()
                    onNew(voice)
                } finally {
                    openingChat = false
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DashboardScreen(
    data: Dashboard,
    pins: List<Destination>,
    editPin: (Destination, Boolean) -> Unit,
    onHistory: () -> Unit,
    onDraft: (String) -> Unit,
    onResume: (String) -> Unit,
    onSettings: () -> Unit,
    conversations: @Composable (back: () -> Unit) -> Unit,
    noticeLink: StateFlow<NoticeLink?>,
    onNew: (Boolean) -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(Destination.Home) }
    var details by rememberSaveable { mutableStateOf(listOf<Destination>()) }
    // A tapped camera notification opens Camera events, which then opens its event.
    val link by noticeLink.collectAsStateWithLifecycle()
    LaunchedEffect(link) {
        if (link != null) {
            tab = Destination.Home
            details = listOf(Destination.CameraEvents)
        }
    }
    val pages = rememberSaveableStateHolder()
    val browser = dashboardLink(data.url)
    val focus = LocalFocusManager.current
    fun select(item: Destination) {
        focus.clearFocus()
        tab = item
        details = emptyList()
    }
    fun back() {
        if (details.isNotEmpty()) details = details.dropLast(1) else select(Destination.Home)
    }
    fun open(item: Destination) {
        focus.clearFocus()
        when (item) {
            Destination.NewChat, Destination.Voice -> onNew(item == Destination.Voice)
            Destination.Settings -> onSettings()
            Destination.History -> onHistory()
            Destination.Home, Destination.Chat -> select(item)
            else -> if (item.path != null) browser(item.path) else details = details + item
        }
    }
    BackHandler(enabled = details.isNotEmpty() || tab != Destination.Home, onBack = ::back)

    val page = details.lastOrNull() ?: tab
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = HavenTokens.Layout.ReadingWidth).fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    pages.SaveableStateProvider(page.name) {
                        if (page == Destination.Chat) {
                            conversations(::back)
                        } else {
                            Column(Modifier.fillMaxSize()) {
                                Heading(page, details.isNotEmpty(), ::back, onSettings) { select(Destination.More) }
                                Column(Modifier.fillMaxSize().padding(horizontal = Space.lg)) {
                                    when (page) {
                                        Destination.Home -> Overview(data, pins, editPin, ::open, onResume)
                                        Destination.More -> Directory(pins, ::open) { editPin(it, false) }
                                        Destination.Create -> Create(::open, studioModel(data.url),
                                            imageModel(data.url), visionModel(data.url))
                                        Destination.Image -> ImageStudio(imageModel(data.url))
                                        Destination.Vision -> VisionStudio(visionModel(data.url), onDraft)
                                        Destination.Speech -> SpeechStudio(studioModel(data.url))
                                        Destination.Transcribe -> Transcribe(studioModel(data.url), onDraft) {
                                            open(Destination.Speech)
                                        }
                                        Destination.Cameras, Destination.CameraEvents, Destination.People,
                                        Destination.Detections, Destination.Unknowns ->
                                            Visitors(data.url, page, onSettings) { next -> details = details.dropLast(1) + next }
                                        Destination.Devices -> Devices(data.url, data.devices, ::open)
                                        Destination.System -> SystemHealthPage(data, ::open, onSettings)
                                        Destination.Metrics -> MetricsPage(data.url, onSettings)
                                        Destination.Tools -> Tools(data.tools, data.health)
                                        Destination.Routines -> if (data.access != null)
                                            PairedRoutines(data, data.access) else LegacyRoutines(data)
                                        Destination.Memory -> Memories(data, onSettings)
                                        else -> Unit
                                    }
                                }
                            }
                        }
                    }
                }
                val editing = page in visitorPages || page == Destination.Routines || page == Destination.Memory || page == Destination.Devices || page == Destination.More || page == Destination.Tools ||
                    page == Destination.Speech || page == Destination.Transcribe ||
                    page == Destination.Image || page == Destination.Vision
                if (!editing || !WindowInsets.isImeVisible) {
                    if (page == Destination.Home) QuickChat(onNew)
                    HomeNavigation(tab, ::select)
                }
            }
        }
    }
}

@Composable
private fun Heading(page: Destination, nested: Boolean, back: () -> Unit, settings: () -> Unit, search: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val home = page == Destination.Home
    Row(
        Modifier.fillMaxWidth().background(colors.surfaceContainerLow)
            .padding(horizontal = Space.sm, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        if (nested) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, label(S.home_back)) }
        } else if (home) {
            IconButton(onClick = search) { Icon(DashboardIcons.Search, label(S.home_search), tint = colors.secondary) }
        }
        Row(Modifier.weight(1f).semantics { heading() }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.sm, if (home) Alignment.CenterHorizontally else Alignment.Start)) {
            if (!nested) HavenMark(Modifier.size(Space.xxl))
            Text(label(if (home) S.app_name else page.title),
                style = if (home) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                fontWeight = if (home) FontWeight.Bold else FontWeight.SemiBold)
        }
        IconButton(onClick = settings) { Icon(DashboardIcons.Settings2, label(S.today_settings), tint = colors.secondary) }
    }
    HorizontalDivider()
    if (!home) Spacer(Modifier.height(Space.sm))
}

@Composable
private fun QuickChat(onNew: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.padding(horizontal = Space.lg, vertical = Space.sm), shape = MaterialTheme.shapes.medium,
        border = BorderStroke(HavenTokens.Layout.Border, colors.outlineVariant),
        color = colors.surface, contentColor = colors.onSurfaceVariant) {
        Row(Modifier.padding(Space.xs), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clickable { onNew(false) }.minimumInteractiveComponentSize()
                .padding(horizontal = Space.lg),
                horizontalArrangement = Arrangement.spacedBy(Space.md),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(DashboardIcons.Sparkles, null, tint = colors.primary)
                Text(label(S.today_chat))
            }
            FilledIconButton(onClick = { onNew(true) }, shape = MaterialTheme.shapes.small,
                modifier = Modifier.size(HavenTokens.Layout.TouchTarget)) {
                Icon(DashboardIcons.Mic, label(S.home_voice))
            }
        }
    }
}

@Composable
internal fun RefreshButton(refreshing: Boolean, refresh: () -> Unit) {
    IconButton(onClick = refresh, enabled = !refreshing) {
        Icon(DashboardIcons.RefreshCw, label(S.today_refresh), Modifier.size(Space.xl))
    }
}

@Composable
internal fun Warning(text: String, retry: () -> Unit) {
    Banner(BannerSeverity.Warning, text, actionLabel = label(S.home_retry), onAction = retry)
}

@Composable
internal fun localTime(instant: Instant?): String {
    if (instant == null) return label(S.today_time_unknown)
    return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .format(instant.atZone(ZoneId.systemDefault()))
}
