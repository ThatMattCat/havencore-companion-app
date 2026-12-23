package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.DisplayCommand
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens.Hero
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import ai.havencore.companion.voice.MicLevelHero
import ai.havencore.companion.voice.SpeakingBars
import ai.havencore.companion.voice.ThinkingDots
import ai.havencore.companion.voice.avatar.AvatarPhase
import ai.havencore.companion.voice.avatar.MouthShape
import ai.havencore.companion.voice.normalizeAmplitude
import android.animation.ValueAnimator
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.LineBreak

@Composable
internal fun AskSelene(state: DisplayState, wakeFailed: Boolean, receiving: Boolean, ask: () -> Unit) {
    val mic = LocalContext.current.hasMicAccess()
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        HavenButton(ask, Modifier.fillMaxWidth().heightIn(min = Layout.VoiceControl),
            enabled = mic && state.pending == null) {
            Icon(if (mic) Icons.Rounded.Mic else Icons.Rounded.MicOff, null)
            Spacer(Modifier.width(Space.sm))
            Text(label(S.selene_ask), style = MaterialTheme.typography.titleLarge)
        }
        VoiceHint(state, mic, wakeFailed, receiving)
    }
}

@Composable
internal fun VoiceHint(
    state: DisplayState, mic: Boolean, wakeFailed: Boolean, receiving: Boolean, cameraAudible: Boolean = false,
) {
    val hint = when {
        !mic -> S.selene_mic_denied
        receiving -> S.selene_interrupt
        cameraAudible && state.preferences.handsFree -> S.camera_voice_paused
        wakeFailed -> S.display_voice_unavailable
        state.preferences.handsFree && state.pending == null -> S.selene_ready
        else -> null
    }
    if (hint != null) Text(label(hint), style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.secondary, textAlign = TextAlign.Center)
}

@Composable
internal fun VoicePanel(
    state: DisplayState, voice: RoomVoice, turn: VoiceTurn, change: (List<DisplayCommand>) -> Unit,
) {
    if (turn.answer?.review?.current(state) == false) {
        SideEffect { if (voice.turn === turn) voice.stop() }
        return
    }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val chat = state.room?.voice_chat == true
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            val wide = maxWidth >= Layout.ReadingWidth + Hero.Disc * 2 && maxHeight >= Hero.Disc * 4
            val avatarWidth = if (wide) maxWidth * .35f else minOf(maxHeight * .28f, Hero.Disc * 2.5f)
            val avatar = state.preferences.avatar
            if (state.preferences.hills) Hills(Modifier.matchParentSize(), colors.background.luminance() < .5f, low = true)
            val face: @Composable () -> Unit = {
                if (avatar) {
                    val motion = ValueAnimator.areAnimatorsEnabled()
                    val level = if (motion && turn.step.phase == AvatarPhase.Listening)
                        normalizeAmplitude(voice.amplitude.collectAsState().value) else 0f
                    val mouth = if (motion && turn.step == VoiceStep.Speaking)
                        voice.mouth.collectAsState().value else MouthShape.Closed
                    KioskAvatar(turn.face(mouth), Modifier.size(avatarWidth), level = level)
                } else {
                    AnimatedSwap(turn.step.phase, label = "room voice") { phase ->
                        when (phase) {
                            AvatarPhase.Listening -> MicLevelHero(voice.amplitude)
                            AvatarPhase.Thinking -> ThinkingDots()
                            AvatarPhase.Speaking -> SpeakingBars(active = true)
                            AvatarPhase.Error -> HeroDisc(Icons.Rounded.MicOff, colors.errorContainer, colors.onErrorContainer)
                            AvatarPhase.Idle -> HeroDisc(Icons.Rounded.Check, colors.primaryContainer, colors.onPrimaryContainer)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = Space.lg),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.xxl, Alignment.CenterHorizontally)) {
                if (avatar && wide) Box(Modifier.width(avatarWidth).padding(bottom = Layout.VoiceControl + Space.lg),
                    contentAlignment = Alignment.Center) { face() }
                Column(Modifier.widthIn(max = Layout.ReadingWidth).fillMaxSize().padding(vertical = Space.lg),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Space.lg)) {
                    val scroll = rememberScrollState()
                    LaunchedEffect(turn.answer) { scroll.scrollTo(0) }
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Space.lg, Alignment.CenterVertically)) {
                        Text(if (turn.answer?.review != null) label(S.selene_devices) else state.room?.room.orEmpty(),
                            style = type.titleLarge, color = colors.secondary,
                            textAlign = TextAlign.Center)
                        if (!avatar || !wide) face()
                        val accent = when (turn.step) {
                            VoiceStep.Speaking -> colors.tertiary
                            VoiceStep.Error -> colors.error
                            else -> colors.primary
                        }
                        Text(label(turn.step.title), style = type.headlineSmall, color = accent,
                            textAlign = TextAlign.Center, modifier = Modifier.semantics {
                                heading()
                                liveRegion = LiveRegionMode.Polite
                            })
                        turn.answer?.question?.let {
                            Text(label(it), style = type.titleLarge, color = colors.secondary, textAlign = TextAlign.Center)
                        }
                        val caption = turn.answer?.caption ?: label(turn.error ?: when {
                            turn.step == VoiceStep.Thinking -> if (chat) S.selene_chat_thinking else S.selene_processing
                            chat -> S.selene_chat_prompt
                            state.room?.dashboard != null -> S.selene_prompt_devices
                            else -> S.selene_prompt
                        })
                        val long = chat && caption.length > 110
                        Text(caption, style = when {
                            long && !wide -> type.titleLarge
                            long || !wide -> type.headlineSmall
                            else -> type.displaySmall
                        }.copy(lineBreak = if (long) LineBreak.Simple else LineBreak.Heading),
                            textAlign = if (long) TextAlign.Start else TextAlign.Center)
                        if (turn.willFollow) Text(label(S.selene_next), style = type.titleLarge,
                            color = colors.primary, textAlign = TextAlign.Center)
                        if (turn.error != null && turn.answer != null) Banner(BannerSeverity.Warning, label(turn.error))
                        turn.answer?.let { answer ->
                            answer.review?.let { review ->
                                RequestResults(review) { commands ->
                                    if (voice.turn?.answer === answer &&
                                        commands.all { answer.command(it.entity_id, state) == it }) {
                                        voice.stop()
                                        change(commands)
                                    }
                                }
                            }
                            for (target in answer.legacy) {
                                if (target.temperature != null) {
                                    Text(label(S.room_metadata, target.name, target.temperature), style = type.titleLarge)
                                } else {
                                    val command = answer.command(target.id, state)
                                    HavenButton({
                                        if (voice.turn?.answer == answer && command != null) {
                                            voice.stop()
                                            change(listOf(command))
                                        }
                                    }, Modifier.fillMaxWidth().heightIn(min = Layout.VoiceControl),
                                        shape = MaterialTheme.shapes.large, enabled = command != null) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(label(S.room_metadata, label(if (target.power == false)
                                                S.room_turn_on else S.room_turn_off), target.name), style = type.titleMedium,
                                                textAlign = TextAlign.Center)
                                            Text(target.id, style = type.bodyMedium)
                                        }
                                    }
                                    if (command == null) Text(label(S.display_changed), color = colors.secondary)
                                }
                            }
                        }
                    }
                    val finished = !turn.willFollow && turn.step in listOf(VoiceStep.Answer, VoiceStep.Error)
                    if (finished) HavenButton(voice::reply,
                        Modifier.heightIn(min = Layout.VoiceControl)) {
                        Icon(Icons.Rounded.Mic, null)
                        Spacer(Modifier.width(Space.sm))
                        Text(label(if (chat && turn.answer != null) S.selene_reply else S.selene_retry),
                            style = type.titleLarge)
                    }
                    val speaking = turn.step == VoiceStep.Speaking
                    HavenButton(voice::stop, Modifier.heightIn(min = Layout.VoiceControl),
                        colors = if (finished) ButtonDefaults.filledTonalButtonColors() else null) {
                        Icon(if (speaking) Icons.Rounded.Stop else Icons.Rounded.Close, null)
                        Spacer(Modifier.width(Space.sm))
                        Text(label(if (speaking) S.selene_stop else if (finished) S.selene_close else S.selene_cancel),
                            style = type.titleLarge)
                    }
                }
            }
        }
    }
}
