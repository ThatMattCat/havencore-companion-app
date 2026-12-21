package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R.string as S
import ai.havencore.companion.data.SettingsRepository
import ai.havencore.companion.pairing.shouldWake
import ai.havencore.companion.ui.theme.HavenTokens.Hero
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.clickable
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
            if (options.hills) Hills(Modifier.matchParentSize(), colors.background.luminance() < .5f, low = compact)
            val avatar = options.avatar && room != null
            val side = maxWidth >= Hero.Disc * 7 && maxWidth > maxHeight
            val space = maxWidth * .34f
            if (avatar && side) {
                val horizon = if (!compact && options.hills) Hero.Disc else Space.lg
                KioskAvatar(MoonFace(), Modifier.align(Alignment.CenterEnd).padding(bottom = horizon).size(space))
            }
            Column((if (avatar && side) Modifier.padding(end = space) else Modifier).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(Space.lg),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.md)) {
                val weather = state.favorites.firstOrNull { it.domain == "weather" }
                ClockFace(now, weather, idle = true,
                    tile = state.room?.dashboard?.tiles?.find { it.entity_id == weather?.entity_id })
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
                Text(hint, Modifier.padding(top = Space.md), color = colors.secondary, style = type.titleMedium,
                    textAlign = TextAlign.Center)
                if (avatar && !side) KioskAvatar(MoonFace(), Modifier.size(Hero.Disc * 2))
                else if (!compact && options.hills) Spacer(Modifier.height(Hero.Disc))
            }
        }
    }
}
