package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R
import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.DisplayCommand
import ai.havencore.companion.ui.components.Banner
import ai.havencore.companion.ui.components.BannerSeverity
import ai.havencore.companion.ui.components.HavenButton
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DashboardRequests(state: DisplayState, editing: (Boolean) -> Unit, send: (List<DisplayCommand>) -> Unit) {
    val room = state.room ?: return
    val context = LocalContext.current
    val tiles = remember(room) { context.requestTiles(room) }
    if (tiles.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    IconButton({ open = true }, Modifier.size(Layout.TouchTarget)) {
        Icon(Icons.Rounded.QuestionAnswer, label(S.request_title))
    }
    if (!open) return
    val report by rememberUpdatedState(editing)
    DisposableEffect(Unit) {
        report(true)
        onDispose { report(false) }
    }
    var text by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    // Freeze the proposed action until the user edits or reviews again. A poll must
    // never change the identity or meaning of the button under somebody's finger.
    val review = remember(text, selected, refresh) {
        if (text.isBlank() && selected == null) null else context.reviewRequest(text, room, selected)
    }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    ModalBottomSheet(onDismissRequest = { open = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), sheetMaxWidth = Layout.ReadingWidth) {
        val scroll = rememberScrollState()
        LaunchedEffect(review) { scroll.scrollTo(0) }
        Column(Modifier.verticalScroll(scroll).padding(horizontal = Space.xl).padding(bottom = Space.xl),
            verticalArrangement = Arrangement.spacedBy(Space.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label(S.request_title), Modifier.weight(1f).semantics { heading() }, style = type.headlineSmall)
                IconButton({ open = false }) { Icon(Icons.Rounded.Close, label(S.home_close)) }
            }
            OutlinedTextField(text, { selected = null; text = it.take(200) }, Modifier.fillMaxWidth(),
                maxLines = 3, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                label = { Text(label(S.selene_type)) }, shape = MaterialTheme.shapes.large,
                trailingIcon = { if (text.isNotEmpty()) IconButton({ text = ""; selected = null }) {
                    Icon(Icons.Rounded.Clear, label(S.request_clear))
                } })
            if (review == null || review.items.isEmpty()) {
                if (review != null) Banner(BannerSeverity.Info, label(S.selene_no_match))
                Text(label(S.selene_help, room.room), color = colors.secondary, style = type.bodyMedium)
                Text(label(S.selene_devices), style = type.titleMedium)
                BoxWithConstraints {
                    val stack = maxWidth / LocalDensity.current.fontScale < Layout.TouchTarget * 7
                    Column {
                        for (tile in tiles) {
                            HorizontalDivider()
                            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) {
                                selected = tile.row.entity_id
                                text = tile.title
                            }.heightIn(min = Layout.TouchTarget).padding(vertical = Space.sm),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                                val access = label(when {
                                    tile.row.unavailable -> S.room_unavailable
                                    tile.writable -> S.selene_control
                                    else -> S.grid_view
                                })
                                DeviceName(tile, below = access.takeIf { stack })
                                if (!stack) Text(access, style = type.labelMedium, color = colors.secondary)
                                Icon(Icons.Rounded.ChevronRight, null, tint = colors.secondary)
                            }
                        }
                    }
                }
            } else if (!review.current(state)) {
                Banner(BannerSeverity.Warning, label(S.display_changed), actionLabel = label(S.selene_recheck),
                    onAction = { refresh++ })
            } else {
                if (!review.bulk && review.items.size > 1) Text(label(S.request_which), style = type.titleMedium)
                RequestResults(review) { commands ->
                    if (open) {
                        open = false
                        send(commands)
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.DeviceName(item: DeviceTile, detail: Boolean = false, below: String? = null) {
    val colors = MaterialTheme.colorScheme
    TileIcon(item.kind, item.row.state == "on", colors.primary, Modifier.size(Space.xxl))
    Column(Modifier.weight(1f)) {
        Text(item.title, style = MaterialTheme.typography.titleMedium)
        val area = item.row.area_name ?: item.row.area_id ?: label(S.editor_unassigned)
        val located = item.title.endsWith(" · $area")
        if (detail || !located) Text(when {
            !detail -> area
            located -> item.row.entity_id
            else -> label(S.room_metadata, area, item.row.entity_id)
        }, color = colors.secondary, style = MaterialTheme.typography.bodyMedium)
        if (below != null) Text(below, style = MaterialTheme.typography.labelMedium, color = colors.secondary)
    }
}

@Composable
private fun actionName(command: DisplayCommand, tile: DeviceTile): String = when {
    command.power != null -> label(if (command.power) S.room_turn_on else S.room_turn_off)
    command.target != null -> label(S.display_target, measure(command.target, tile.row.unit))
    else -> label(S.room_set, command.speed ?: checkNotNull(command.brightness))
}

/** Voice and keyboard show the same reviewed devices and require the same explicit tap. */
@Composable
internal fun RequestResults(review: DashboardReview, send: (List<DisplayCommand>) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val together = review.bulk && review.commands.isNotEmpty()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.md)) {
        if (together) Text(label(S.selene_batch_help), color = colors.secondary, style = type.bodyMedium)
        for (choice in review.items) {
            HorizontalDivider()
            val item = choice.device
            val command = choice.command
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                    DeviceName(item, detail = true)
                }
                val value = item.reading?.display() ?: readingValue(item.row, tile = item.tile)
                val spoken = item.reading?.let { LocalContext.current.describe(item.title, it) }
                Text(value, Modifier.semantics { if (spoken != null) contentDescription = spoken },
                    style = type.titleLarge, color = if (item.row.unavailable) colors.error else colors.onSurface)
                choice.note?.let { Text(label(it), color = colors.secondary, style = type.bodyMedium) }
                if (command != null) {
                    val title = actionName(command, item)
                    if (together) Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = colors.primary)
                        Text(title, color = colors.primary, style = type.titleMedium)
                    } else HavenButton({ send(listOf(command)) }, Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)) {
                        Text(label(S.room_metadata, title, item.title), textAlign = TextAlign.Center)
                    }
                }
            }
        }
        if (together) HavenButton({ send(review.commands) }, Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)) {
            Text(label(if (review.commands.first().power == true) S.selene_confirm_on else S.selene_confirm_off,
                review.commands.size), textAlign = TextAlign.Center)
        }
    }
}

@Composable
internal fun RequestReport(state: DisplayState) {
    val progress = state.progress ?: return
    val done = progress.confirmed
    val total = progress.total
    val severity = when {
        state.pending != null -> BannerSeverity.Progress
        done == total -> BannerSeverity.Info
        else -> BannerSeverity.Warning
    }
    val text = when {
        state.pending != null -> label(S.selene_progress, done + 1, total)
        done < total -> label(S.selene_stopped, done, total)
        else -> pluralStringResource(R.plurals.selene_finished, total, total)
    }
    Banner(severity, text, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}
