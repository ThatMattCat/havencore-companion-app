package ai.havencore.companion.ui.studio

import ai.havencore.companion.R.string as S
import ai.havencore.companion.net.MAX_CLIP_BYTES
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

private val action = Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AndroidOutput(sender: AudioSender, pairing: PairingState, origin: String?) {
    val route = sender.route
    val id = pairing.id
    val valid = id != null && pairing.origin == origin && (route == null || id == route.owner)
    LifecycleResumeEffect(sender, valid, pairing.busy) {
        if (!pairing.busy) {
            if (valid) sender.visible(true) else if (route != null) sender.clear()
        }
        onPauseOrDispose { sender.visible(false) }
    }
    if (!sender.expanded) {
        if (route != null && valid) Banner(BannerSeverity.Info, label(S.room_metadata, label(S.audio_devices),
            label(sender.phase)), icon = Icons.Rounded.Devices, actionLabel = label(S.speaker_controls),
            onAction = { sender.expanded = true })
        return
    }
    ModalBottomSheet(onDismissRequest = sender::close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), sheetMaxWidth = Layout.ReadingWidth) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = Space.xl).padding(bottom = Space.xl),
            verticalArrangement = Arrangement.spacedBy(Space.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label(S.audio_devices), Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge)
                IconButton(sender::close) { Icon(Icons.Rounded.Close, label(S.home_close)) }
            }
            when {
                pairing.busy -> StudioProgress(label(S.speaker_checking))
                id == null || !valid -> Banner(BannerSeverity.Info, label(S.speaker_pair))
                route != null -> AudioStatus(sender, route)
                else -> sender.clip?.let { source -> key(id, source) {
                    AudioPicker(sender, source, id, origin.orEmpty())
                } }
            }
        }
    }
}

@Composable
private fun AudioPicker(sender: AudioSender, source: OutputClip, id: String, origin: String) {
    if (source.file.length() !in 1..MAX_CLIP_BYTES || source.mime !in setOf(
            "audio/wav", "audio/mpeg", "audio/mp4", "audio/flac", "audio/ogg", "audio/aac")) {
        Banner(BannerSeverity.Warning, label(S.speaker_format))
        return
    }
    var rows by remember { mutableStateOf<List<AudioTarget>?>(null) }
    var selected by remember { mutableStateOf(listOf<AudioTarget>()) }
    var review by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(refresh) {
        rows = null
        error = null
        selected = emptyList()
        try {
            rows = sender.list(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = audioError(e, S.audio_offline)
        }
    }
    when {
        review -> {
            val limit = selected.minOf { requireNotNull(it.limit) }
            var level by remember { mutableIntStateOf(minOf(20, limit)) }
            selected.forEach { TargetRow(it) }
            HorizontalDivider()
            val title = label(S.audio_level, level)
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (limit > 1) Slider(level.toFloat(), { level = it.roundToInt() },
                Modifier.semantics { contentDescription = title }, valueRange = 1f..limit.toFloat())
            Text(label(S.audio_ceiling, limit), color = MaterialTheme.colorScheme.secondary)
            Banner(BannerSeverity.Warning, label(S.audio_public, origin))
            HavenButton({ sender.play(source, id, selected, level) }, action) { Text(label(S.audio_send, selected.size)) }
            TextButton({ review = false }, action) { Text(label(S.audio_edit)) }
            return
        }
        error != null -> Banner(BannerSeverity.Warning, label(error!!))
        rows == null -> { StudioProgress(label(S.speaker_checking)); return }
        rows.isNullOrEmpty() -> Banner(BannerSeverity.Info, label(S.audio_empty))
        else -> {
            Text(label(S.audio_select), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.secondary)
            rows.orEmpty().forEach { row ->
                val chosen = row in selected
                TargetRow(row, choose = { selected = if (chosen) selected - row else selected + row },
                    enabled = row.available && (chosen || selected.size < 8), selected = chosen)
            }
            HavenButton({ review = true }, action, enabled = selected.isNotEmpty()) {
                Text(label(S.audio_review, selected.size))
            }
        }
    }
    HavenOutlinedButton({ refresh++ }, action) { Text(label(S.today_refresh)) }
}

@Composable
private fun TargetRow(
    target: AudioTarget, track: AudioTrack? = null, choose: (() -> Unit)? = null,
    enabled: Boolean = false, selected: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val modifier = if (choose == null) action else action.toggleable(selected, enabled, Role.Checkbox) { choose() }
    Row(modifier.padding(vertical = Space.sm), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        AccentDisc(if (target.shared) Icons.Rounded.TabletAndroid else Icons.Rounded.PhoneAndroid,
            if (selected) colors.primaryContainer else colors.secondaryContainer,
            if (selected) colors.onPrimaryContainer else colors.onSecondaryContainer)
        Column(Modifier.weight(1f)) {
            Text(target.name, style = MaterialTheme.typography.titleMedium)
            Text(label(S.room_metadata, label(if (target.shared) S.audio_shared else S.audio_personal),
                target.area ?: label(S.room_unassigned)), style = MaterialTheme.typography.bodyMedium)
            Text(target.id, color = colors.secondary, style = MaterialTheme.typography.bodySmall)
            val state = when (track?.state ?: target.state) {
                "available" -> label(S.audio_limit, target.limit ?: 0)
                "quiet" -> label(S.audio_quiet)
                "busy" -> label(S.audio_busy)
                "playing" -> label(S.room_metadata, label(S.speaker_playing), label(S.room_level, track?.volume ?: 0))
                "queued", "loading", "starting" -> label(S.speaker_queued)
                "stopping" -> label(S.audio_wait_stop)
                "stopped" -> label(S.speaker_stopped)
                "lost", "failed" -> label(S.audio_interrupted)
                else -> label(S.audio_offline)
            }
            Text(state, style = MaterialTheme.typography.labelLarge, color = colors.primary)
        }
        if (choose != null) Checkbox(selected, null, enabled = enabled)
    }
}

@Composable
private fun AudioStatus(sender: AudioSender, route: AudioRoute) {
    when {
        sender.busy -> StudioProgress(label(sender.phase))
        else -> Banner(if (sender.uncertain || sender.done && sender.phase != S.audio_finished)
            BannerSeverity.Warning else BannerSeverity.Info, label(sender.phase),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
    if (!sender.done) HavenButton({ sender.watch(stop = true) }, action, enabled = !sender.busy) {
        Icon(Icons.Rounded.Stop, null)
        Spacer(Modifier.width(Space.sm))
        Text(label(S.audio_stop_all))
    }
    if (sender.uncertain) HavenOutlinedButton({ sender.watch() }, action) { Text(label(S.speaker_check)) }
    route.targets.forEach { target ->
        TargetRow(target, if (sender.uncertain) null else sender.tracks.find { it.id == target.id })
    }
    if (sender.done || sender.uncertain) TextButton(sender::clear, action) {
        Text(label(if (sender.done) S.speaker_done else S.speaker_dismiss))
    }
}
