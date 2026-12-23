package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R.string as S
import ai.havencore.companion.data.SettingsRepository
import ai.havencore.companion.pairing.shouldWake
import ai.havencore.companion.ui.components.LakeBackdrop
import ai.havencore.companion.ui.theme.HavenTokens.Hero
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.rementia.openwakeword.lib.WakeWordEngine
import com.rementia.openwakeword.lib.model.WakeWordModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZonedDateTime

internal fun Context.hasMicAccess() =
    ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

// The personal wall controller records the next utterance. This listener ends at detection.
internal suspend fun awaitSelene(context: Context) = withContext(Dispatchers.Default) {
    check(context.hasMicAccess())
    // Keep the tail of an interrupted clip or reply out of a fresh wake engine.
    delay(450)
    val model = WakeWordModel(
        name = "hey_selene",
        modelPath = SettingsRepository.DEFAULT_WAKEWORD_MODEL_ASSET,
        threshold = SettingsRepository.DEFAULT_WAKEWORD_THRESHOLD_MILLI / 1000f,
    )
    val owner = coroutineContext.job
    val engine = WakeWordEngine(context = context, models = listOf(model), scope = this)
    try {
        ensureActive()
        engine.start()
        engine.detections.first()
    } finally {
        engine.stop()
        // Finish the audio coroutine before disposing the ONNX sessions it uses.
        withContext(NonCancellable) { owner.children.toList().joinAll() }
        engine.release()
    }
}

@Composable
internal fun wakeFailed(
    enabled: Boolean,
    listen: suspend (Context) -> Unit,
    detected: () -> Unit,
): Boolean {
    if (!enabled) return false
    val context = LocalContext.current.applicationContext
    var failed by remember { mutableStateOf(false) }
    val onDetection by rememberUpdatedState(detected)
    val scope = rememberCoroutineScope()
    // A paused activity may not draw another frame to dispose this screen.
    LifecycleResumeEffect(Unit) {
        val listener = scope.launch {
            try {
                roomMicrophone.withLock { listen(context) }
                ensureActive()
                onDetection()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } catch (_: LinkageError) {
                failed = true
            }
        }
        onPauseOrDispose { listener.cancel() }
    }
    return failed
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Screensaver(
    state: DisplayState,
    now: ZonedDateTime,
    failed: Boolean,
    wake: () -> Unit,
) {
    val room = state.room
    val options = state.preferences
    val voice = room != null && (options.wakeWord || options.handsFree)
    val returnToRoom by rememberUpdatedState(wake)
    var previous by remember { mutableStateOf(room) }
    LaunchedEffect(room) {
        if (room?.shouldWake(previous, options, Instant.now()) == true) returnToRoom()
        previous = room
    }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val hint = label(S.display_return)
    Surface(Modifier.fillMaxSize().clickable(role = Role.Button, onClickLabel = hint, onClick = wake),
        color = colors.background) {
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            val compact = maxHeight < Hero.Disc * 5
            if (options.hills) {
                LakeBackdrop(Modifier.matchParentSize())
                // Keep the sky quiet behind the clock and the shore clear below it.
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    0f to colors.background.copy(.32f), .43f to colors.background.copy(.27f),
                    .74f to Color.Transparent,
                )))
            }
            val avatar = options.avatar && room != null
            val side = maxWidth >= Hero.Disc * 7 && maxWidth > maxHeight
            val space = maxWidth * .34f
            if (avatar && side) {
                val horizon = if (!compact && options.hills) Hero.Disc else Space.lg
                KioskAvatar(MoonFace(), Modifier.align(Alignment.CenterEnd).padding(bottom = horizon).size(space))
            }
            // Split the spare height around the clock, keeping the wake hint on the water.
            // In a short window or with enlarged text the whole stack can scroll.
            val column = if (options.hills) Modifier.heightIn(min = maxHeight) else Modifier
            Column(Modifier.verticalScroll(rememberScrollState()).then(column).safeDrawingPadding().padding(Space.lg),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.md)) {
                val weather = state.favorites.firstOrNull { it.domain == "weather" }
                if (options.hills) Spacer(Modifier.weight(1f))
                Column(if (avatar && side) Modifier.padding(end = space) else Modifier,
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.md)) {
                    ClockFace(now, weather, idle = true, scenic = options.hills,
                        tile = room?.dashboard?.tiles?.find { it.entity_id == weather?.entity_id })
                }
                if (avatar && !side) KioskAvatar(MoonFace(), Modifier.size(Hero.Disc * 2))
                if (options.hills) Spacer(Modifier.weight(2f))
                val caption = if (options.hills) Modifier
                    .background(colors.background.copy(.80f), MaterialTheme.shapes.large)
                    .padding(horizontal = Space.xl, vertical = Space.md)
                    else if (avatar && side) Modifier.padding(end = space) else Modifier
                FlowRow(caption, horizontalArrangement = Arrangement.spacedBy(Space.xl, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    if (room == null || voice) {
                        val (icon, text) = when {
                            room == null -> Icons.Rounded.CloudOff to S.display_offline
                            failed -> Icons.Rounded.MicOff to S.display_voice_unavailable
                            options.handsFree -> Icons.Rounded.Mic to S.selene_ready
                            else -> Icons.Rounded.Mic to S.display_listening
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            Icon(icon, null)
                            Text(label(text), style = type.titleMedium, textAlign = TextAlign.Center)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        if (room == null || voice) Icon(Icons.Rounded.TouchApp, null)
                        Text(hint, style = type.titleMedium, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}
