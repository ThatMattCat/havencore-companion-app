package ai.havencore.companion.voice

import ai.havencore.companion.R
import ai.havencore.companion.audio.TtsPlayer
import ai.havencore.companion.ui.chat.components.UserBubble
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow

/** Keep dismissal reachable even when the reply is longer than the sheet. */
@Composable
fun AssistOverlay(
    stateFlow: StateFlow<AssistUiState>,
    amplitudeFlow: StateFlow<Int>,
    ttsStateFlow: StateFlow<TtsPlayer.State>,
    onDismiss: () -> Unit,
    onOpenApp: () -> Unit = {},
    onStopMic: () -> Unit = {},
) {
    val state by stateFlow.collectAsState()
    val player by ttsStateFlow.collectAsState()
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.8f
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
        .pointerInput(onDismiss) { detectTapGestures(onTap = { onDismiss() }) },
        contentAlignment = Alignment.BottomCenter) {
        BottomSheetSurface(
            modifier = Modifier.widthIn(max = HavenTokens.Layout.ReadingWidth)
                .pointerInput(Unit) { detectTapGestures(onTap = {}) },
            minHeight = minOf(HavenTokens.Hero.Disc * 2, maxHeight),
            maxHeight = maxHeight,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                HavenMark()
                Text(label(R.string.app_name), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, label(R.string.home_close))
                }
            }
            PhaseStatus(state.phase, player)
            AnimatedSwap(state.phase, Modifier.weight(1f, fill = false).navigationBarsPadding(),
                label = "assist-phase") { phase ->
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = Space.md),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Space.md),
                ) {
                    when (phase) {
                        Phase.Connecting, Phase.Transcribing -> ConnectingRing()
                        Phase.Listening -> {
                            MicLevelHero(amplitudeFlow)
                            MicLevelEqualizer(amplitudeFlow)
                            HavenTonalButton(onClick = onStopMic,
                                modifier = Modifier.heightIn(min = HavenTokens.Layout.TouchTarget)) {
                                Icon(Icons.Rounded.Stop, null)
                                Spacer(Modifier.width(Space.sm))
                                Text(label(R.string.assist_stop))
                            }
                        }
                        Phase.Thinking -> {
                            ThinkingDots()
                            if (state.transcript.isNotBlank()) UserBubble(state.transcript)
                            val counts = listOfNotNull(
                                state.toolCount.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.home_tool_count, it, it) },
                                state.actionCount.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.assist_actions, it, it) },
                            )
                            if (counts.isNotEmpty()) Text(counts.joinToString(" · "), style = MaterialTheme.typography.labelLarge)
                        }
                        Phase.Replying -> {
                            SpeakingBars(active = player is TtsPlayer.State.Playing)
                            if (state.transcript.isNotBlank()) UserBubble(state.transcript)
                            if (state.reply.isNotBlank()) {
                                Text(state.reply, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleLarge)
                            }
                        }
                        Phase.NoSpeech, Phase.PermissionMissing, Phase.Error -> {
                            val colors = MaterialTheme.colorScheme
                            val quiet = phase == Phase.NoSpeech
                            val permission = phase == Phase.PermissionMissing
                            HeroDisc(when {
                                quiet -> Icons.Rounded.MicOff
                                permission -> Icons.Rounded.Mic
                                else -> Icons.Rounded.ErrorOutline
                            }, if (quiet) colors.secondaryContainer else colors.errorContainer,
                                if (quiet) colors.onSecondaryContainer else colors.onErrorContainer)
                            Text(when {
                                quiet -> label(R.string.assist_missed)
                                permission -> label(R.string.assist_permission)
                                else -> state.errorMessage ?: label(R.string.assist_unknown)
                            })
                            if (permission) {
                                HavenButton(onClick = onOpenApp) { Text(label(R.string.assist_open)) }
                            } else {
                                TextButton(onClick = onDismiss) { Text(label(R.string.assist_dismiss)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhaseStatus(phase: Phase, player: TtsPlayer.State) {
    val colors = MaterialTheme.colorScheme
    val name = when (phase) {
        Phase.Connecting -> R.string.assist_connecting
        Phase.Listening -> R.string.assist_listening
        Phase.Transcribing -> R.string.assist_transcribing
        Phase.Thinking -> R.string.assist_thinking
        Phase.Replying -> when (player) {
            TtsPlayer.State.Playing -> R.string.assist_speaking
            TtsPlayer.State.Loading -> R.string.chat_loading_audio
            else -> R.string.assist_reply
        }
        Phase.NoSpeech -> R.string.assist_silence
        Phase.PermissionMissing -> R.string.assist_need
        Phase.Error -> R.string.assist_error
    }
    val (container, content) = when (phase) {
        Phase.Listening -> colors.primaryContainer to colors.onPrimaryContainer
        Phase.Replying -> colors.tertiaryContainer to colors.onTertiaryContainer
        Phase.Error, Phase.PermissionMissing -> colors.errorContainer to colors.onErrorContainer
        else -> colors.secondaryContainer to colors.onSecondaryContainer
    }
    StatusPill(label(name), container, content, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}
