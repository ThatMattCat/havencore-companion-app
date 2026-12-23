package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens.Layout.TouchTarget
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import ai.havencore.companion.ui.today.Search
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun CameraConsent(room: Dashboard, options: DisplayPreferences, change: (DisplayPreferences) -> Unit) {
    val ids = room.cameraIds
    if (ids.isEmpty()) return
    Text(label(S.camera_consent), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    Text(label(S.camera_explain), color = MaterialTheme.colorScheme.secondary)
    for (item in room.dashboard!!.devices(room.entities, label(S.grid_unnamed))) {
        val id = item.tile.entity_id
        if (id !in ids) continue
        val checked = id in options.liveCameras
        DeviceLine(TileKind.Camera, item.title, id, Modifier.toggleable(checked, role = Role.Switch) {
            change(options.copy(liveCameras = if (it) options.liveCameras + id else options.liveCameras - id))
        }) { Switch(checked, null) }
    }
}

@Composable
internal fun CameraPicker(draft: OwnerDraft, check: suspend (CatalogEntry?) -> Unit, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var choice by remember { mutableStateOf<CatalogEntry?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val rows = draft.cameras
    suspend fun submit(camera: CatalogEntry?) {
        busy = true
        error = null
        try {
            check(camera)
            choice = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = if (e is NoCameraSpace) S.arrange_full else when ((e as? RoomError)?.status) {
                404, 405 -> S.editor_old
                409 -> S.editor_conflict
                410 -> S.room_unavailable
                422 -> S.camera_unsupported
                else -> S.camera_error
            }
        } finally {
            busy = false
        }
    }
    LaunchedEffect(Unit) { if (rows == null) submit(null) }
    BackHandler(onBack = back)
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(back, Modifier.size(TouchTarget)) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, label(S.editor_choose))
        }
        Text(label(S.camera_list), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = Space.sm)) {
        item {
            Text(label(S.camera_pick), color = MaterialTheme.colorScheme.secondary)
            Spacer(Modifier.height(Space.md))
            if (rows != null) Search(query, S.room_search) { query = it.take(120) }
            else if (busy) Banner(BannerSeverity.Progress, label(S.camera_loading))
            else error?.let {
                Banner(BannerSeverity.Error, label(it), actionLabel = label(S.display_retry),
                    onAction = { scope.launch { submit(null) } })
            }
        }
        val matches = rows?.filter { it.matches(query, null, null, "") }.orEmpty()
        if (rows != null && matches.isEmpty()) item { EmptyState(Icons.Rounded.Videocam, label(S.editor_none)) }
        if (draft.document.tiles.size >= TileLimit) item { Banner(BannerSeverity.Warning, label(S.editor_limit)) }
        items(matches, key = { it.entity_id }) { entry ->
            val id = entry.entity_id
            val selected = draft.document.tiles.find { it.entity_id == id }
            val checked = selected != null && draft.approvedCamera(selected)
            val enabled = checked || entry.streamable && (selected != null || draft.document.tiles.size < TileLimit)
            val mode = label(when {
                entry.streamable -> S.camera_permission
                entry.camera_mode == "snapshot_only" -> S.camera_snapshot
                else -> S.room_unavailable
            })
            val detail = listOfNotNull(entry.area_name, mode, id).joinToString(" · ")
            DeviceLine(TileKind.Camera, entry.name, detail, Modifier.toggleable(checked, enabled, Role.Checkbox) {
                if (it) {
                    error = null
                    choice = entry
                } else {
                    draft.document = draft.document.copy(tiles = draft.document.tiles.filterNot { tile -> tile.entity_id == id })
                }
            }, warning = !entry.streamable) { Checkbox(checked, null, enabled = enabled) }
        }
    }
    choice?.let { entry ->
        fun cancel() { if (!busy) choice = null }
        AlertDialog(onDismissRequest = ::cancel, icon = { Icon(Icons.Rounded.Videocam, null) },
            title = { Text(label(S.camera_confirm, entry.name)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.md)) {
                    Text(entry.entity_id, style = MaterialTheme.typography.titleSmall)
                    Text(label(S.camera_explain))
                    Text(label(S.camera_after_save))
                    if (busy) Banner(BannerSeverity.Progress, label(S.camera_checking))
                    error?.let { Banner(BannerSeverity.Error, label(it)) }
                }
            },
            confirmButton = {
                HavenButton({ scope.launch { submit(entry) } }, enabled = !busy) { Text(label(S.camera_add)) }
            },
            dismissButton = { TextButton(::cancel, enabled = !busy) { Text(label(S.pair_cancel)) } })
    }
}
