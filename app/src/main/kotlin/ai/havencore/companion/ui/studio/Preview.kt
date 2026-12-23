package ai.havencore.companion.ui.studio

import ai.havencore.companion.R.string as S
import ai.havencore.companion.audio.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenDarkColors
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import ai.havencore.companion.ui.theme.SeleneArt
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.*
import java.io.File

internal fun clock(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

@Composable
internal fun Preview(vm: StudioViewModel, file: File, mime: String, title: String, subtitle: String? = null) = key(file.name) {
    val ctx = LocalContext.current.applicationContext
    var wave by remember { mutableStateOf<Waveform?>(null) }
    LaunchedEffect(file) {
        wave = withContext(Dispatchers.IO) {
            runCatching {
                if (file.extension == "wav") SpeechWave(file.readBytes()).waveform()
                else withTimeout(15_000) { compressedWaveform(file) }
            }.getOrNull()
        }
    }
    var position by rememberSaveable { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var active by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    val total = duration.takeIf { it > 0 } ?: wave?.durationMs ?: 0L

    fun play() {
        failed = false
        val engine = player ?: ExoPlayer.Builder(ctx)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build().also { p ->
                player = p
                p.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) {
                        if (p.playerError != null) failed = true
                        if (p.duration > 0) duration = p.duration
                        active = p.playWhenReady && p.playbackState != Player.STATE_ENDED && !failed
                        if (p.playbackState == Player.STATE_ENDED) position = 0
                    }
                })
                p.setMediaItem(MediaItem.fromUri(file.toUri()))
            }
        engine.seekTo(position)
        engine.prepare()
        engine.play()
    }

    LifecycleResumeEffect(file) {
        onPauseOrDispose {
            player?.release()
            player = null
            active = false
        }
    }
    var dragging by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(active) {
        while (active) {
            if (dragging == null) position = player?.currentPosition ?: position
            delay(100)
        }
    }

    val colors = HavenDarkColors
    Surface(shape = MaterialTheme.shapes.large, color = colors.background, contentColor = colors.onBackground,
        border = BorderStroke(HavenTokens.Layout.Border, colors.primary.copy(.32f))) {
        val light = Brush.linearGradient(listOf(SeleneArt.ice.copy(.14f), colors.primary.copy(.1f),
            SeleneArt.violet.copy(.26f), SeleneArt.rose.copy(.18f)))
        Column(Modifier.fillMaxWidth().background(light).padding(Space.lg),
            verticalArrangement = Arrangement.spacedBy(Space.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                StatusPill(file.extension.uppercase(), colors.primary.copy(.16f), colors.onPrimaryContainer)
            }
            val fraction = dragging ?: (position.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f)
            val time = clock((fraction * total).toLong())
            val name = label(S.studio_seek)
            WaveSlider(wave?.peaks, fraction, total > 0, name, time, { dragging = it }) {
                position = ((dragging ?: fraction) * total).toLong()
                player?.seekTo(position)
                dragging = null
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text(time, style = MaterialTheme.typography.labelLarge)
                FilledIconButton(
                    onClick = { if (active) player?.pause() else play() },
                    colors = IconButtonDefaults.filledIconButtonColors(colors.onBackground, colors.background),
                    modifier = Modifier.size(HavenTokens.Layout.VoiceControl),
                ) {
                    Icon(if (active) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        label(if (active) S.studio_pause else S.studio_play), Modifier.size(HavenTokens.Hero.Icon))
                }
                Text(clock(total), style = MaterialTheme.typography.labelLarge)
            }
            if (subtitle != null) Text(subtitle, Modifier.align(Alignment.CenterHorizontally),
                style = MaterialTheme.typography.bodySmall, color = colors.onPrimaryContainer)
        }
    }
    if (vm.speakers.route == null && vm.speakers.android.route == null) {
        fun open(android: Boolean) {
            player?.pause()
            val type = when (mime) {
                "audio/wave", "audio/x-wav" -> "audio/wav"
                "audio/x-m4a" -> "audio/mp4"
                "audio/x-flac" -> "audio/flac"
                "audio/mp3" -> "audio/mpeg"
                else -> mime
            }
            val clip = OutputClip(file, type)
            if (android) vm.speakers.android.open(clip) else vm.speakers.open(clip)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            listOf(false, true).forEach { android ->
                HavenOutlinedButton({ open(android) }, Modifier.weight(1f).heightIn(min = HavenTokens.Layout.TouchTarget),
                    contentPadding = PaddingValues(Space.sm), enabled = vm.work == null) {
                    Icon(if (android) Icons.Rounded.Devices else Icons.Rounded.Speaker, null)
                    Spacer(Modifier.width(Space.xs))
                    Text(label(if (android) S.audio_devices else S.speaker_choose),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }
    if (failed) Banner(BannerSeverity.Error, label(S.studio_play_error))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WaveSlider(peaks: FloatArray?, fraction: Float, ready: Boolean, name: String, time: String,
                       drag: (Float) -> Unit, seek: () -> Unit) {
    val colors = HavenDarkColors
    val spectrum = remember {
        Brush.horizontalGradient(listOf(SeleneArt.ice, SeleneArt.pearl, colors.primary, SeleneArt.rose))
    }
    Slider(value = fraction, onValueChange = drag, onValueChangeFinished = seek, enabled = ready,
        colors = SliderDefaults.colors(thumbColor = colors.onBackground),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = name; stateDescription = time },
        track = {
            Canvas(Modifier.fillMaxWidth().height(HavenTokens.Layout.VoiceControl)) {
                val count = peaks?.size ?: 1
                val step = size.width / count
                if (peaks == null) {
                    drawLine(colors.secondary.copy(alpha = .5f), Offset(0f, center.y), Offset(size.width, center.y),
                        Space.xs.toPx(), StrokeCap.Round)
                } else peaks.forEachIndexed { index, peak ->
                    val x = (index + .5f) * step
                    val half = (size.height * peak * .46f).coerceAtLeast(step * .35f)
                    drawLine(spectrum, Offset(x, center.y - half), Offset(x, center.y + half),
                        step * .64f, StrokeCap.Round, alpha = if (x <= size.width * fraction) 1f else .57f)
                }
            }
        })
}
