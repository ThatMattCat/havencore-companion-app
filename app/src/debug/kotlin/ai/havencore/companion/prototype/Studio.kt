package ai.havencore.companion.prototype

import ai.havencore.companion.R.string as S
import ai.havencore.companion.ui.components.AnimatedSwap
import ai.havencore.companion.ui.components.StatusPill
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sin

private enum class PreviewState { Edited, Generating, Ready }

@Composable
internal fun Studio(pinned: Boolean, togglePin: () -> Unit) {
    val sample = label(S.demo_script)
    var script by rememberSaveable { mutableStateOf(sample) }
    var voice by rememberSaveable { mutableIntStateOf(S.demo_voice_one) }
    var state by rememberSaveable { mutableStateOf(PreviewState.Ready) }
    if (state == PreviewState.Generating) {
        LaunchedEffect(Unit) {
            delay(1200)
            state = PreviewState.Ready
        }
    }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Space.lg),
        verticalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        Heading(S.demo_studio) {
            IconButton(onClick = togglePin) {
                Icon(if (pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                    label(if (pinned) S.demo_unpin else S.demo_pin))
            }
        }
        OutlinedTextField(
            script, {
                script = it
                state = PreviewState.Edited
            },
            Modifier.fillMaxWidth(), label = { Text(label(S.demo_script_label)) },
            textStyle = MaterialTheme.typography.titleLarge, minLines = 3, maxLines = 5,
            shape = MaterialTheme.shapes.large,
        )
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            Text(label(S.demo_voice), style = MaterialTheme.typography.titleMedium)
            listOf(S.demo_voice_one, S.demo_voice_two).forEach { id ->
                FilterChip(selected = voice == id, onClick = {
                    if (voice != id) {
                        voice = id
                        state = PreviewState.Edited
                    }
                }, label = { Text(label(id)) }, shape = HavenTokens.Radius.pill,
                    leadingIcon = if (voice == id) ({
                        Icon(Icons.Rounded.Check, null, Modifier.size(FilterChipDefaults.IconSize))
                    }) else null)
            }
        }
        AnimatedSwap(state) { phase ->
            when (phase) {
                PreviewState.Edited -> Button(onClick = { state = PreviewState.Generating },
                    enabled = script.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                    Text(label(S.demo_generate))
                }
                PreviewState.Generating -> Column {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(label(S.demo_generating))
                    TextButton(onClick = { state = PreviewState.Edited }) { Text(label(S.demo_cancel)) }
                }
                PreviewState.Ready -> SamplePlayer()
            }
        }
        Text(label(S.demo_silent), Modifier.align(Alignment.CenterHorizontally).padding(bottom = Space.lg),
            color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SamplePlayer() {
    val colors = MaterialTheme.colorScheme
    var playing by remember { mutableStateOf(false) }
    val position = rememberSaveable(saver = Saver<SliderState, Float>(
        save = { it.value },
        restore = { SliderState(it, valueRange = 0f..6f) },
    )) { SliderState(2f, valueRange = 0f..6f) }
    if (playing) {
        LaunchedEffect(Unit) {
            if (position.value >= 6f) position.value = 0f
            while (position.value < 6f) {
                delay(100)
                position.value = (position.value + .1f).coerceAtMost(6f)
            }
            playing = false
        }
    }
    Surface(
        color = colors.primaryContainer.copy(alpha = .5f), contentColor = colors.onBackground,
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(Modifier.padding(Space.xl), verticalArrangement = Arrangement.spacedBy(Space.md)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                Text(label(S.demo_sample), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                StatusPill(label(S.demo_export), colors.secondaryContainer, colors.onSecondaryContainer)
            }
            val scrub = label(S.demo_scrub)
            Slider(
                state = position,
                modifier = Modifier.semantics { contentDescription = scrub },
                thumb = {
                    Box(Modifier.size(Space.xs, HavenTokens.Hero.Disc)
                        .background(colors.primary, HavenTokens.Radius.pill))
                },
                track = { Waveform(it.value / 6) },
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                Text(label(S.demo_position, position.value.toInt()), style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.weight(1f))
                FilledIconButton(onClick = { playing = !playing }, Modifier.size(HavenTokens.Hero.InnerDisc)) {
                    Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        label(if (playing) S.demo_pause else S.demo_play), Modifier.size(HavenTokens.Hero.Icon))
                }
                Spacer(Modifier.weight(1f))
                Text(label(S.demo_position, 6), style = MaterialTheme.typography.labelLarge)
            }
            Row(Modifier.align(Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                Icon(Icons.Rounded.Smartphone, null, Modifier.size(ButtonDefaults.IconSize))
                Text(label(S.demo_phone), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

// Fixed envelope for the six-second synthetic clip. Only the playhead moves.
@Composable
private fun Waveform(progress: Float) {
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxWidth().height(HavenTokens.Hero.Disc)) {
        val step = size.width / 64
        repeat(64) { i ->
            val x = (i + .5f) * step
            val envelope = abs(sin(i * .18f) * sin(i * .77f))
            val height = (.05f + .90f * envelope) * center.y
            drawLine(if (i < 64 * progress) colors.primary else colors.secondary.copy(alpha = .55f),
                Offset(x, center.y - height), Offset(x, center.y + height),
                step * .56f, StrokeCap.Round)
        }
    }
}
