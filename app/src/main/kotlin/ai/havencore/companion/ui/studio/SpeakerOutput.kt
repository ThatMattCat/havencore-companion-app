package ai.havencore.companion.ui.studio

import ai.havencore.companion.R.string as S
import ai.havencore.companion.net.MAX_CLIP_BYTES
import ai.havencore.companion.net.StudioHttpError
import ai.havencore.companion.pairing.Speaker
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SpeakerControls(output: SpeakerController) {
    val route = output.route
    val clip = output.clip
    val pairing by output.pairing.collectAsStateWithLifecycle()
    AndroidOutput(output.android, pairing, output.origin)
    val matches = pairing.id != null && output.origin == pairing.origin &&
        (route == null || route.pairingId == pairing.id)
    LifecycleResumeEffect(output, pairing.busy, matches) {
        if (!pairing.busy) {
            if (matches) output.resume() else if (route != null) output.clear()
        }
        onPauseOrDispose { output.pause() }
    }
    if (!output.expanded) {
        if (route != null && matches) {
            Banner(BannerSeverity.Info, label(S.room_metadata, route.speaker.name, label(output.phase)),
                icon = Icons.Rounded.Speaker, actionLabel = label(S.speaker_controls), onAction = output::showControls)
        }
        return
    }
    ModalBottomSheet(onDismissRequest = output::minimize,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetMaxWidth = HavenTokens.Layout.ReadingWidth) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = Space.xl).padding(bottom = Space.xl),
            verticalArrangement = Arrangement.spacedBy(Space.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label(if (route == null) S.speaker_choose else S.speaker_title),
                    Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = output::minimize) { Icon(Icons.Rounded.Close, label(S.home_close)) }
            }
            val id = pairing.id
            when {
                pairing.busy -> StudioProgress(label(S.speaker_checking))
                id == null || !matches -> {
                    Banner(BannerSeverity.Info, label(S.speaker_pair))
                    if (route != null) TextButton(output::clear) { Text(label(S.speaker_done)) }
                }
                route != null -> NowPlaying(output, route.speaker, route.level)
                clip != null -> key(id, clip.file) { OutputPicker(output, id, clip) }
            }
        }
    }
}

@Composable
private fun OutputPicker(output: SpeakerController, id: String, clip: OutputClip) {
    if (clip.file.length() !in 1..MAX_CLIP_BYTES || clip.mime !in setOf(
            "audio/wav", "audio/mpeg", "audio/mp4", "audio/flac", "audio/ogg", "audio/aac")) {
        Banner(BannerSeverity.Warning, label(S.speaker_format))
        return
    }
    var rows by remember { mutableStateOf<List<Speaker>?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<Speaker?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    LaunchedEffect(refresh) {
        rows = null
        error = null
        try {
            rows = output.list(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = when ((e as? StudioHttpError)?.code) {
                404, 503 -> S.speaker_config
                else -> speakerError(e, S.speaker_offline)
            }
        }
    }
    val list = rows
    val target = selected
    when {
        error != null -> Banner(BannerSeverity.Warning, label(error!!),
            actionLabel = label(S.home_retry), onAction = { refresh++ })
        list == null -> StudioProgress(label(S.speaker_checking))
        target != null && target.standby -> StandbySpeaker(target, wake = { output.wake(id, target) },
            onReady = { selected = it }, onBack = { selected = null; refresh++ })
        target != null -> {
            var level by remember(target) { mutableIntStateOf(requireNotNull(target.volume).coerceAtLeast(1)) }
            SpeakerHeading(target)
            val title = label(S.speaker_volume)
            val value = label(S.room_level, level)
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text(value, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge)
                }
                Slider(level.toFloat(), { level = it.roundToInt() },
                    modifier = Modifier.semantics { contentDescription = title; stateDescription = value },
                    valueRange = 1f..100f)
                Text(label(S.speaker_held, requireNotNull(target.volume)), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Banner(BannerSeverity.Info, label(S.speaker_notice, clip.file.extension.uppercase(), output.origin.orEmpty()),
                icon = Icons.AutoMirrored.Rounded.VolumeUp)
            HavenButton({ output.play(clip, id, target, level) }, Modifier.fillMaxWidth().heightIn(min = HavenTokens.Layout.TouchTarget)) {
                Icon(Icons.Rounded.PlayArrow, null)
                Spacer(Modifier.width(Space.sm))
                Text(label(S.speaker_submit, level))
            }
            TextButton({ selected = null; refresh++ }, Modifier.fillMaxWidth()) { Text(label(S.speaker_another)) }
        }
        else -> {
            Text(label(if (list.any { it.standby }) S.speaker_standby_hint else S.speaker_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (list.size > 3 || search.isNotEmpty()) {
                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
                    shape = MaterialTheme.shapes.large, label = { Text(label(S.speaker_search)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) })
            }
            val filtered = list.filter {
                it.name.contains(search.trim(), true) || it.entity_id.contains(search.trim(), true)
            }
            if (filtered.isEmpty()) Banner(BannerSeverity.Info, label(S.speaker_empty))
            Column {
                filtered.forEach { speaker ->
                    val colors = MaterialTheme.colorScheme
                    Row(Modifier.fillMaxWidth().clickable(speaker.available || speaker.standby) {
                        focus.clearFocus()
                        selected = speaker
                    }.heightIn(min = HavenTokens.Layout.TouchTarget).padding(vertical = Space.md),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                        AccentDisc(if (speaker.standby) Icons.Rounded.PowerSettingsNew else Icons.Rounded.Speaker,
                            colors.secondaryContainer, colors.onSecondaryContainer)
                        Column(Modifier.weight(1f)) {
                            Text(speaker.name, style = MaterialTheme.typography.titleMedium)
                            Text(speaker.entity_id, style = MaterialTheme.typography.bodySmall, color = colors.secondary)
                            if (!speaker.available && !speaker.standby)
                                Text(label(S.room_unavailable), style = MaterialTheme.typography.labelMedium)
                        }
                        if (speaker.standby) StatusPill(label(S.speaker_standby),
                            colors.secondaryContainer, colors.onSecondaryContainer)
                        if (speaker.available) StatusPill(label(S.room_level, requireNotNull(speaker.volume)),
                            colors.primaryContainer, colors.onPrimaryContainer)
                    }
                }
            }
            HavenOutlinedButton({ refresh++ }, Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Refresh, null)
                Spacer(Modifier.width(Space.sm))
                Text(label(S.today_refresh))
            }
        }
    }
}

@Composable
private fun StandbySpeaker(
    target: Speaker,
    wake: suspend () -> Speaker,
    onReady: (Speaker) -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    SpeakerHeading(target)
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    when {
        error != null -> Banner(BannerSeverity.Warning, label(error!!), live)
        pending -> StudioProgress(label(S.speaker_waking))
        else -> {
            Text(label(S.speaker_wake_notice), style = MaterialTheme.typography.bodyMedium)
            HavenButton({
                if (pending) return@HavenButton
                pending = true
                // Only this tap can start a receiver. A retry refreshes the list.
                scope.launch {
                    try {
                        onReady(wake())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = speakerError(e, S.speaker_wake_failed)
                        pending = false
                    }
                }
            }, Modifier.fillMaxWidth().heightIn(min = HavenTokens.Layout.TouchTarget)) {
                Icon(Icons.Rounded.PowerSettingsNew, null)
                Spacer(Modifier.width(Space.sm))
                Text(label(S.speaker_wake))
            }
        }
    }
    if (!pending) TextButton(onBack, Modifier.fillMaxWidth()) {
        Text(label(if (error == null) S.speaker_another else S.speaker_refresh))
    }
}

@Composable
private fun SpeakerHeading(target: Speaker) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        AccentDisc(Icons.Rounded.Speaker, colors.primaryContainer, colors.onPrimaryContainer,
            size = HavenTokens.Layout.VoiceControl, iconSize = HavenTokens.Spacing.xl)
        Column {
            Text(target.name, style = MaterialTheme.typography.headlineSmall)
            Text(target.entity_id, style = MaterialTheme.typography.bodySmall, color = colors.secondary)
        }
    }
    HorizontalDivider()
}

@Composable
private fun NowPlaying(output: SpeakerController, speaker: Speaker, level: Int) {
    SpeakerHeading(speaker)
    val state = output.phase
    val uncertain = state == S.speaker_unknown || state == S.speaker_stop_unknown
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    when {
        output.busy -> StudioProgress(label(state))
        output.terminal && state != S.speaker_stopped && state != S.speaker_cancelled -> Banner(BannerSeverity.Warning, label(state), live)
        else -> {
            Text(label(state), live, style = MaterialTheme.typography.headlineSmall,
                color = if (uncertain) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            if (!output.terminal) Text(label(if (state == S.speaker_playing) S.speaker_verified
                else S.speaker_target, level), style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (uncertain) {
        Text(label(S.speaker_caution), style = MaterialTheme.typography.bodyMedium)
        HavenOutlinedButton(output::checkStatus, Modifier.fillMaxWidth(), enabled = !output.checking) {
            Text(label(S.speaker_check))
        }
    }
    if (!output.terminal) {
        HavenButton(output::stop, Modifier.fillMaxWidth().heightIn(min = HavenTokens.Layout.TouchTarget),
            enabled = !output.busy, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError)) {
            Icon(Icons.Rounded.Stop, null)
            Spacer(Modifier.width(Space.sm))
            Text(label(S.speaker_stop))
        }
    }
    if (output.terminal || uncertain) TextButton(output::clear, Modifier.fillMaxWidth()) {
        Text(label(if (output.terminal) S.speaker_done else S.speaker_dismiss))
    }
}
