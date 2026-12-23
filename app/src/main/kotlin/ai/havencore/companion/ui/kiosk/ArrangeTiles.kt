package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens.Dashboard as Grid
import ai.havencore.companion.ui.theme.HavenTokens.Layout.TouchTarget
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow

/** Scoped to a single draft and selection of IDs. Undo never restores old grants or names. */
internal class ArrangementState {
    var selected by mutableStateOf<String?>(null)
    private val widths = mutableMapOf<Int, GridEdits>()
    fun at(columns: Int) = widths.getOrPut(columns) { GridEdits(columns) }
}

internal class GridEdits(val columns: Int) {
    val scroll = ScrollState(0)
    var reveal by mutableStateOf<String?>(null)
    private data class Undo(val id: String, val cells: Cells?)
    private val history = mutableStateListOf<Undo>()
    val canUndo get() = history.isNotEmpty()

    fun change(doc: LayoutDocument, id: String, before: Cells, after: Cells): LayoutDocument {
        if (before == after) return doc
        // If this width had no saved layout, undo restores automatic packing too.
        history.add(Undo(id, before.takeIf { columns.toString() in doc.tiles.first().grids }))
        if (history.size > 64) history.removeAt(0)
        return doc.withGrid(columns, after)
    }

    fun undo(doc: LayoutDocument): LayoutDocument {
        val step = history.removeAt(history.lastIndex)
        reveal = step.id
        return doc.withGrid(columns, step.cells)
    }
}

@Composable
internal fun ArrangeTiles(
    draft: OwnerDraft, state: ArrangementState, tiles: List<DeviceTile>, afterSave: Set<String>,
    invalid: List<String>, added: List<String>, total: String, choose: () -> Unit, lock: () -> Unit,
    preview: () -> Unit, canSave: Boolean, save: (Boolean) -> Unit, notices: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val background = lerp(colors.background, colors.primaryContainer, .14f)
    val doc = draft.document
    BoxWithConstraints(Modifier.fillMaxSize().background(background).safeDrawingPadding()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns = gridColumns(maxWidth / scale)
        val compact = columns < 3
        val gutter = (maxWidth * .04f).coerceIn(Space.lg, TouchTarget)
        val gap = (maxWidth * .0128f).coerceIn(Space.md, Space.xl)
        val unit = (maxHeight * .14f - gap).coerceIn(Grid.CellMin, Grid.CellMax)
            .coerceAtLeast(Grid.CellMin * scale)
        val edits = state.at(columns)
        val cells = remember(doc, columns) { placeTiles(tiles, columns, filtered = false) }
        val selected = tiles.find { it.tile.entity_id == state.selected }
            ?: tiles.find { it.kind.rows > 1 } ?: tiles.firstOrNull()
        val id = selected?.tile?.entity_id
        var details by remember(draft.catalog, columns) { mutableStateOf(false) }
        if (details && selected != null && id != null) {
            val entry = draft.catalog?.entities?.find { it.entity_id == id }
            EditTile(selected, entry, draft.catalog != null, columns, cells, dismiss = { details = false }) { tile, next ->
                val changed = doc.copy(tiles = doc.tiles.mapNotNull { if (it.entity_id == id) tile else it })
                draft.document = edits.change(changed, id, cells, next)
                if (next != cells) edits.reveal = id
                details = false
            }
            return@BoxWithConstraints
        }
        // Never put an intermediate drag in the draft, preview, or a publication.
        val gesture = remember(doc, draft.catalog, maxWidth, maxHeight, scale) { mutableStateOf<GridDrag?>(null) }
        val active = gesture.value
        val visible = active?.placement ?: cells
        var blocked by remember(doc, columns) { mutableStateOf(false) }
        val free = active == null
        BackHandler(!free) {
            active?.cancelled = true
            gesture.value = null
        }
        fun commit(key: String, next: Cells?, reveal: Boolean) {
            blocked = next == null
            if (next == null || doc != draft.document) return
            draft.document = edits.change(doc, key, cells, next)
            if (reveal) edits.reveal = key
        }
        val header: @Composable () -> Unit = {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.md), verticalAlignment = Alignment.CenterVertically) {
                if (!compact) Text(label(S.editor_header), color = colors.onSurface, style = type.titleSmall)
                HeaderChoice(doc.header) { if (free) draft.document = doc.copy(header = it) }
            }
        }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().background(colors.surface).padding(horizontal = gutter, vertical = Space.sm),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                EditorTabs(false, if (compact) Modifier.fillMaxWidth() else Modifier.width(Grid.TwoColumns)) {
                    if (free && it) choose()
                }
                if (!compact) {
                    Spacer(Modifier.weight(1f))
                    header()
                }
            }
            if (id != null) {
                val cell = visible.getValue(id)
                Row(Modifier.fillMaxWidth().padding(horizontal = gutter).padding(top = Space.xs),
                    horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        val size = if (columns == 1) S.arrange_small_size else S.arrange_size
                        Text(label(size, selected.title, cell.width, cell.height),
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = colors.onBackground, style = type.titleSmall,
                            maxLines = if (columns == 1) 2 else 1, overflow = TextOverflow.Ellipsis)
                        if (!compact) Text(label(S.arrange_tip), style = type.bodySmall, color = colors.secondary)
                    }
                    val undo = {
                        draft.document = edits.undo(doc)
                        state.selected = edits.reveal
                    }
                    if (compact) IconButton(undo, Modifier.size(TouchTarget), enabled = free && edits.canUndo) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, label(S.arrange_undo),
                            tint = if (free && edits.canUndo) colors.primary else colors.onBackground.copy(alpha = .38f))
                    } else TextButton(undo, enabled = free && edits.canUndo, modifier = Modifier.heightIn(min = TouchTarget)) {
                        Text(label(S.arrange_undo))
                    }
                    HavenTonalButton({ details = true }, enabled = free, modifier = Modifier.heightIn(min = TouchTarget),
                        contentPadding = PaddingValues(Space.md), shape = MaterialTheme.shapes.medium) {
                        Text(label(S.arrange_edit))
                    }
                }
            }
            if (blocked) {
                Banner(BannerSeverity.Warning, label(S.arrange_full), Modifier.padding(horizontal = gutter))
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                EditorGrid(tiles, cells, visible, edits, id, gutter, unit, gap, afterSave, added, invalid,
                    gesture, select = {
                        state.selected = it
                        blocked = false
                    },
                    edit = { details = true }, commit = { key, next, reveal -> commit(key, next, reveal) }) {
                    if (compact) {
                        header()
                        if (tiles.isNotEmpty()) Text(label(S.arrange_tip), style = type.bodyMedium, color = colors.secondary)
                    }
                    notices()
                    if (tiles.isEmpty()) CompositionLocalProvider(LocalContentColor provides colors.onBackground) {
                        EmptyState(Icons.Rounded.Dashboard, label(S.display_published_empty), label(S.editor_empty))
                    }
                }
            }
            HorizontalDivider()
            Column(Modifier.fillMaxWidth().background(colors.surface).padding(horizontal = gutter, vertical = Space.sm)) {
                val summary: @Composable () -> Unit = {
                    Text(total, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = colors.secondary, style = type.bodyMedium)
                }
                val cancel: @Composable () -> Unit = {
                    TextButton(lock, Modifier.heightIn(min = TouchTarget), enabled = free) { Text(label(S.pair_cancel)) }
                }
                val saveAndLock: @Composable (Modifier) -> Unit = { modifier ->
                    HavenButton({ save(true) }, modifier.heightIn(min = TouchTarget), enabled = free && canSave,
                        shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(Space.sm)) {
                        Text(label(S.display_save), textAlign = TextAlign.Center)
                    }
                }
                if (compact) Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { summary() }
                    cancel()
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (!compact) {
                        Box(Modifier.weight(1f)) { summary() }
                        cancel()
                    }
                    val button = (if (compact) Modifier.weight(1f) else Modifier).heightIn(min = TouchTarget)
                    HavenTonalButton(preview, button, enabled = free, shape = MaterialTheme.shapes.medium,
                        contentPadding = PaddingValues(Space.sm)) { Text(label(S.editor_preview)) }
                    HavenOutlinedButton({ save(false) }, button, enabled = free && canSave,
                        shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(Space.sm)) {
                        Text(label(S.editor_save))
                    }
                    if (columns > 1) saveAndLock(button)
                }
                if (columns == 1) saveAndLock(Modifier.fillMaxWidth().padding(top = Space.sm))
            }
        }
    }
}
