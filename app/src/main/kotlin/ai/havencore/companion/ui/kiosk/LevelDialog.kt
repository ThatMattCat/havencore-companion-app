package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R.string as S
import ai.havencore.companion.ui.components.HavenButton
import ai.havencore.companion.ui.theme.HavenTokens.Layout.TouchTarget
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import kotlin.math.roundToInt

/** Only the final button sends a command. The card drops this draft on a changed reading or grant. */
@Composable
internal fun LevelDialog(item: DeviceTile, title: String, live: GridControls, dismiss: () -> Unit) {
    val report by rememberUpdatedState(live.editing)
    DisposableEffect(Unit) {
        report(true)
        onDispose { report(false) }
    }
    val row = item.row
    val count = row.levelCount
    val initial = checkNotNull(row.level)
    var position by remember { mutableIntStateOf(row.positionOf(initial)) }
    val percent = row.levelAt(position)
    val value = label(S.room_level, percent)
    val command = row.levelCommand(live.room, percent)
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium)
                Text(label(S.grid_current_level, initial), color = MaterialTheme.colorScheme.secondary)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    FilledTonalIconButton({ position-- }, Modifier.size(TouchTarget), enabled = position > 1) {
                        Icon(Icons.Rounded.Remove, label(S.arrange_decrease, title))
                    }
                    Text(value, style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.semantics {
                            liveRegion = LiveRegionMode.Polite
                        })
                    FilledTonalIconButton({ position++ }, Modifier.size(TouchTarget), enabled = position < count) {
                        Icon(Icons.Rounded.Add, label(S.arrange_increase, title))
                    }
                }
                Slider(position.toFloat(), { position = it.roundToInt() }, valueRange = 1f..count.toFloat(),
                    steps = if (count <= 10) count - 2 else 0,
                    modifier = Modifier.semantics { contentDescription = title; stateDescription = value })
            }
        },
        confirmButton = {
            HavenButton({
                dismiss()
                command?.let(live.change)
            }, enabled = command != null, modifier = Modifier.heightIn(min = TouchTarget)) {
                Text(label(S.room_set, percent))
            }
        },
        dismissButton = {
            TextButton(dismiss, Modifier.heightIn(min = TouchTarget)) { Text(label(S.pair_cancel)) }
        },
    )
}
