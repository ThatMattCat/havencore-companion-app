package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenDarkColors
import ai.havencore.companion.ui.theme.HavenTokens.Hero
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Motion
import ai.havencore.companion.ui.theme.HavenTokens.Radius
import ai.havencore.companion.ui.theme.HavenTokens.Dashboard as Grid
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import android.text.format.DateFormat
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

internal fun gridColumns(scaledWidth: Dp) = when {
    scaledWidth >= Grid.FourColumns -> 4
    scaledWidth >= Grid.ThreeColumns -> 3
    scaledWidth >= Grid.TwoColumns -> 2
    else -> 1
}

/** Omit this capability in preview. Neither the clock nor the filters modify the document. */
internal class GridControls(
    val room: Dashboard, val pending: String?, val reportFor: String?, val notice: Int?,
    val change: (DisplayCommand) -> Unit,
    val editing: (Boolean) -> Unit = {},
    val cameras: DisplayController? = null, val optedIn: Set<String> = emptySet(),
)

@Composable
internal fun DeviceDashboard(
    document: LayoutDocument, readings: List<Reading>, preferences: DisplayPreferences, now: ZonedDateTime,
    owner: () -> Unit, live: GridControls? = null,
    afterSave: Set<String> = emptySet(),
    actions: @Composable (wide: Boolean) -> Unit = {}, messages: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val background = if (colors.background.luminance() < .5f) colors.background
        else lerp(colors.background, colors.primaryContainer, .25f)
    val context = LocalContext.current
    val tiles = remember(document, readings, context) {
        document.devices(readings, context.getString(S.grid_unnamed), context::measurementName)
    }
    val preview = live == null
    Surface(Modifier.fillMaxSize(), color = background, contentColor = colors.onBackground) {
        BoxWithConstraints(Modifier.safeDrawingPadding()) {
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val width = maxWidth / scale
            val columns = gridColumns(width)
            val gutter = (maxWidth * .03f).coerceIn(Space.lg, Space.xxl)
            val gap = (maxWidth * .0128f).coerceIn(Space.md, Space.xl)
            val unit = if (maxHeight > maxWidth) Grid.PortraitCell
                else (maxHeight * .148f - gap - Space.xs).coerceIn(Grid.CellMin, Grid.CellMax)
            var scenic by remember(document.header) { mutableStateOf(document.header == "scenic") }
            val thin = !scenic && document.header == "thin"
            val height = when {
                scenic -> (maxHeight * .39f).coerceIn(Grid.ScenicMin, Grid.ScenicMax)
                thin -> Grid.Thin
                else -> (maxHeight * .17f).coerceIn(Grid.CompactMin, Grid.CompactMax)
            }
            val groups = TileGroup.entries.filter { group -> tiles.any { it.kind.group == group } }
            var filter by remember(document) { mutableStateOf(TileGroup.All) }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                PanoramaHeader(now, width, gutter, height, background, preferences, scenic, thin,
                    toggle = { scenic = !scenic }, preview, owner, actions)
                Column(Modifier.fillMaxWidth().padding(horizontal = gutter).padding(top = Space.sm, bottom = Space.xxl),
                    verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    messages()
                    if (preview && tiles.any { it.duplicate }) Banner(BannerSeverity.Warning, label(S.grid_duplicates))
                    if (tiles.isEmpty()) {
                        EmptyState(Icons.Rounded.Dashboard, label(S.display_published_empty),
                            modifier = Modifier.fillMaxWidth().heightIn(min = this@BoxWithConstraints.maxHeight * .52f))
                    } else {
                        val controls: @Composable () -> Unit = {
                            if (groups.size > 1) Filters(groups, filter) { filter = it }
                        }
                        val stacked = width < Grid.ThreeColumns || (preview || groups.size > 5) && width < Grid.FourColumns
                        Row(Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(label(if (preview) S.grid_preview else S.home_devices),
                                Modifier.weight(1f).semantics { heading() },
                                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
                            if (!stacked) controls()
                        }
                        if (stacked) controls()
                        val visible = tiles.filter { filter == TileGroup.All || it.kind.group == filter }
                        DeviceGrid(visible, columns, filter != TileGroup.All, gap, unit,
                            this@BoxWithConstraints.maxWidth - gutter * 2, live, afterSave)
                    }
                }
            }
        }
    }
}

@Composable
private fun Filters(groups: List<TileGroup>, selected: TileGroup, select: (TileGroup) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup()) {
        for (group in listOf(TileGroup.All) + groups) {
            val active = selected == group
            Box(Modifier.clip(Radius.pill)
                .then(if (active) Modifier.background(colors.secondaryContainer) else Modifier)
                .selectable(active, role = Role.Tab) { select(group) }
                .sizeIn(minWidth = Layout.TouchTarget, minHeight = Layout.TouchTarget)
                .padding(horizontal = Space.lg), contentAlignment = Alignment.Center) {
                Text(label(group.title), style = MaterialTheme.typography.titleSmall,
                    color = if (active) colors.onSecondaryContainer else colors.secondary)
            }
        }
    }
}

@Composable
private fun PanoramaHeader(
    now: ZonedDateTime, width: Dp, gutter: Dp, height: Dp, background: Color, preferences: DisplayPreferences,
    scenic: Boolean, thin: Boolean, toggle: () -> Unit, preview: Boolean, owner: () -> Unit,
    actions: @Composable (Boolean) -> Unit,
) {
    val wide = width >= Grid.FourColumns + Hero.Disc
    val stacked = width < Layout.TouchTarget * 11
    Box(Modifier.fillMaxWidth().animateContentSize(tween(Motion.Slow)).heightIn(min = height),
        contentAlignment = Alignment.Center) {
        if (preferences.hills) Panorama(Modifier.matchParentSize(), background, scenic || !wide || preview, stacked)
        val buttons: @Composable () -> Unit = {
            HeaderControls(preferences.hills) {
                actions(wide)
                val exit = if (preview) Icons.Rounded.Close else Icons.Rounded.Lock
                val title = label(if (preview) S.grid_back else S.display_owner)
                if (wide || preview && width > Grid.TwoColumns) {
                    TextButton(owner, Modifier.heightIn(min = Layout.TouchTarget).semantics {
                        if (!preview) contentDescription = title
                    }) {
                        Icon(exit, null)
                        Spacer(Modifier.width(Space.sm))
                        Text(label(if (preview) S.grid_back else S.grid_owner))
                        Spacer(Modifier.width(Space.sm))
                    }
                } else IconButton(owner, Modifier.size(Layout.TouchTarget)) { Icon(exit, title) }
            }
        }
        Column(Modifier.padding(horizontal = gutter, vertical = Space.sm),
            verticalArrangement = Arrangement.spacedBy(Space.sm)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    val ink = if (preferences.hills) HavenDarkColors.onSurface else LocalContentColor.current
                    CompositionLocalProvider(LocalContentColor provides ink) {
                        Moment(now, scenic, thin, width, preferences.avatar, toggle)
                    }
                }
                if (!stacked) Box(Modifier.align(if (scenic) Alignment.Top else Alignment.CenterVertically)) { buttons() }
            }
            if (stacked) buttons()
        }
    }
}

@Composable
internal fun GridVoice(wide: Boolean, mic: Boolean, enabled: Boolean, ask: () -> Unit) {
    val icon = if (mic) Icons.Rounded.GraphicEq else Icons.Rounded.MicOff
    if (wide) TextButton(ask, enabled = mic && enabled, modifier = Modifier.heightIn(min = Layout.TouchTarget)) {
        Spacer(Modifier.width(Space.sm))
        Icon(icon, null)
        Spacer(Modifier.width(Space.sm))
        Text(label(S.selene_ask), style = MaterialTheme.typography.titleMedium)
    } else IconButton(ask, Modifier.size(Layout.TouchTarget), enabled = mic && enabled) {
        Icon(icon, label(S.selene_ask))
    }
}

@Composable
private fun Moment(now: ZonedDateTime, scenic: Boolean, thin: Boolean, width: Dp, avatar: Boolean, toggle: () -> Unit) {
    val type = MaterialTheme.typography
    val use24 = DateFormat.is24HourFormat(LocalContext.current)
    val time = now.format(DateTimeFormatter.ofPattern(if (use24) "HH:mm" else "h:mm"))
    val date = now.format(DateTimeFormatter.ofPattern(if (scenic) "EEEE, MMMM d" else "EEEE\nMMMM d"))
    val expanded = label(if (scenic) S.expanded else S.collapsed)
    Row(Modifier.clip(MaterialTheme.shapes.medium).semantics { stateDescription = expanded }
        .clickable(onClickLabel = label(if (scenic) S.grid_collapse else S.grid_expand), role = Role.Button, onClick = toggle)
        .heightIn(min = Layout.TouchTarget), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        val moonSize = when {
            !scenic -> Layout.TouchTarget
            width < Grid.TwoColumns -> Hero.InnerDisc
            else -> Hero.Disc
        }
        if (avatar) KioskAvatar(MoonFace(), Modifier.size(moonSize), drift = false)
        else if (!scenic && width >= Grid.ThreeColumns) HavenMark()
        Column(Modifier.weight(1f, fill = false)) {
            BoxWithConstraints {
                val size = with(LocalDensity.current) {
                    val target = when {
                        scenic -> (width * .094f).coerceAtLeast(Hero.Icon)
                        thin -> Space.xxl
                        else -> (width * .052f).coerceIn(Hero.Icon, Hero.InnerDisc)
                    }
                    minOf(target, maxWidth / (if (use24) 2.8f else 3.5f)).toSp()
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Text(time, Modifier.alignByBaseline(), maxLines = 1, fontWeight = FontWeight.Medium,
                        style = type.displayLarge.copy(fontSize = size, lineHeight = size * 1.12f, letterSpacing = size * -.046f))
                    if (!use24) Text(now.format(DateTimeFormatter.ofPattern("a")), Modifier.alignByBaseline(),
                        maxLines = 1, style = type.titleMedium.copy(fontSize = size * .4f))
                }
            }
            if (scenic) Text(date, style = type.titleMedium)
        }
        if (!scenic && width >= Grid.ThreeColumns) {
            VerticalDivider(Modifier.height(Hero.Icon), color = LocalContentColor.current.copy(alpha = .32f))
            Text(date, style = type.bodyLarge, fontWeight = FontWeight.Medium)
        }
    }
}
