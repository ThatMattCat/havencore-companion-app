package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.Cell
import ai.havencore.companion.ui.components.Banner
import ai.havencore.companion.ui.components.BannerSeverity
import ai.havencore.companion.ui.components.HavenTonalButton
import ai.havencore.companion.ui.components.StatusPill
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Hero
import ai.havencore.companion.ui.theme.HavenTokens.Layout.TouchTarget
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp

/** Measure in visual order. Increase a row only when its contents need the extra space
 * (e.g. a one-cell thermostat, a long name or large print). Preserve gaps and spans. */
@Composable
internal fun DeviceGrid(
    tiles: List<DeviceTile>, columns: Int, filtered: Boolean, gap: Dp, unit: Dp, width: Dp, live: GridControls?,
    afterSave: Set<String> = emptySet(),
) {
    val placed = remember(tiles, columns, filtered) {
        val cells = placeTiles(tiles, columns, filtered)
        tiles.map { it to cells.getValue(it.tile.entity_id) }
            .sortedBy { (_, cell) -> cell.y * columns + cell.x }
    }
    var expanded by remember { mutableStateOf<String?>(null) }
    var paused by rememberSaveable { mutableStateOf(emptyList<String>()) }
    Layout(content = {
        for ((item, cell) in placed) key(item.tile.entity_id) {
            val span = (width + gap) * cell.width / columns - gap
            val id = item.tile.entity_id
            if (item.kind == TileKind.Camera) {
                CameraTile(item, live, expanded, id in paused,
                    expand = { expanded = if (it) id else null },
                    pause = { paused = if (it) paused + id else paused - id })
            } else DeviceCard(item, cell, span, live, live == null && id in afterSave)
        }
    }) { children, constraints ->
        val gutter = gap.roundToPx()
        val rows = IntArray(placed.maxOf { it.second.y + it.second.height }) { unit.roundToPx() }
        fun left(x: Int) = (constraints.maxWidth + gutter) * x / columns
        fun Cell.pixels() = left(x + this.width) - left(x) - gutter
        for ((index, child) in children.withIndex()) {
            val cell = placed[index].second
            val need = child.minIntrinsicHeight(cell.pixels())
            val last = cell.y + cell.height - 1
            val preceding = (cell.y until last).sumOf { rows[it] + gutter }
            rows[last] = maxOf(rows[last], need - preceding)
        }
        val top = rows.runningFold(0) { sum, row -> sum + row + gutter }
        val measured = children.mapIndexed { i, child ->
            val cell = placed[i].second
            child.measure(Constraints.fixed(cell.pixels(), top[cell.y + cell.height] - top[cell.y] - gutter))
        }
        layout(constraints.maxWidth, top.last() - gutter) {
            measured.forEachIndexed { i, child ->
                val cell = placed[i].second
                child.placeRelative(left(cell.x), top[cell.y])
            }
        }
    }
}

@Composable
private fun DeviceCard(item: DeviceTile, cell: Cell, width: Dp, live: GridControls?, afterSave: Boolean) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val row = item.row
    val kind = item.kind
    val active = row.state == "on"
    val unavailable = row.unavailable && !afterSave
    val power = "power" in item.controls
    val level = "speed" in item.controls || "brightness" in item.controls
    val separateSwitch = item.tile.actions.any { it == "speed" || it == "brightness" }
    val thermal = kind == TileKind.Climate
    val pending = live?.pending == row.entity_id
    val enabled = live != null && live.pending == null
    val tall = cell.height > 1 && kind.rows > 1
    val narrow = width / LocalDensity.current.fontScale < TouchTarget * 4
    val stepperAtTop = thermal && item.writable && tall && width >= TouchTarget * 4 + Space.lg
    val levelAtTop = level && tall && !narrow && width >= TouchTarget * 4 + Space.lg
    val prominent = active && kind.rows > 1
    val accent = if (kind == TileKind.Light) colors.tertiary else colors.primary
    val ink by animateColorAsState(when {
        unavailable -> colors.error
        prominent -> accent
        kind.rows > 1 -> colors.secondary
        else -> colors.primary
    }, tween(HavenTokens.Motion.Standard), label = "Device state")
    val glow = if (kind == TileKind.Light) colors.tertiaryContainer else colors.primaryContainer
    val tint by animateColorAsState(if (prominent) lerp(colors.surface, glow, .74f) else colors.surface,
        tween(HavenTokens.Motion.Standard), label = "Power")
    val shape = MaterialTheme.shapes.medium
    val frame = Modifier.clip(shape).background(Brush.linearGradient(listOf(tint, colors.surface)))
        .then(if (prominent) Modifier.border(HavenTokens.Dashboard.Border, ink.copy(.24f), shape)
            .drawBehind {
                val center = Offset(size.minDimension * .25f, size.minDimension * .25f)
                val halo = Brush.radialGradient(listOf(ink.copy(.2f), ink.copy(0f)), center, size.minDimension * .37f)
                drawRect(halo)
            } else Modifier.border(HavenTokens.Layout.Border, colors.outlineVariant, shape))
    val context = LocalContext.current
    val spoken = remember(item, context) { item.reading?.let { context.describe(item.title, it) } }
    // A tap near the level picker must never operate power.
    val interaction = if (power && !separateSwitch && live != null) Modifier.toggleable(active, enabled, Role.Switch) {
        row.command(live.room)?.let(live.change)
    } else Modifier.semantics(mergeDescendants = true) {
        if (spoken != null) contentDescription = spoken
    }
    val value = if (afterSave) label(S.editor_after_save)
        else item.reading?.display() ?: readingValue(row, narrow = thermal, tile = item.tile)
    val padding = when {
        tall && !narrow -> Space.lg
        narrow -> Space.sm
        else -> Space.md
    }
    val emblem: @Composable () -> Unit = {
        TileIcon(kind, active, ink, Modifier.size(when {
            tall -> (width * .27f).coerceIn(TouchTarget, if (thermal) TouchTarget + Space.lg else Hero.InnerDisc)
            narrow -> Space.xxl
            else -> TouchTarget
        }))
    }
    val stepper: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            for (direction in listOf(-1, 1)) {
                val command = live?.let { row.command(it.room, direction) }
                FilledTonalIconButton({ if (command != null) live.change(command) },
                    Modifier.size(TouchTarget), enabled = enabled && command != null) {
                    Icon(if (direction < 0) Icons.Rounded.Remove else Icons.Rounded.Add,
                        label(if (direction < 0) S.display_lower else S.display_raise, item.title, measure(row.step, row.unit)))
                }
            }
        }
    }
    var adjusting by remember(item, enabled) { mutableStateOf(false) }
    val levelTitle = label(if (kind == TileKind.Fan) S.room_speed else S.room_brightness)
    val levelDescription = label(S.grid_adjust, levelTitle, item.title)
    if (adjusting && live != null) LevelDialog(item, levelTitle, live) { adjusting = false }
    val indicator: @Composable () -> Unit = {
        if (power) {
            val toggle = if (separateSwitch && live != null) {
                Modifier.toggleable(active, enabled, Role.Switch) { row.command(live.room)?.let(live.change) }
                    .semantics { contentDescription = item.title }
            } else Modifier
            Box(toggle.sizeIn(minWidth = TouchTarget, minHeight = TouchTarget), contentAlignment = Alignment.Center) {
                Switch(active, null, enabled = enabled, colors = SwitchDefaults.colors(checkedTrackColor = accent,
                    checkedThumbColor = if (kind == TileKind.Light) colors.onTertiary else colors.onPrimary))
            }
        } else if (kind.rows > 1 && !item.writable && !unavailable) {
            val status = label(if (afterSave && item.tile.actions.isNotEmpty()) S.editor_new else S.grid_view)
            if (tall && !narrow) StatusPill(status, colors.secondaryContainer, colors.onSecondaryContainer)
            else Text(status, style = type.labelMedium, color = colors.secondary)
        }
    }
    val description: @Composable () -> Unit = {
        Text(item.title, color = if (kind.rows == 1) colors.secondary else colors.onSurface,
            style = if (tall) type.titleLarge else type.bodyLarge,
            fontWeight = if (kind.rows > 1) FontWeight.Medium else FontWeight.Normal)
        if (pending) {
            Text(label(S.display_pending), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = type.titleMedium, color = colors.primary)
        } else {
            Text(value, color = when {
                unavailable -> colors.error
                afterSave -> colors.secondary
                prominent -> ink
                kind.rows > 1 -> colors.secondary
                else -> colors.onSurface
            }, style = when {
                row.unavailable || kind.rows > 1 || value.length > 12 -> type.titleMedium
                narrow || value.length > 8 -> type.headlineSmall
                else -> type.headlineLarge
            }, fontWeight = if (kind.rows == 1) FontWeight.Medium else FontWeight.Normal)
        }
    }
    Column(frame.then(interaction).padding(horizontal = padding, vertical = if (tall) padding else Space.sm),
        verticalArrangement = if (tall) Arrangement.SpaceBetween else Arrangement.Center) {
        if (tall) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top) {
                emblem()
                if (stepperAtTop) stepper() else if (levelAtTop) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                        FilledTonalIconButton({ adjusting = true }, Modifier.size(TouchTarget), enabled = enabled) {
                            Icon(Icons.Rounded.Tune, levelDescription)
                        }
                        indicator()
                    }
                } else indicator()
            }
            Column { description() }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                if (!narrow || kind.rows == 1) emblem()
                Column(Modifier.weight(1f)) {
                    description()
                    if (!power) indicator()
                }
                if (power) indicator()
            }
        }
        if (thermal && item.writable && !stepperAtTop) stepper()
        if (level && !levelAtTop) {
            HavenTonalButton({ adjusting = true }, Modifier.fillMaxWidth().heightIn(min = TouchTarget)
                .semantics { contentDescription = levelDescription }, enabled = enabled,
                contentPadding = PaddingValues(horizontal = Space.sm, vertical = Space.xs)) {
                Text(levelTitle)
            }
        }
        if (live?.reportFor == row.entity_id && live.notice != null) {
            Banner(if (live.notice == S.display_confirmed) BannerSeverity.Info else BannerSeverity.Warning,
                label(live.notice), Modifier.padding(top = Space.sm).semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}
