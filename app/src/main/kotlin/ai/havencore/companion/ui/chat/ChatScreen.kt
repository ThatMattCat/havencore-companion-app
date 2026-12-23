package ai.havencore.companion.ui.chat

import ai.havencore.companion.R
import ai.havencore.companion.ui.chat.components.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.*
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import ai.havencore.companion.voice.DefaultAssistantHelper
import ai.havencore.companion.voice.MicLevelEqualizer
import ai.havencore.companion.voice.MicLevelHero
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    vm: ChatViewModel,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    wall: Boolean = false,
    voiceRequested: Boolean = false,
    consumeVoiceRequest: () -> Unit = {},
) {
    val state by vm.state.collectAsState()
    val listState = rememberLazyListState()
    val ctx = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val scope = rememberCoroutineScope()
    val voicePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        if (granted[Manifest.permission.RECORD_AUDIO] == true) {
            vm.toggleMic()
        }
        if (granted[Manifest.permission.RECORD_AUDIO] != true) {
            scope.launch { snackbarHostState.showSnackbar(ctx.getString(R.string.home_mic_denied)) }
        }
    }

    fun onMicTap() {
        val recordOk = ContextCompat.checkSelfPermission(
            ctx, Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (recordOk) {
            vm.toggleMic()
        } else {
            voicePermLauncher.launch(
                arrayOf(
                    Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.BLUETOOTH_CONNECT,
                ),
            )
        }
    }

    LaunchedEffect(voiceRequested) {
        if (voiceRequested) {
            consumeVoiceRequest()
            onMicTap()
        }
    }

    LaunchedEffect(state.turns.size) {
        if (state.turns.isNotEmpty()) {
            listState.animateScrollToItem(state.turns.lastIndex)
        }
    }

    LaunchedEffect(state.voiceError) {
        val msg = state.voiceError ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        vm.dismissVoiceError()
    }

    val focus = LocalFocusManager.current
    LaunchedEffect(state.voice) { if (state.voice == VoiceUi.Recording) focus.clearFocus() }

    var showAssistPrompt by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (wall || voiceRequested) return@LaunchedEffect
        val seen = vm.assistPromptSeenFlow.first()
        if (!seen && !DefaultAssistantHelper.isHeld(ctx)) {
            showAssistPrompt = true
        }
    }
    if (showAssistPrompt && !wall) {
        AlertDialog(
            onDismissRequest = {
                vm.markAssistPromptSeen()
                showAssistPrompt = false
            },
            icon = { HavenMark() },
            title = { Text(label(R.string.assist_ask)) },
            text = { Text(label(R.string.assist_body)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.markAssistPromptSeen()
                    showAssistPrompt = false
                    ctx.startActivity(DefaultAssistantHelper.pickerIntent())
                }) { Text(label(R.string.assist_setup)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    vm.markAssistPromptSeen()
                    showAssistPrompt = false
                }) { Text(label(R.string.assist_later)) }
            },
        )
    }

    val recording = state.voice == VoiceUi.Recording
    BackHandler(enabled = recording, onBack = vm::cancelRecording)
    CompanionScreen(label(if (wall) R.string.history_wall else R.string.app_name),
        onBack = if (recording) vm::cancelRecording else onBack,
        subtitle = state.sessionId?.takeLast(8)?.takeUnless { wall || it.isBlank() },
        actions = {
            AutoSpeakToggle(state.autoSpeak, vm::toggleAutoSpeak)
            IconButton(onClick = onOpenSettings, enabled = !recording) {
                Icon(DashboardIcons.Settings2, label(R.string.today_settings))
            }
        }) {
        val connected = state.connection is ConnectionUi.Connected
        val inset = Modifier.padding(horizontal = Space.lg, vertical = Space.sm)
        when (val connection = state.connection) {
            ConnectionUi.Connected -> Unit
            ConnectionUi.Connecting -> Banner(BannerSeverity.Progress, label(R.string.chat_connecting), inset)
            is ConnectionUi.Reconnecting -> Banner(BannerSeverity.Progress,
                label(R.string.chat_reconnect, connection.nextMs / 1000, connection.attempt), inset)
            is ConnectionUi.Failed -> Banner(BannerSeverity.Error, label(R.string.chat_failed, connection.message),
                inset, actionLabel = label(R.string.home_retry), onAction = vm::retry)
        }
        if (state.loadingHistory) Banner(BannerSeverity.Progress, label(R.string.chat_resume), inset)
        if (state.historyUnavailable) Banner(BannerSeverity.Warning, label(R.string.chat_resume_error), inset,
            actionLabel = label(R.string.home_retry), onAction = vm::retryHistory)

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (state.turns.isEmpty() && recording) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Space.lg)) {
                    MicLevelHero(vm.micAmplitude)
                    MicLevelEqualizer(vm.micAmplitude)
                }
            }
            if (state.turns.isEmpty() && connected && !WindowInsets.isImeVisible && !state.loadingHistory && !state.historyUnavailable &&
                state.voice == VoiceUi.Idle) {
                ChatWelcome(draft = state.draft.isNotEmpty(), starters = !wall && !voiceRequested && !state.turnInFlight) {
                    // Only populate a still-empty composer. Never send from the welcome screen.
                    if (vm.state.value.draft.isEmpty()) vm.updateDraft(it)
                }
            } else LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(Space.lg),
                verticalArrangement = Arrangement.spacedBy(Space.xl),
            ) {
                itemsIndexed(state.turns, key = { _, turn -> turn.key }) { index, turn ->
                    when (turn) {
                        is TurnItem.UserTurn -> UserBubble(turn.text, wall = wall)
                        is TurnItem.AssistantTurn -> AssistantTurnCard(turn, wall = wall,
                            pending = state.turnInFlight && index == state.turns.lastIndex)
                        is TurnItem.SummaryResetMarker -> SummaryResetDivider(turn.reason, turn.summary)
                    }
                }
            }
            SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
        }
        ChatInputBar(state, vm, ::onMicTap)
    }
}

@Composable
private fun ChatInputBar(state: ChatUiState, vm: ChatViewModel, onMicTap: () -> Unit) {
    val voice = state.voice
    val ready = state.connection is ConnectionUi.Connected && !state.turnInFlight
    val largeText = LocalDensity.current.fontScale > 1.15f
    val space = Modifier.fillMaxWidth().padding(horizontal = if (largeText) Space.sm else Space.lg,
        vertical = Space.sm)
    val speaking = voice == VoiceUi.Speaking
    if (speaking) {
        Row(space, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            Icon(Icons.Rounded.GraphicEq, null, tint = MaterialTheme.colorScheme.primary)
            Text(label(if (state.audioLoading) R.string.chat_loading_audio else R.string.assist_speaking),
                Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            FilledTonalIconButton(onClick = vm::stopPlayback, modifier = Modifier.size(HavenTokens.Layout.TouchTarget)) {
                Icon(Icons.Rounded.Stop, label(R.string.chat_playback_stop))
            }
        }
    }
    val colors = MaterialTheme.colorScheme
    val typing = remember { MutableInteractionSource() }
    val focused by typing.collectIsFocusedAsState()
    val frame = if (voice == VoiceUi.Recording || voice == VoiceUi.Transcribing) space else space
        .background(colors.surface, MaterialTheme.shapes.large)
        .border(HavenTokens.Layout.Border, if (focused) colors.primary else colors.outlineVariant,
            MaterialTheme.shapes.large)
        .padding(end = Space.sm, top = Space.xs, bottom = Space.xs)
    Row(frame, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (largeText) Space.xs else Space.sm)) {
        when (voice) {
            VoiceUi.Recording -> {
                IconButton(onClick = vm::cancelRecording) {
                    Icon(Icons.Rounded.Close, label(R.string.chat_cancel))
                }
                Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
                    Text(label(R.string.assist_listening), style = MaterialTheme.typography.titleMedium)
                    Text(label(R.string.chat_recording_hint), style = MaterialTheme.typography.bodySmall)
                }
            }
            VoiceUi.Transcribing -> {
                Banner(BannerSeverity.Progress, label(R.string.assist_transcribing))
                return@Row
            }
            else -> {
                OutlinedTextField(
                    value = state.draft,
                    onValueChange = vm::updateDraft,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(label(R.string.chat_message)) },
                    maxLines = 4,
                    interactionSource = typing,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent),
                )
                if (state.draft.isNotBlank()) {
                    FilledIconButton(onClick = vm::send, enabled = ready && !speaking,
                        shape = MaterialTheme.shapes.small,
                        colors = IconButtonDefaults.filledIconButtonColors(colors.action, colors.onAction),
                        modifier = Modifier.size(HavenTokens.Layout.TouchTarget)) {
                        Icon(DashboardIcons.ArrowUp, label(R.string.chat_send))
                    }
                }
            }
        }
        MicButton(voice, enabled = voice == VoiceUi.Recording || ready,
            amplitudeFlow = vm.micAmplitude, onTap = onMicTap, secondary = state.draft.isNotBlank())
    }
}
