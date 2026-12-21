package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens.Layout.TouchTarget
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import ai.havencore.companion.ui.today.Search
import ai.havencore.companion.ui.today.domainTitle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.CancellationException

@Composable
internal fun LoadingCatalog(load: suspend () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(attempt) {
        error = null
        try {
            load()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = when ((e as? RoomError)?.status) {
                403 -> S.editor_denied
                404, 405 -> S.editor_old
                else -> S.editor_offline
            }
        }
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = Space.lg),
        verticalArrangement = Arrangement.spacedBy(Space.md)) {
        val message = error
        if (message == null) Banner(BannerSeverity.Progress, label(S.editor_loading))
        else {
            Banner(BannerSeverity.Error, label(message))
            FilledTonalButton({ attempt++ }, Modifier.heightIn(min = TouchTarget)) {
                Icon(Icons.Rounded.Refresh, null)
                Spacer(Modifier.width(Space.sm))
                Text(label(S.display_retry))
            }
        }
    }
}

internal class DeviceFilters {
    val list = LazyListState()
    var query by mutableStateOf("")
    var room by mutableStateOf<String?>(null)
    var type by mutableStateOf<String?>(null)
}

@Composable
private fun ChoiceMenu(
    title: String, value: String?, choices: Map<String, String>, modifier: Modifier = Modifier,
    all: String? = null, choose: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Box(modifier) {
        FilledTonalButton({ focus.clearFocus(); open = true }, Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(Space.sm)) {
            Text(choices[value] ?: all ?: title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Rounded.ExpandMore, title)
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            if (all != null) DropdownMenuItem({ Text(all) }, { open = false; choose(null) })
            choices.forEach { (id, name) ->
                DropdownMenuItem({ Text(name) }, { open = false; choose(id) })
            }
        }
    }
}

@Composable
internal fun DevicePicker(
    catalog: Catalog, draft: OwnerDraft, room: Dashboard?, filters: DeviceFilters, compact: Boolean,
    cameras: () -> Unit,
) {
    val channels = remember(catalog) { catalog.channels() }
    val areas = remember(catalog) {
        val counts = catalog.areas.values.groupingBy { it }.eachCount()
        catalog.areas.entries.sortedBy { it.value.lowercase() }.associate { (id, name) ->
            id to if (counts.getValue(name) > 1) "$name · $id" else name
        }
    }
    val rooms = if (channels.any { it.area_id == null }) areas + ("" to label(S.editor_unassigned)) else areas
    val domains = remember(channels) { channels.map { it.domain }.distinct().sorted() }
    val types = domains.associateWith {
        if (it == "weather") label(S.editor_weather) else domainTitle(it)
    }
    val matches = remember(channels, filters.query, filters.room, filters.type, types) {
        channels.filter { it.matches(filters.query, filters.room, filters.type, types.getValue(it.domain)) }
    }
    val eligible = remember(matches) { matches.filter { it.selectable } }
    val document = draft.document
    val selected = document.access.keys
    val add = eligible.count { it.entity_id !in selected }
    val over = selected.size + add > TileLimit
    val focus = LocalFocusManager.current
    val filterButtons: @Composable RowScope.() -> Unit = {
        ChoiceMenu(label(S.room_filter), filters.room, rooms, Modifier.weight(1f), label(S.room_all)) { filters.room = it }
        ChoiceMenu(label(S.room_type_filter), filters.type, types, Modifier.weight(1f), label(S.room_types)) { filters.type = it }
    }
    LazyColumn(Modifier.fillMaxSize(), state = filters.list, contentPadding = PaddingValues(vertical = Space.md)) {
        if (room != null && room.dashboard == null) item {
            Banner(BannerSeverity.Info, label(S.editor_legacy))
            Spacer(Modifier.height(Space.md))
        }
        if (room == null) item {
            Text(label(S.editor_area), style = MaterialTheme.typography.titleMedium)
            if (areas.isEmpty()) Banner(BannerSeverity.Warning, label(S.editor_no_rooms))
            else {
                Text(label(S.editor_routing), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary)
                ChoiceMenu(label(S.editor_pick_area), draft.area, areas) { draft.area = it.orEmpty() }
            }
            Spacer(Modifier.height(Space.sm))
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                Box(Modifier.weight(2f)) {
                    Search(filters.query, S.room_search) { filters.query = it.take(120) }
                }
                if (!compact) filterButtons()
            }
            if (compact) Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) { filterButtons() }
            val cameraButton: @Composable () -> Unit = {
                FilledTonalButton({ focus.clearFocus(); cameras() }, Modifier.heightIn(min = TouchTarget)) {
                    Icon(Icons.Rounded.Videocam, null)
                    Spacer(Modifier.width(Space.sm))
                    Text(label(S.camera_list))
                }
            }
            val hint: @Composable () -> Unit = {
                Text(label(S.editor_hint), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary)
            }
            if (compact) {
                Box(Modifier.padding(vertical = Space.sm)) { cameraButton() }
                hint()
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                if (!compact) {
                    Box(Modifier.weight(1f)) { hint() }
                    cameraButton()
                }
                if (eligible.isNotEmpty()) TextButton({
                    focus.clearFocus()
                    draft.document = draft.document.select(eligible, add > 0)
                }, enabled = !over) {
                    Text(label(if (add == 0) S.editor_clear else S.editor_select))
                }
            }
            if (over || selected.size >= TileLimit) Banner(BannerSeverity.Warning, label(S.editor_limit))
        }
        if (matches.isEmpty()) item { EmptyState(Icons.Rounded.Search, label(S.editor_none)) }
        items(matches, key = { it.entity_id }) { entry ->
            val checked = entry.entity_id in selected
            val enabled = checked || (entry.selectable && selected.size < TileLimit)
            val name = entry.device_name ?: entry.name
            val detail = listOfNotNull(entry.name.takeUnless { it == name }, rooms[entry.area_id.orEmpty()],
                entry.unit ?: types[entry.domain], label(S.room_unavailable).takeUnless { entry.selectable })
            DeviceLine(TileKind.resolve(entry.metadata()), name, detail.joinToString(" · "),
                Modifier.toggleable(checked, enabled, Role.Checkbox) {
                    focus.clearFocus()
                    draft.document = draft.document.select(listOf(entry), it)
                }, warning = !entry.selectable) {
                Checkbox(checked, onCheckedChange = null, enabled = enabled)
            }
        }
    }
}
