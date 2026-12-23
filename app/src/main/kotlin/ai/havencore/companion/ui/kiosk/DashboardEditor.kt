package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R
import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens.Dashboard as Grid
import ai.havencore.companion.ui.theme.HavenTokens.Hero
import ai.havencore.companion.ui.theme.HavenTokens.Layout.TouchTarget
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import java.time.ZonedDateTime

/** Lives only inside unlocked Owner settings. Retain the attempted document, never the
 * editor proof, across a failed readback. Retry is always a GET. */
@Composable
internal fun DashboardEditor(controller: DisplayController, lock: () -> Unit, saved: () -> Unit) {
    val state = controller.state
    val draft = controller.draft
    val pairing = remember { state.pairingId to state.origin }
    var submitted by remember { mutableStateOf<Publication?>(null) }
    var lockAfterSave by remember { mutableStateOf(true) }
    var active by remember { mutableStateOf(draft) }
    var notice by remember { mutableStateOf<Int?>(null) }
    if (pairing != (state.pairingId to state.origin)) {
        LaunchedEffect(Unit) { lock() }
        return
    }
    if (draft == null) {
        CompanionScreen(label(S.editor_edit), lock, label(S.editor_lock), close = true) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(Space.lg),
                verticalArrangement = Arrangement.spacedBy(Space.md)) {
                if (state.connection == Connection.Checking) {
                    Banner(BannerSeverity.Progress, label(S.editor_saving))
                } else {
                    Banner(BannerSeverity.Warning, label(if (submitted == null) S.display_offline_body else S.editor_wait))
                    HavenButton(controller::refresh, Modifier.fillMaxWidth()) { Text(label(S.display_retry)) }
                }
            }
        }
        return
    }
    if (draft !== active) {
        LaunchedEffect(draft) {
            val attempt = submitted
            val room = state.room
            when {
                attempt != null && state.publication in listOf(null, PublicationOutcome.Confirmed) &&
                    room != null && attempt.matches(room) -> {
                    if (lockAfterSave) lock() else saved()
                    return@LaunchedEffect
                }
                attempt != null && state.publication != PublicationOutcome.Conflict &&
                    room?.assignment == attempt.assignment && (room?.revision ?: 0) == attempt.revision -> {
                    draft.document = attempt.dashboard
                    draft.area = attempt.area_id
                    notice = if (state.publication == PublicationOutcome.Rejected) S.editor_rejected else S.editor_unconfirmed
                }
                attempt == null && active?.sameBase(state) == true -> {
                    // A transient poll outage ends catalog access. Only restore
                    // unsaved choices if we reloaded the same assignment and revision.
                    draft.document = checkNotNull(active).document
                    draft.area = checkNotNull(active).area
                    notice = null
                }
                else -> notice = S.editor_conflict
            }
            submitted = null
            active = draft
        }
        return
    }
    key(draft) {
        EditSelection(state, draft, notice, lock,
            load = { controller.loadCatalog(draft) },
            camera = { controller.camera(draft, it) },
            save = { lockAfter ->
                if (controller.draft === draft && draft.current(controller.state) &&
                    draft.hasWakeSources(controller.state.preferences) && draft.authorized()) {
                    lockAfterSave = lockAfter
                    submitted = controller.publish(draft)
                }
            })
    }
}

@Composable
internal fun EditorSurface(width: Dp, content: @Composable ColumnScope.(Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val night = colors.background.luminance() < .5f
    val backdrop = if (night) lerp(colors.background, colors.scrim, .3f)
        else lerp(colors.background, colors.primaryContainer, .6f)
    BoxWithConstraints(Modifier.fillMaxSize().background(backdrop).safeDrawingPadding().imePadding(),
        contentAlignment = Alignment.Center) {
        val compact = maxWidth / LocalDensity.current.fontScale < Grid.ThreeColumns
        val inset = !compact && maxHeight >= Hero.Disc * 4
        if (inset) Hills(Modifier.matchParentSize(), night)
        Surface(Modifier.padding(if (inset) Space.xl else Space.xs).widthIn(max = width).fillMaxWidth(),
            shape = if (inset) MaterialTheme.shapes.extraLarge else MaterialTheme.shapes.medium) {
            Column(Modifier.padding(horizontal = if (compact) Space.md else Space.xl)) { content(compact) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditSelection(
    state: DisplayState, draft: OwnerDraft, notice: Int?, lock: () -> Unit,
    load: suspend () -> Unit, save: (Boolean) -> Unit,
    camera: suspend (CatalogEntry?) -> Unit = {},
) {
    val room = state.room
    val document = draft.document
    val catalog = draft.catalog
    val entries = remember(catalog, draft.cameras) {
        (catalog?.channels().orEmpty() + draft.cameras.orEmpty()).associateBy { it.entity_id }
    }
    val live = remember(room) { room?.entities.orEmpty().associateBy { it.entity_id } }
    val readings = remember(document, entries, live) {
        document.tiles.mapNotNull { tile ->
            val id = tile.entity_id
            val entry = entries[id]
            live[id]?.let { row ->
                val preview = (entry?.controls ?: row.liveActions).filter { it in tile.actions }
                row.copy(device_name = row.device_name ?: entry?.device_name, area_name = row.area_name ?: entry?.area_name,
                    device_class = row.device_class ?: entry?.device_class,
                    controllable = preview.isNotEmpty(), actions = preview)
            } ?: entry?.metadata()
        }
    }
    val context = LocalContext.current
    val tiles = remember(document, readings, context) {
        document.devices(readings, context.getString(S.grid_unnamed), context::measurementName)
    }
    val invalid = if (draft.requiresEditor && catalog != null) document.tiles.filterNot {
        if (cameraId.matches(it.entity_id)) draft.approvedCamera(it) else entries[it.entity_id].permits(it)
    }.map { it.entity_id } else emptyList()
    val issue = when {
        !document.validGrids() -> S.arrange_invalid
        !draft.hasWakeSources(state.preferences) -> S.editor_wake
        !draft.requiresEditor -> null
        catalog == null -> S.editor_needed
        draft.area !in catalog.areas -> S.editor_routing
        invalid.any(cameraId::matches) -> S.camera_reselect
        invalid.isNotEmpty() -> S.editor_invalid
        else -> null
    }
    val controls = document.tiles.filter { it.actions.isNotEmpty() && !cameraId.matches(it.entity_id) }
    val original = draft.initial.access
    val added = controls.filter { !original[it.entity_id].orEmpty().containsAll(it.actions) }.map { it.entity_id }
    val total = pluralStringResource(R.plurals.editor_summary, tiles.size, tiles.size, controls.size)
    var choosing by remember { mutableStateOf(room?.dashboard == null && notice == null) }
    var preview by remember(catalog) { mutableStateOf(false) }
    var cameras by remember(catalog) { mutableStateOf(false) }
    val filters = remember(catalog) { DeviceFilters() }
    val arrangement = remember(document.tiles.map { it.entity_id }) { ArrangementState() }
    val afterSave = document.tiles.mapNotNullTo(mutableSetOf()) {
        it.entity_id.takeIf { id -> id !in live && entries[id]?.available == true }
    }
    if (preview) {
        BackHandler { preview = false }
        DeviceDashboard(document, readings, state.preferences, ZonedDateTime.now(), owner = { preview = false },
            afterSave = afterSave)
        return
    }
    if (!choosing) {
        ArrangeTiles(draft, arrangement, tiles, afterSave, invalid, added, total,
            choose = { choosing = true }, lock = lock, preview = { preview = true },
            canSave = issue == null && document != room?.dashboard, save = save) {
            if (notice != null) Banner(BannerSeverity.Warning, label(notice))
            if (issue != null && !(issue == S.editor_needed && notice == S.editor_rejected)) {
                Banner(BannerSeverity.Warning, label(issue))
            }
            if (added.isNotEmpty()) {
                Banner(BannerSeverity.Info, pluralStringResource(R.plurals.editor_new_count, added.size, added.size),
                    icon = Icons.Rounded.TouchApp)
            }
            if (document.tiles.any { cameraId.matches(it.entity_id) && it.entity_id !in original }) {
                Banner(BannerSeverity.Info, label(S.camera_after_save), icon = Icons.Rounded.Videocam)
            }
            if (tiles.any { it.duplicate }) Banner(BannerSeverity.Warning, label(S.grid_duplicates))
            if (catalog != null) Text(label(S.editor_public), color = MaterialTheme.colorScheme.secondary,
                style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    EditorSurface(Grid.ThreeColumns + TouchTarget * 2) { compact ->
        Row(Modifier.fillMaxWidth().padding(vertical = if (compact) Space.xs else Space.md),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label(S.grid_owner), Modifier.semantics { heading() },
                    style = if (compact) type.titleMedium else type.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text(room?.room ?: catalog?.areas?.get(draft.area) ?: label(S.editor_setup),
                    color = colors.secondary, style = type.bodySmall, maxLines = 2)
            }
            TextButton(lock, Modifier.heightIn(min = TouchTarget)) { Text(label(S.pair_cancel)) }
        }
        if (cameras && catalog != null) {
            CameraPicker(draft, camera) { cameras = false }
            return@EditorSurface
        }
        EditorTabs(true, Modifier.fillMaxWidth()) { choosing = it }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (catalog == null) LoadingCatalog(load)
            else DevicePicker(catalog, draft, room, filters, compact) { cameras = true }
        }
        if (WindowInsets.isImeVisible) return@EditorSurface
        HorizontalDivider()
        val summary: @Composable () -> Unit = {
            Text(total, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = colors.secondary,
                style = type.bodyMedium)
        }
        if (compact) Box(Modifier.padding(top = Space.sm)) { summary() }
        Row(Modifier.fillMaxWidth().padding(vertical = Space.sm), horizontalArrangement = Arrangement.spacedBy(Space.sm),
            verticalAlignment = Alignment.CenterVertically) {
            if (!compact) Box(Modifier.weight(1f)) { summary() }
            HavenButton({ choosing = false }, if (compact) Modifier.fillMaxWidth() else Modifier,
                enabled = catalog != null || room != null || tiles.isNotEmpty()) {
                Text(label(S.editor_review))
            }
        }
    }
}

@Composable
internal fun EditorTabs(choosing: Boolean, modifier: Modifier, choose: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Row(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Space.sm),
        verticalAlignment = Alignment.CenterVertically) {
        for (picker in listOf(true, false)) {
            val active = choosing == picker
            Box(Modifier.weight(1f).clip(MaterialTheme.shapes.medium)
                .then(if (active) Modifier.background(colors.secondaryContainer) else Modifier)
                .selectable(active, role = Role.Tab) { choose(picker) }
                .heightIn(min = TouchTarget).padding(Space.xs), contentAlignment = Alignment.Center) {
                Text(label(if (picker) S.editor_choose else S.editor_tiles), style = type.titleSmall,
                    color = if (active) colors.onSecondaryContainer else colors.secondary)
            }
        }
    }
}

@Composable
internal fun DeviceLine(
    kind: TileKind, title: String, description: String, modifier: Modifier,
    warning: Boolean = false, highlight: Boolean = false, end: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).then(modifier)
        .heightIn(min = TouchTarget).padding(horizontal = Space.sm, vertical = Space.md),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        TileIcon(kind, false, if (warning) colors.secondary else colors.primary, Modifier.size(Space.xxl))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodyMedium,
                color = when { warning -> colors.error; highlight -> colors.primary; else -> colors.secondary })
        }
        end()
    }
    HorizontalDivider(color = colors.outlineVariant)
}
