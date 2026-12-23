package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.CatalogEntry
import ai.havencore.companion.pairing.Cell
import ai.havencore.companion.pairing.Tile
import ai.havencore.companion.pairing.displayActions
import ai.havencore.companion.ui.components.Banner
import ai.havencore.companion.ui.components.BannerSeverity
import ai.havencore.companion.ui.components.HavenButton
import ai.havencore.companion.ui.theme.HavenTokens.Layout.ReadingWidth
import ai.havencore.companion.ui.theme.HavenTokens.Layout.TouchTarget
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight

@Composable
private fun <T> Options(current: T, choices: Map<T, String>, select: (T) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
        for ((value, text) in choices) {
            val active = value == current
            Box(Modifier.clip(MaterialTheme.shapes.medium)
                .background(if (active) colors.primaryContainer else colors.surfaceVariant)
                .selectable(active, role = Role.RadioButton) { select(value) }
                .sizeIn(minWidth = TouchTarget, minHeight = TouchTarget)
                .padding(horizontal = Space.md), contentAlignment = Alignment.Center) {
                Text(text, style = MaterialTheme.typography.titleSmall,
                    color = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun HeaderChoice(header: String, change: (String) -> Unit) {
    Options(header, mapOf("compact" to label(S.editor_compact), "thin" to label(S.editor_thin),
        "scenic" to label(S.editor_scenic)), change)
}

@Composable
internal fun EditTile(
    device: DeviceTile, entry: CatalogEntry?, authorized: Boolean,
    columns: Int, cells: Cells, dismiss: () -> Unit, apply: (Tile?, Cells) -> Unit,
) {
    BackHandler(onBack = dismiss)
    val tile = device.tile
    val row = device.row
    var name by remember { mutableStateOf(tile.label.orEmpty()) }
    var precision by remember { mutableStateOf(tile.precision) }
    var actions by remember { mutableStateOf(tile.actions) }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val supported = entry?.controls.orEmpty()
    val choices = displayActions(row.domain).filter { it in supported || it in tile.actions }
    val id = tile.entity_id
    var cell by remember(columns, cells) { mutableStateOf(cells.getValue(id)) }
    val placement = remember(columns, cells, cell) { cells.place(id, cell, columns) }
    EditorSurface(ReadingWidth) { compact ->
        Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(vertical = Space.md), verticalArrangement = Arrangement.spacedBy(Space.lg)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                TileIcon(device.kind, row.state == "on", colors.primary, Modifier.size(TouchTarget))
                Column(Modifier.weight(1f)) {
                    Text(device.title, Modifier.semantics { heading() }, style = type.titleLarge, fontWeight = FontWeight.Medium)
                    Text(listOfNotNull(row.area_name, row.entity_id).joinToString(" · "),
                        color = colors.secondary, style = type.bodyMedium)
                }
                IconButton(dismiss) { Icon(Icons.Rounded.Close, label(S.pair_cancel)) }
            }
            OutlinedTextField(name, { name = it.filterNot(Char::isISOControl).take(80) },
                Modifier.fillMaxWidth(), singleLine = true, label = { Text(label(S.editor_name)) },
                placeholder = { Text(row.device_name ?: row.name) })
            if (row.domain in setOf("sensor", "weather", "climate")) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    Text(label(S.editor_decimals), style = type.titleMedium)
                    Options(precision, mapOf(null to label(S.editor_auto), 0 to "0", 1 to "1", 2 to "2")) { precision = it }
                    val current = if (row.domain == "sensor") device.reading?.let { row.state.toBigDecimal() }
                        else row.current?.toBigDecimal()
                    val value = formatReading(current ?: "21.456".toBigDecimal(), row.unit,
                        if (row.domain == "sensor") row.device_class else "temperature", precision)
                    Text(if (current == null) label(S.editor_example, value) else value,
                        color = colors.primary, style = type.titleLarge)
                }
            }
            HorizontalDivider()
            PositionControls(id, columns, cell, compact) { cell = it }
            if (placement == null) Banner(BannerSeverity.Warning, label(S.arrange_full))
            if (!authorized) {
                Banner(BannerSeverity.Info, label(S.editor_visual))
            } else if (device.kind == TileKind.Camera) {
                Text(label(S.camera_after_save), color = colors.secondary)
            } else if (choices.isNotEmpty()) {
                Column {
                    for (action in choices) {
                        val checked = action in actions
                        val enabled = checked || action in supported
                        Row(Modifier.fillMaxWidth().toggleable(checked, enabled, Role.Checkbox) { allow ->
                            actions = choices.filter { if (it == action) allow else it in actions }
                        }.heightIn(min = TouchTarget), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                            Checkbox(checked, null, enabled = enabled)
                            Text(label(when (action) {
                                "power" -> S.editor_power
                                "brightness" -> S.editor_brightness
                                "speed" -> S.editor_speed
                                else -> S.editor_target
                            }), style = type.titleMedium)
                        }
                    }
                    if (choices.any { it == "speed" || it == "brightness" }) {
                        Text(label(S.editor_levels), color = colors.secondary, style = type.bodyMedium)
                    }
                    if (!supported.containsAll(actions)) Text(label(S.editor_unsupported), color = colors.error)
                }
            } else {
                Text(label(S.editor_limited), color = colors.secondary)
            }
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(vertical = Space.sm), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            if (authorized) TextButton({ apply(null, cells) }, if (compact) Modifier.weight(1f) else Modifier) {
                Text(label(S.editor_remove))
            }
            if (!compact) Spacer(Modifier.weight(1f))
            HavenButton({
                val edited = tile.copy(label = name.trim().ifEmpty { null }, precision = precision, actions = actions)
                apply(edited, checkNotNull(placement))
            }, enabled = placement != null,
                contentPadding = PaddingValues(horizontal = Space.xl, vertical = Space.md)) { Text(label(S.editor_apply)) }
        }
    }
}

@Composable
private fun PositionControls(id: String, columns: Int, cell: Cell, compact: Boolean, update: (Cell) -> Unit) {
    val type = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    Text(label(S.arrange_position), style = type.titleMedium, modifier = Modifier.semantics { heading() })
    @Composable
    fun axis(name: Int, value: Int, range: IntRange, change: (Int) -> Cell) {
        val title = label(name)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ update(change(value - 1)) }, Modifier.size(TouchTarget), enabled = value > range.first) {
                Icon(Icons.Rounded.Remove, label(S.arrange_decrease, title))
            }
            Text(label(S.arrange_value, title, value),
                Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                textAlign = TextAlign.Center, style = type.titleMedium)
            IconButton({ update(change(value + 1)) }, Modifier.size(TouchTarget), enabled = value < range.last) {
                Icon(Icons.Rounded.Add, label(S.arrange_increase, title))
            }
        }
    }
    val axes = listOf<@Composable () -> Unit>(
        { axis(S.arrange_column, cell.x + 1, 1..columns - cell.width + 1) { cell.copy(x = it - 1) } },
        { axis(S.arrange_row, cell.y + 1, 1..MaxRows - cell.height + 1) { cell.copy(y = it - 1) } },
        { axis(S.arrange_width, cell.width, minWidth(id, columns)..columns - cell.x) { cell.copy(width = it) } },
        { axis(S.arrange_height, cell.height, minHeight(id)..minOf(MaxSpan, MaxRows - cell.y)) { cell.copy(height = it) } },
    )
    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        for (line in axes.chunked(if (compact) 1 else 2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                for (axis in line) Surface(Modifier.weight(1f), shape = MaterialTheme.shapes.medium,
                    color = colors.surfaceVariant) { axis() }
            }
        }
    }
    Text(label(S.arrange_neighbors), style = type.bodyMedium, color = colors.secondary)
}
