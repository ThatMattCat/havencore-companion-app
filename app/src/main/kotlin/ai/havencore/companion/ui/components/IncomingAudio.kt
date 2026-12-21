package ai.havencore.companion.ui.components

import ai.havencore.companion.AppContainer
import ai.havencore.companion.R.string as S
import ai.havencore.companion.audio.*
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.theme.HavenTokens.Elevation
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.*
import kotlin.math.roundToInt

internal val LocalReceiver = staticCompositionLocalOf<RoomReceiver?> { null }

@Composable
internal fun rememberRoomReceiver(
    id: String?, assignment: String?, options: ReceiverOptions,
    player: (android.content.Context) -> ClipPlayer = ::LocalClip, connect: () -> ReceiverTransport,
): RoomReceiver? {
    if (id == null || !options.enabled) return null
    val context = LocalContext.current.applicationContext
    val receiver = remember(id, assignment, options) { RoomReceiver(player(context)) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(receiver) {
        val job = scope.launch {
            val api = withContext(Dispatchers.IO) { runCatching { connect() }.getOrNull() }
            receiver.run(api, assignment, options)
        }
        onPauseOrDispose {
            receiver.stop()
            job.cancel()
        }
    }
    return receiver
}

@Composable
private fun personalReceiver(app: AppContainer, kiosk: Boolean): RoomReceiver? {
    val pairing by app.pairing.state.collectAsState()
    if (!pairing.audio.enabled || kiosk || pairing.busy) return null
    val config by app.settings.configFlow.collectAsState(initial = null)
    val wall by app.settings.wallDisplayEnabledFlow.collectAsState(initial = true)
    val display by app.display.active.collectAsState()
    val mic by app.mic.state.collectAsState()
    val speech by app.ttsPlayer.state.collectAsState()
    val origin = pairing.origin
    val id = pairing.id?.takeIf {
        !wall && !display && origin == config?.baseUrl?.let(::httpsOrigin) &&
            mic !is MicRecorder.State.Recording && speech !is TtsPlayer.State.Loading && speech !is TtsPlayer.State.Playing
    }
    return rememberRoomReceiver(id, null, pairing.audio) {
        app.pairing.roomAudio(checkNotNull(origin), checkNotNull(id))
    }
}

@Composable
internal fun PersonalAudio(app: AppContainer, kiosk: Boolean, content: @Composable () -> Unit) {
    val receiver = personalReceiver(app, kiosk)
    CompositionLocalProvider(LocalReceiver provides receiver) {
        Column(Modifier.fillMaxSize()) {
            if (receiver?.active == true) Surface(tonalElevation = Elevation.Level2) {
                Box(Modifier.statusBarsPadding().padding(horizontal = Space.lg)) { ReceiverBar(receiver) }
            }
            Box(Modifier.weight(1f)) { content() }
        }
    }
}

@Composable
internal fun ReceiverBar(receiver: RoomReceiver, wide: Boolean = false) {
    val style = if (wide) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium
    val title = label(S.audio_level, receiver.volume)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        if (wide) {
            val colors = MaterialTheme.colorScheme
            AccentDisc(if (receiver.active) Icons.Rounded.GraphicEq else Icons.Rounded.Speaker,
                colors.primaryContainer, colors.onPrimaryContainer, size = Layout.TouchTarget, iconSize = Space.xl)
        }
        Text(label(receiver.status), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            style = style)
        if (receiver.active) {
            IconButton({ receiver.setLevel(receiver.volume - 5) }, Modifier.size(Layout.TouchTarget),
                enabled = receiver.volume > 0) { Icon(Icons.Rounded.Remove, label(S.audio_lower)) }
            Text(label(S.room_level, receiver.volume), Modifier.semantics { contentDescription = title },
                style = style)
            IconButton({ receiver.setLevel(receiver.volume + 5) }, Modifier.size(Layout.TouchTarget),
                enabled = receiver.volume < receiver.maximum) { Icon(Icons.Rounded.Add, label(S.audio_raise)) }
            FilledIconButton({ receiver.stop() }, Modifier.size(Layout.TouchTarget)) {
                Icon(Icons.Rounded.Stop, label(S.audio_stop))
            }
        }
    }
}

@Composable
internal fun ReceiverSettings(options: ReceiverOptions, change: (ReceiverOptions) -> Unit) {
    val colors = MaterialTheme.colorScheme
    @Composable fun Toggle(title: Int, enabled: Boolean, set: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget).toggleable(enabled, role = Role.Switch,
            onValueChange = set), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            Text(label(title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(enabled, null)
        }
    }
    Toggle(S.audio_opt_in, options.enabled) { change(options.copy(enabled = it)) }
    Text(label(S.audio_hint), style = MaterialTheme.typography.bodyMedium, color = colors.secondary)
    if (options.enabled) {
        Toggle(S.audio_nights, options.quietNights) { change(options.copy(quietNights = it)) }
        var value by remember(options.limit) { mutableFloatStateOf(options.limit.toFloat()) }
        val title = label(S.audio_limit, value.roundToInt())
        Text(title, style = MaterialTheme.typography.titleMedium)
        Slider(value, { value = it }, Modifier.fillMaxWidth().semantics { contentDescription = title },
            valueRange = 5f..100f, steps = 18, onValueChangeFinished = {
                change(options.copy(limit = value.roundToInt()))
            })
    }
}
