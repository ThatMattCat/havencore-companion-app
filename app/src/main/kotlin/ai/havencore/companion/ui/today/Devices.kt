package ai.havencore.companion.ui.today

import ai.havencore.companion.HavenCoreApp
import ai.havencore.companion.R.string as S
import ai.havencore.companion.net.Domain
import ai.havencore.companion.pairing.HomeEntity
import ai.havencore.companion.pairing.httpsOrigin
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory

@Composable
internal fun Devices(url: String, summary: HomeSource<List<Domain>>, open: (Destination) -> Unit) {
    val app = (LocalContext.current.applicationContext as HavenCoreApp).container
    val pairing by app.pairing.state.collectAsStateWithLifecycle()
    val id = pairing.id
    val origin = httpsOrigin(url)
    if (pairing.busy) return LoadingState()
    if (id == null || origin == null || pairing.origin != origin) {
        DeviceSummary(summary, open) {
            Banner(BannerSeverity.Info, label(if (id == null) S.room_pair else S.room_origin),
                actionLabel = label(S.today_settings), onAction = { open(Destination.Settings) })
        }
        return
    }
    val vm = viewModel<RoomViewModel>(key = "rooms:$origin:$id", factory = viewModelFactory {
        initializer { RoomViewModel(origin, id, app.pairing, app.settings) }
    })
    LifecycleResumeEffect(vm) {
        vm.refresh()
        onPauseOrDispose { }
    }
    LaunchedEffect(vm.state.result) {
        if (vm.state.result != null) summary.refresh()
    }
    val error = vm.state.error
    if (vm.state.inventory == null) {
        if (error == null) LoadingState() else DeviceSummary(summary, open) {
            Warning(label(error), vm::refresh)
        }
    } else key(id) {
        RoomBrowser(vm, open)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoomBrowser(vm: RoomViewModel, open: (Destination) -> Unit) {
    val state = vm.state
    val snapshot = state.inventory ?: return
    val favorites by vm.favorites.collectAsStateWithLifecycle(emptySet())
    var query by rememberSaveable { mutableStateOf("") }
    var onlyStars by rememberSaveable { mutableStateOf(false) }
    var room by rememberSaveable { mutableStateOf<String?>(null) }
    var domain by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var picker by rememberSaveable { mutableStateOf<Int?>(null) }
    val focus = LocalFocusManager.current
    val all = snapshot.entities
    val rooms = remember(all) { all.groupBy { it.area_id.orEmpty() } }
    val types = remember(all) { all.groupBy { it.domain } }
    val area = room?.takeIf { snapshot.areas_available && it in rooms }
    val type = domain?.takeIf { it in types }
    val noRoom = label(if (snapshot.areas_available) S.room_unassigned else S.home_ha)
    val list = key(query, area, type, onlyStars) { rememberLazyListState() }
    val groups = remember(all, area, type, onlyStars, favorites, query) {
        val search = query.trim()
        all.filter {
            (area == null || it.area_id.orEmpty() == area) && (type == null || it.domain == type) &&
                (!onlyStars || it.entity_id in favorites) &&
                (it.title.contains(search, true) || it.entity_id.contains(search, true) ||
                    it.area.orEmpty().contains(search, true))
        }.sortedWith(compareBy<HomeEntity> { it.area == null }.thenBy { it.area?.lowercase() }
            .thenByDescending { it.canChange }.thenBy { it.title.lowercase() }.thenBy { it.entity_id })
            .groupBy { it.area_id }
    }


    Column {
        if (!WindowInsets.isImeVisible) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label(S.today_updated, localTime(state.fetched)), Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            if (snapshot.areas_available && state.writable) {
                RoomRequests(snapshot.source_area, all.mapNotNull { it.requestTarget() }) { target, on, local ->
                    all.singleOrNull { it.requestTarget() == target }?.let { vm.change(it, on, fromRoom = local) }
                }
            }
            RefreshButton(state.busy, vm::refresh)
        }
        Search(query, S.room_search) { query = it }
        if (!WindowInsets.isImeVisible) FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            val compact = LocalDensity.current.fontScale > 1.15f
            if (compact) {
                FilledTonalIconToggleButton(onlyStars, { onlyStars = it }) {
                    Icon(if (onlyStars) Icons.Rounded.Star else Icons.Rounded.StarBorder, label(S.room_favorites))
                }
            } else {
                FilterChip(onlyStars, { onlyStars = !onlyStars; focus.clearFocus() },
                    label = { Text(label(S.room_favorites)) },
                    leadingIcon = { Icon(if (onlyStars) Icons.Rounded.Star else Icons.Rounded.StarBorder, null) })
            }
            if (snapshot.areas_available) {
                FilterChip(area != null, { focus.clearFocus(); picker = S.room_filter },
                    label = { Text(if (area == null) label(S.room_rooms) else rooms[area]?.first()?.area ?: noRoom) },
                    trailingIcon = { Icon(Icons.Rounded.ExpandMore, null) })
            }
            FilterChip(type != null, { focus.clearFocus(); picker = S.room_type_filter },
                label = { Text(if (type == null) label(S.room_domains) else domainTitle(type)) },
                trailingIcon = { Icon(Icons.Rounded.ExpandMore, null) })
        }
        if (selected == null) RoomFeedback(state, vm::refresh)
        LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (!snapshot.areas_available) item { Warning(label(S.room_partial), vm::refresh) }
            if (groups.isEmpty()) item {
                when {
                    all.isEmpty() -> EmptyState(Icons.Rounded.Devices, label(S.home_no_devices))
                    onlyStars && favorites.isEmpty() ->
                        EmptyState(Icons.Rounded.StarBorder, label(S.room_no_favorites), label(S.room_star_hint))
                    else -> EmptyState(Icons.Rounded.Search, label(S.home_none))
                }
            }
            groups.forEach { (_, entities) ->
                item {
                    Row(Modifier.fillMaxWidth().padding(top = Space.lg, bottom = Space.xs),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(entities.first().area ?: noRoom, Modifier.weight(1f).semantics { heading() },
                            style = MaterialTheme.typography.titleLarge)
                        Text(entities.size.toString(), style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.secondary)
                    }
                }
                items(entities, key = { it.entity_id }) { entity ->
                    DeviceRow(entity, entity.entity_id in favorites, { vm.favorite(entity) }) {
                        focus.clearFocus()
                        selected = entity.entity_id
                    }
                }
            }
            item {
                Spacer(Modifier.height(Space.md))
                DestinationLink(Destination.DeviceDashboard, open)
                DestinationLink(Destination.Cameras, open)
                DestinationLink(Destination.CameraEvents, open)
            }
        }
    }
    picker?.let { title ->
        val byArea = title == S.room_filter
        DetailSheet({ picker = null }) {
            val values = if (byArea) rooms else types
            val current = if (byArea) area else type
            val options = values.map { (key, rows) ->
                key to if (byArea) rows.first().area ?: noRoom else domainTitle(key)
            }.sortedBy { it.second.lowercase() }
            val choices = listOf(null to label(if (byArea) S.room_all else S.room_types)) + options
            LazyColumn {
                item { SectionTitle(title, Modifier.padding(bottom = Space.md)) }
                items(choices) { (key, name) ->
                    val count = values[key]?.size ?: all.size
                    Row(Modifier.fillMaxWidth().selectable(current == key, role = Role.RadioButton) {
                        if (byArea) room = key else domain = key
                        picker = null
                    }.minimumInteractiveComponentSize().padding(vertical = Space.sm),
                        horizontalArrangement = Arrangement.spacedBy(Space.md),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = current == key, onClick = null)
                        Text(name, Modifier.weight(1f))
                        Text(count.toString(), color = MaterialTheme.colorScheme.secondary)
                    }
                }
            }
        }
    }
    val entity = selected?.let { id -> all.find { it.entity_id == id } }
    if (entity != null) {
        val dismiss = {
            selected = null
            vm.dismissResult()
        }
        DetailSheet(dismiss) { DeviceDetail(entity, vm, dismiss) }
    } else if (selected != null) LaunchedEffect(selected) { selected = null }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DetailSheet(dismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = HavenTokens.Radius.sheetTop,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = HavenTokens.Elevation.Level2,
        sheetMaxWidth = HavenTokens.Layout.ReadingWidth,
        dragHandle = { DragHandle() },
    ) {
        Box(Modifier.fillMaxWidth().padding(Space.xl)) { content() }
    }
}

@Composable
private fun DeviceRow(entity: HomeEntity, star: Boolean, toggle: () -> Unit, inspect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val active = entity.state == "on"
    val icon = when (entity.domain) {
        "light" -> Icons.Rounded.Lightbulb
        "fan" -> Icons.Rounded.Air
        "switch" -> Icons.Rounded.Power
        "climate" -> Icons.Rounded.Thermostat
        "automation" -> Icons.Rounded.Schedule
        "scene" -> Icons.Rounded.AutoAwesome
        "media_player" -> Icons.Rounded.Speaker
        "lock" -> Icons.Rounded.Lock
        else -> Icons.Rounded.Sensors
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(onClick = inspect).padding(vertical = Space.md),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            AccentDisc(icon, if (active) colors.primaryContainer else colors.secondaryContainer,
                if (active) colors.onPrimaryContainer else colors.onSecondaryContainer)
            Column(Modifier.weight(1f)) {
                Text(entity.title, style = MaterialTheme.typography.titleMedium)
                Text(label(S.room_metadata, domainTitle(entity.domain), reported(entity)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = when (entity.state) {
                        "unavailable" -> colors.error
                        "on" -> colors.primary
                        else -> colors.onSurfaceVariant
                    })
            }
        }
        IconToggleButton(checked = star, onCheckedChange = { toggle() }) {
            Icon(if (star) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                label(if (star) S.room_remove else S.room_add, entity.title))
        }
    }
    HorizontalDivider(color = colors.outlineVariant)
}

@Composable
internal fun domainTitle(key: String) = when (key) {
    "light" -> label(S.room_lights)
    "switch" -> label(S.room_switches)
    "fan" -> label(S.room_fans)
    "climate" -> label(S.room_climate)
    "sensor" -> label(S.room_sensors)
    "binary_sensor" -> label(S.room_binary)
    "scene" -> label(S.room_scenes)
    "automation" -> label(S.room_automations)
    "media_player" -> label(S.room_media)
    "cover" -> label(S.room_covers)
    "lock" -> label(S.room_locks)
    else -> key
}

@Composable
internal fun reported(entity: HomeEntity) = when (entity.state) {
    "on" -> entity.level?.let { label(S.room_on_level, it) } ?: label(S.room_on)
    "off" -> label(S.room_off)
    "unknown" -> label(S.room_unknown)
    "unavailable" -> label(S.room_unavailable)
    else -> if (entity.unit.isNullOrBlank()) entity.state else label(S.room_measure, entity.state, entity.unit)
}
