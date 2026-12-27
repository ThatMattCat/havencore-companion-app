package ai.havencore.companion.ui.today

import ai.havencore.companion.HavenCoreApp
import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import android.app.Activity
import android.app.KeyguardManager
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

internal val visitorPages = mapOf(
    Destination.Cameras to S.vis_cameras,
    Destination.CameraEvents to S.evt_tab,
    Destination.People to S.vis_people,
)

@Composable
internal fun Visitors(url: String, page: Destination, settings: () -> Unit, switch: (Destination) -> Unit) {
    val activity = LocalContext.current as Activity
    val app = (activity.application as HavenCoreApp).container
    val lock = activity.application.getSystemService(KeyguardManager::class.java)
    val pairing by app.pairing.state.collectAsStateWithLifecycle()
    val id = pairing.id
    val origin = httpsOrigin(url)
    DisposableEffect(activity) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val window = activity.window
        val secure = window.attributes.flags and flag != 0
        window.addFlags(flag)
        onDispose { if (!secure) window.clearFlags(flag) }
    }
    if (pairing.busy) return LoadingState()
    if (origin == null || origin != pairing.origin || id == null) {
        // Nothing can be opened without the pairing. A waiting notification link is dropped.
        LaunchedEffect(Unit) { app.noticeLink.value = null }
        Banner(BannerSeverity.Info, label(S.vis_pair), icon = Icons.Rounded.Lock,
            actionLabel = label(S.today_settings), onAction = settings)
        return
    }
    if (page == Destination.CameraEvents) return CameraEvents(origin, id, switch)
    val scope = rememberCoroutineScope()
    val session = remember(origin, id, page) {
        VisitorSession(page, scope, origin, id, app.pairing, app.settings, lock)
    }
    var visible by remember(session) { mutableStateOf(false) }
    LifecycleResumeEffect(session) {
        visible = !lock.isDeviceLocked && !lock.isKeyguardLocked
        if (visible) session.start()
        onPauseOrDispose {
            visible = false
            session.stop()
        }
    }
    if (!visible) return
    Column {
        VisitorTabs(page, switch)
        val error = session.failure
        if (session.panel == null && error != null) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ErrorState(label(page.title), label(error), { session.refresh() },
                    Icons.Rounded.Lock, label(S.today_refresh))
            }
        } else if (session.panel == null && session.loading) LoadingState()
        else VisitorList(session)
    }
    session.panel?.let { panel ->
        DetailSheet(session::close) { VisitorDetail(session, panel) }
    }
}

@Composable
internal fun VisitorTabs(page: Destination, switch: (Destination) -> Unit) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = Space.sm)) {
        val measurer = rememberTextMeasurer()
        val style = MaterialTheme.typography.labelMedium
        val tabs = visitorPages.map { (item, title) -> item to label(title) }
        val widest = tabs.maxOf { (_, text) -> measurer.measure(text, style).size.width }
        val tabWidth = with(LocalDensity.current) { widest.toDp() + Space.sm }.coerceAtLeast(HavenTokens.Layout.TouchTarget)
        fun fits(count: Int) = tabWidth * count + Space.xs * (count - 1) <= maxWidth
        val columns = when {
            fits(tabs.size) -> tabs.size
            fits(3) -> 3
            else -> 2
        }
        Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            tabs.chunked(columns).forEach { group ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                    group.forEach { (item, title) ->
                        val selected = page == item
                        val foreground = if (selected) colors.onPrimaryContainer else colors.secondary
                        Column(Modifier.weight(1f).clip(MaterialTheme.shapes.medium)
                            .background(if (selected) colors.primaryContainer else colors.surface)
                            .selectable(selected, role = Role.Tab) { if (!selected) switch(item) }
                            .heightIn(min = HavenTokens.Layout.TouchTarget).padding(vertical = Space.xs),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            if (columns == tabs.size) Icon(item.icon, null, tint = foreground)
                            Text(title, style = style, color = foreground, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VisitorList(session: VisitorSession) {
    val page = session.page
    var query by remember { mutableStateOf("") }
    val matches = session.people.filter { it.name.contains(query.trim(), ignoreCase = true) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.lg)) {
        item {
            session.notice?.let {
                Banner(BannerSeverity.Info, label(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    icon = Icons.Rounded.CheckCircle)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle(if (page == Destination.Cameras) S.vis_snapshot else S.vis_directory, Modifier.weight(1f))
                RefreshButton(session.loading) { session.refresh() }
            }
        }
        if (page == Destination.Cameras) {
            item { Caption(label(S.vis_private)) }
            if (session.cameras.isEmpty()) item { EmptyState(page.icon, label(S.vis_empty_cameras)) }
            items(session.cameras, key = { it.entity }) { camera -> CameraRow(camera) { session.view(camera) } }
        } else {
            item { Search(query, S.vis_search) { query = it } }
            if (matches.isEmpty()) item {
                EmptyState(page.icon, label(if (query.isEmpty()) S.vis_empty_people else S.home_none))
            }
            items(matches, key = { it.id }) { person ->
                PersonRow(person) { session.show(person.id) }
            }
        }
    }
}

@Composable
private fun PersonRow(person: Person, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = open).padding(vertical = Space.md),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        // Load photographs only after the owner opens a profile.
        Box(Modifier.size(HavenTokens.Layout.TouchTarget).background(colors.secondaryContainer, HavenTokens.Radius.pill),
            contentAlignment = Alignment.Center) {
            Text(person.name.take(1).uppercase(), Modifier.clearAndSetSemantics { },
                color = colors.onSecondaryContainer, style = MaterialTheme.typography.titleLarge)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            Text(person.name, style = MaterialTheme.typography.titleMedium)
            Caption(person.accessText() + " · " + label(S.vis_reference_count, person.image_count))
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = colors.primary)
    }
}

@Composable
private fun CameraRow(camera: CameraView, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(enabled = camera.available, onClick = open).padding(vertical = Space.lg),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        AccentDisc(if (camera.available) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
            colors.secondaryContainer, colors.onSecondaryContainer, size = HavenTokens.Layout.TouchTarget,
            iconSize = Space.xl)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            Text(camera.name, style = MaterialTheme.typography.titleMedium)
            Caption(camera.zone ?: label(S.vis_no_zone))
            Text(listOfNotNull(camera.entity, camera.sensor).joinToString("\n"),
                style = MaterialTheme.typography.bodySmall, color = colors.secondary)
            if (!camera.available) StatusPill(label(S.vis_unavailable), colors.secondaryContainer, colors.onSecondaryContainer)
        }
        if (camera.available) Icon(Icons.Rounded.ChevronRight, null, tint = colors.primary)
    }
}

@Composable
internal fun Person.accessText() = label(when (access_level) {
    "guest" -> S.vis_guest
    "resident" -> S.vis_resident
    "blocked" -> S.vis_blocked
    else -> S.vis_access_unknown
})
