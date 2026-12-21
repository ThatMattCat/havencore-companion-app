package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R.string as S
import ai.havencore.companion.ui.components.StatusPill
import ai.havencore.companion.ui.theme.HavenTokens.Layout.TouchTarget
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
internal fun CameraTile(
    item: DeviceTile, live: GridControls?, expanded: String?, paused: Boolean,
    expand: (Boolean) -> Unit, pause: (Boolean) -> Unit,
) {
    val id = item.tile.entity_id
    val large = expanded == id
    var visible by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var playback by remember { mutableStateOf<CameraPlayback?>(null) }
    val controller = live?.cameras
    val blocked = when {
        live == null -> CameraStatus.Hidden
        item.row.camera_mode == "snapshot_only" -> CameraStatus.Snapshot
        item.row.unavailable || item.row.camera_mode != "stream" -> CameraStatus.Unavailable
        id !in live.optedIn || controller == null -> CameraStatus.Off
        paused -> CameraStatus.Paused
        else -> null
    }
    // DeviceGrid measures every tile, including rows outside the scroll viewport.
    // Keep the expanded decoder, but release every other obscured view.
    val showing = blocked == null && (large || visible && expanded == null)
    if (showing) {
        val context = LocalContext.current.applicationContext
        val scope = rememberCoroutineScope()
        LifecycleResumeEffect(controller, attempt) {
            val session = CameraPlayback(checkNotNull(controller), checkNotNull(live).room, id)
            playback = session
            val job = scope.launch(Dispatchers.Main.immediate) { session.run(context) }
            onPauseOrDispose {
                job.cancel()
                session.clear()
                playback = null
            }
        }
    }
    val status = blocked ?: playback?.status ?: CameraStatus.Connecting
    val controls: @Composable BoxScope.() -> Unit = {
        CameraFace(item.title, status, if (showing) playback else null,
            large, blocked == null, expand, pause) { attempt++ }
    }
    Box(Modifier.fillMaxSize().clip(MaterialTheme.shapes.large).onGloballyPositioned {
        visible = !it.boundsInWindow().isEmpty
    }) {
        if (!large) controls()
    }
    if (large) {
        Dialog({ expand(false) }, properties = DialogProperties(usePlatformDefaultWidth = false,
            securePolicy = SecureFlagPolicy.SecureOn)) {
            Box(Modifier.fillMaxSize().safeDrawingPadding()) { controls() }
        }
    }
}

@Composable
private fun BoxScope.CameraFace(
    title: String, status: CameraStatus, playback: CameraPlayback?, large: Boolean, canRetry: Boolean,
    expand: (Boolean) -> Unit, pause: (Boolean) -> Unit, retry: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val live = status == CameraStatus.Live
    val decoder = playback?.decoder
    val sound = live && decoder?.hasAudio == true
    val audible = sound && playback.audible
    var busy by remember(decoder, sound) { mutableStateOf(false) }
    val message = when {
        audible -> S.camera_sound_on
        sound && busy -> S.camera_audio_busy
        sound -> S.camera_muted
        else -> status.label
    }
    val active = live || status == CameraStatus.Connecting
    val error = status in listOf(CameraStatus.Stalled, CameraStatus.Denied, CameraStatus.Unavailable)
    val ink = colors.onSurface
    val backdrop = lerp(colors.surface, colors.primaryContainer, .42f)
    Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(backdrop, colors.surface))),
        contentAlignment = Alignment.Center) {
        // A fast renewal can replace the decoder between two frames. Never
        // reuse a TextureView whose factory attached it to a released player.
        if (decoder != null) key(decoder) { decoder.Output(Modifier.matchParentSize()) }
        if (live) {
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                0f to colors.surface.copy(alpha = 0f), .58f to colors.surface.copy(alpha = 0f),
                1f to colors.surface.copy(alpha = .96f))))
        } else {
            Icon(when (status) {
                CameraStatus.Connecting -> Icons.Rounded.HourglassTop
                CameraStatus.Snapshot -> Icons.Rounded.PhotoCamera
                CameraStatus.Paused -> Icons.Rounded.Videocam
                else -> Icons.Rounded.VideocamOff
            }, null, Modifier.size(TouchTarget), tint = colors.secondary)
        }
    }
    val buttons = IconButtonDefaults.filledIconButtonColors(containerColor = colors.surface, contentColor = colors.primary)
    Column(Modifier.fillMaxSize().padding(Space.md), verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth().heightIn(min = TouchTarget), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            Box(Modifier.weight(1f)) {
                StatusPill(label(message),
                    when { error -> colors.errorContainer; live -> colors.primaryContainer; else -> colors.secondaryContainer },
                    when { error -> colors.onErrorContainer; live -> colors.onPrimaryContainer; else -> colors.onSecondaryContainer },
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            if (sound) {
                val context = LocalContext.current
                FilledIconButton({ busy = !playback.toggleSound(context, decoder) }, Modifier.size(TouchTarget),
                    colors = if (audible) IconButtonDefaults.filledIconButtonColors() else buttons) {
                    Icon(if (audible) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                        label(if (audible) S.camera_mute else S.camera_unmute, title))
                }
            }
            if (large || active || status == CameraStatus.Paused) {
                FilledIconButton({ expand(!large) }, Modifier.size(TouchTarget), colors = buttons) {
                    Icon(if (large) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                        if (large) label(S.camera_collapse) else label(S.camera_expand, title))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            Box(Modifier.weight(1f)) {
                Text(title, Modifier.background(colors.surface.copy(alpha = .92f), MaterialTheme.shapes.medium)
                    .padding(horizontal = Space.sm, vertical = Space.xs),
                    color = ink, style = MaterialTheme.typography.titleLarge,
                    maxLines = if (large) 3 else 2, overflow = TextOverflow.Ellipsis)
            }
            if (active || status == CameraStatus.Paused || error && canRetry) {
                FilledIconButton({
                    if (error) retry() else pause(active)
                }, Modifier.size(TouchTarget), colors = buttons) {
                    Icon(when { error -> Icons.Rounded.Refresh; active -> Icons.Rounded.Pause; else -> Icons.Rounded.PlayArrow },
                        label(when { error -> S.camera_retry; active -> S.camera_pause; else -> S.camera_play }, title))
                }
            }
        }
    }
}
