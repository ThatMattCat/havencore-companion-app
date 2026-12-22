package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.ui.components.EmptyState
import ai.havencore.companion.ui.studio.*
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Only fixed, relative dashboard paths. External links never carry pairing credentials. */
internal enum class Destination(
    @StringRes val title: Int,
    val icon: ImageVector,
    val path: String? = null,
    @StringRes val keywords: Int? = null,
    val pinnable: Boolean = true,
) {
    Home(S.home_tab, Icons.Rounded.Home, pinnable = false),
    Chat(S.home_chat, Icons.Rounded.ChatBubbleOutline, pinnable = false),
    Create(S.home_create, Icons.Rounded.GraphicEq, keywords = S.home_playgrounds),
    Devices(S.home_devices, Icons.Rounded.Devices, keywords = S.home_devices_search),
    More(S.home_more, Icons.Rounded.GridView, pinnable = false),
    NewChat(S.today_chat, Icons.Rounded.AddComment, pinnable = false),
    Voice(S.home_voice, Icons.Rounded.Mic, pinnable = false),
    History(S.today_history, Icons.Rounded.History),
    Routines(S.home_routines, Icons.Rounded.Schedule, keywords = S.home_routines_search),
    Memory(S.home_memory, Icons.Rounded.Layers, keywords = S.home_memory_search),
    System(S.home_system, Icons.Rounded.MonitorHeart),
    Tools(S.home_tools, Icons.Rounded.Build),
    Settings(S.today_settings, Icons.Rounded.Settings, keywords = S.home_settings_search),
    Speech(S.home_studio, Icons.Rounded.GraphicEq),
    Transcribe(S.home_transcribe, Icons.Rounded.Mic),
    Image(S.home_image, Icons.Rounded.Palette),
    Vision(S.home_vision, Icons.Rounded.ImageSearch),
    DeviceDashboard(S.home_browser_devices, Icons.Rounded.Devices, "devices"),
    Cameras(S.home_cameras, Icons.Rounded.Videocam),
    Visits(S.visit_title, Icons.Rounded.Timeline, keywords = S.visit_search),
    CameraSetup(S.setup_title, Icons.Rounded.Tune, keywords = S.setup_search),
    CameraRules(S.rules_title, Icons.Rounded.Notifications, keywords = S.rules_search),
    People(S.home_people, Icons.Rounded.People),
    Detections(S.home_detections, Icons.Rounded.History, keywords = S.home_detections_search),
    Unknowns(S.home_unknowns, Icons.Rounded.PersonSearch, keywords = S.home_unknowns_search),
    Metrics(S.home_metrics, Icons.Rounded.Insights, keywords = S.ops_keywords),
}

internal val homeTabs = listOf(Destination.Home, Destination.Chat, Destination.Create,
    Destination.Devices, Destination.More)

@Composable
internal fun dashboardLink(baseUrl: String): (String) -> Unit {
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    return { path ->
        val url = baseUrl.toHttpUrlOrNull()?.takeIf { it.username.isEmpty() && it.password.isEmpty() }
            ?.newBuilder()?.query(null)?.fragment(null)?.addPathSegments(path)?.build()
        try {
            requireNotNull(url)
            handler.openUri(url.toString())
        } catch (_: IllegalArgumentException) {
            Toast.makeText(context, S.today_no_browser, Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
internal fun HomeNavigation(tab: Destination, select: (Destination) -> Unit) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface, windowInsets = WindowInsets(0)) {
        val scale = LocalDensity.current.fontScale
        homeTabs.forEach { item ->
            val compact = scale > 1.35f
            NavigationBarItem(
                selected = item == tab,
                onClick = { select(item) },
                icon = { Icon(item.icon, if (compact) label(item.title) else null) },
                label = if (compact) null else ({
                    Text(label(item.title), Modifier.requiredWidth(Space.xxl + Space.xl + Space.sm),
                        textAlign = TextAlign.Center, style = if (scale > 1.15f)
                            MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium)
                }),
                colors = NavigationBarItemDefaults.colors(
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            )
        }
    }
}

@Composable
internal fun SectionTitle(@StringRes title: Int, modifier: Modifier = Modifier) {
    Text(label(title), modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
}

@Composable
internal fun Link(
    title: String,
    icon: ImageVector,
    subtitle: String? = null,
    external: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).minimumInteractiveComponentSize()
            .padding(vertical = Space.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(if (external) Icons.AutoMirrored.Rounded.OpenInNew else Icons.Rounded.ChevronRight,
            null, tint = MaterialTheme.colorScheme.secondary)
    }
}

@Composable
internal fun DestinationLink(item: Destination, open: (Destination) -> Unit, subtitle: String? = null) {
    val external = item.path != null
    Link(label(item.title), item.icon, if (external) label(S.home_dashboard) else subtitle, external) {
        open(item)
    }
}

@Composable
internal fun Search(query: String, @StringRes title: Int, change: (String) -> Unit) {
    OutlinedTextField(
        query, change, Modifier.fillMaxWidth().padding(bottom = Space.md), singleLine = true,
        label = { Text(label(title)) }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = if (query.isEmpty()) null else ({
            IconButton(onClick = { change("") }) { Icon(Icons.Rounded.Close, label(S.home_clear_search)) }
        }),
    )
}

@Composable
internal fun Directory(
    pins: List<Destination>,
    open: (Destination) -> Unit,
    toggle: (Destination) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    Search(query, S.home_search) { query = it }
    val matches = Destination.entries.filter { item ->
        item != Destination.More && (label(item.title).contains(query.trim(), ignoreCase = true) ||
            item.keywords?.let { label(it).contains(query.trim(), ignoreCase = true) } == true)
    }
    val scroll = rememberScrollState()
    Column(Modifier.verticalScroll(scroll)) {
        if (matches.isEmpty()) EmptyState(Icons.Rounded.SearchOff, label(S.home_none))
        matches.forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { DestinationLink(item, open) }
                if (item.pinnable) {
                    val pinned = item in pins
                    IconButton(onClick = { toggle(item) }) {
                        Icon(if (pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                            label(if (pinned) S.home_unpin else S.home_pin, label(item.title)),
                            tint = if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
                    }
                }
            }
        }
    }
}

@Composable
internal fun Create(open: (Destination) -> Unit, studio: StudioViewModel,
                    image: ImageViewModel, vision: VisionViewModel) {
    CheckServices(studio.speech, studio.recognition, image.health, vision.health)
    SpeakerControls(studio.speakers)
    Column(Modifier.verticalScroll(rememberScrollState())) {
        DestinationLink(Destination.Speech, open, serviceLabel(studio.speech, studio.speech.value?.capabilities?.provider))
        DestinationLink(Destination.Transcribe, open, serviceLabel(studio.recognition))
        DestinationLink(Destination.Image, open, serviceLabel(image.health))
        DestinationLink(Destination.Vision, open, serviceLabel(vision.health))
        HorizontalDivider(Modifier.padding(vertical = Space.md))
        Text(label(S.home_share), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
