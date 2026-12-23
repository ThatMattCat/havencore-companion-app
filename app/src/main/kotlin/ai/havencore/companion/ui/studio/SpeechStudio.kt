package ai.havencore.companion.ui.studio

import ai.havencore.companion.HavenCoreApp
import ai.havencore.companion.R.string as S
import ai.havencore.companion.net.VoiceList
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import ai.havencore.companion.ui.today.HomeSource
import android.animation.ValueAnimator
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.io.File

@Composable
internal fun studioModel(url: String): StudioViewModel {
    val app = (LocalContext.current.applicationContext as HavenCoreApp).container
    return viewModel(key = "studio:$url", factory = viewModelFactory {
        initializer { StudioViewModel(app, url, createSavedStateHandle()) }
    })
}

@Composable
internal fun CheckServices(vararg sources: HomeSource<*>) {
    LifecycleResumeEffect(*sources) {
        sources.forEach { it.refresh() }
        onPauseOrDispose { sources.forEach { it.pause() } }
    }
}

@Composable
internal fun serviceLabel(source: HomeSource<*>, provider: String? = null): String = when {
    source.refreshing -> label(S.studio_checking)
    source.failed -> label(S.home_failed)
    provider != null -> label(S.studio_available, provider)
    source.value != null -> label(S.studio_ready)
    else -> label(S.studio_checking)
}

@Composable
internal fun ServiceStatus(source: HomeSource<*>, offline: Int, provider: String? = null) {
    CheckServices(source)
    if (source.failed && !source.refreshing) {
        Banner(BannerSeverity.Warning, label(offline), actionLabel = label(S.home_retry), onAction = source::refresh)
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val colors = MaterialTheme.colorScheme
            StatusPill(serviceLabel(source, provider), colors.secondaryContainer, colors.onSecondaryContainer)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = source::refresh, enabled = !source.refreshing) {
                Icon(Icons.Rounded.Refresh, label(S.today_refresh))
            }
        }
    }
}

@Composable
internal fun StudioProgress(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    val severity = if (ValueAnimator.areAnimatorsEnabled()) BannerSeverity.Progress else BannerSeverity.Info
    Banner(severity, text, Modifier.semantics {
        liveRegion = LiveRegionMode.Polite
        progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
    }, icon = Icons.Rounded.HourglassTop, actionLabel = actionLabel, onAction = onAction)
}

@Composable
internal fun Feedback(vm: StudioViewModel) {
    SpeakerControls(vm.speakers)
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    vm.error?.let { Banner(BannerSeverity.Error, label(it), live) }
    if (vm.savedAudio) Banner(BannerSeverity.Info, label(S.studio_saved), live, icon = Icons.Rounded.Check)
}

@Composable
internal fun StudioAction(title: String, enabled: Boolean, description: String? = null, action: () -> Unit) {
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxWidth().padding(vertical = Space.sm),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        description?.let { Text(it, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant) }
        HavenButton(onClick = { focus.clearFocus(); action() }, enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = HavenTokens.Layout.TouchTarget)) { Text(title) }
    }
}

@Composable
internal fun ColumnScope.SpeechStudio(vm: StudioViewModel) {
    val script = vm.draft.script
    val source = vm.speech
    val list = source.value
    val idle = vm.work == null
    val streaming = list?.capabilities?.streaming == true && script.stream
    val file = vm.resultFile()
    val scroll = rememberScrollState()
    LifecycleResumeEffect(vm) { onPauseOrDispose { vm.leave() } }
    DisposableEffect(vm) { onDispose { vm.clearFeedback() } }
    Column(Modifier.weight(1f).verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        ServiceStatus(source, S.studio_speech_offline, list?.capabilities?.provider)
        OutlinedTextField(script.text, { if (it.length <= StudioViewModel.MAX_SCRIPT) vm.edit(script.copy(text = it)) },
            Modifier.fillMaxWidth(), enabled = idle, minLines = 3, maxLines = 6,
            label = { Text(label(S.studio_script)) }, placeholder = { Text(label(S.studio_placeholder)) },
            shape = MaterialTheme.shapes.large,
            supportingText = if (script.text.length < 3500) null else ({
                Text(label(S.studio_limit, script.text.length, StudioViewModel.MAX_SCRIPT))
            }))
        if (list != null && !source.failed) {
            VoicePicker(script, list, idle, vm::edit)
            if (list.capabilities.streaming) {
                Row(Modifier.fillMaxWidth().toggleable(streaming, enabled = idle, role = Role.Switch) {
                    vm.edit(script.copy(stream = it))
                }.minimumInteractiveComponentSize(), verticalAlignment = Alignment.CenterVertically) {
                    Text(label(S.studio_live), Modifier.weight(1f))
                    Switch(streaming, onCheckedChange = null, enabled = idle)
                }
            }
            if (!streaming) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                    Choice(label(S.studio_format), list.playable, script.format, idle, Modifier.weight(1f),
                        { it.uppercase() }) { vm.edit(script.copy(format = it)) }
                    if (list.capabilities.speed) {
                        Choice(label(S.studio_speed), listOf(.75f, 1f, 1.25f, 1.5f), script.speed, idle,
                            Modifier.weight(1f), { label(S.studio_rate, it) }) { vm.edit(script.copy(speed = it)) }
                    }
                }
            }
        }
        if (file != null && vm.work != Work.Streaming) {
            if (file.isFile) {
                Preview(vm, file, file.audioMime(), label(S.studio_output), if (vm.draft.chunks == 0)
                    label(S.studio_generated, vm.draft.elapsed)
                else label(S.studio_latency, vm.draft.elapsed, vm.draft.chunks))
            } else Banner(BannerSeverity.Warning, label(S.studio_lost))
        }
        Spacer(Modifier.height(Space.xs))
    }
    Feedback(vm)
    when (vm.work) {
        Work.Generating, Work.Streaming -> StudioProgress(
            if (vm.work == Work.Streaming) label(S.studio_streaming, vm.received) else label(S.studio_working),
            actionLabel = label(if (vm.work == Work.Streaming) S.studio_stop else S.share_cancel), onAction = vm::cancel)
        Work.Saving -> StudioProgress(label(S.studio_saving))
        else -> if (file?.isFile == true) {
            Export(file, file.audioMime(), vm::save, { vm.share(file) },
                { vm.error = S.studio_save_error }, { vm.error = S.studio_share_error })
        } else {
            StudioAction(label(if (streaming) S.studio_listen else S.studio_generate),
                idle && !source.failed && !source.refreshing && script.text.isNotBlank() &&
                    list?.voices?.any { it.id == (script.voice ?: list.default) } == true,
                label(S.studio_tts_privacy, vm.destination), vm::generate)
        }
    }
}

@Composable
private fun <T> Choice(title: String, options: List<T>, current: T, enabled: Boolean, modifier: Modifier,
                       display: @Composable (T) -> String, select: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        HavenOutlinedButton({ expanded = true }, Modifier.fillMaxWidth().heightIn(min = HavenTokens.Layout.TouchTarget),
            enabled = enabled, contentPadding = PaddingValues(horizontal = Space.md)) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelSmall)
                Text(display(current.takeIf { it in options } ?: options.first()))
            }
            Icon(Icons.Rounded.ExpandMore, null)
        }
        DropdownMenu(expanded, { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem({ Text(display(option)) }, { expanded = false; select(option) })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoicePicker(script: Script, list: VoiceList, enabled: Boolean, edit: (Script) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val voice = script.voice ?: list.default
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled) { expanded = true }
        .minimumInteractiveComponentSize(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        Icon(Icons.Rounded.GraphicEq, null, tint = MaterialTheme.colorScheme.primary)
        Text(label(S.studio_voice), style = MaterialTheme.typography.titleMedium)
        Text(if (list.voices.any { it.id == voice }) voice else label(S.studio_missing),
            Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
        Icon(Icons.Rounded.ExpandMore, null)
    }
    if (expanded) ModalBottomSheet(onDismissRequest = { expanded = false }) {
        Text(label(S.studio_voice), Modifier.padding(horizontal = Space.xl).semantics { heading() },
            style = MaterialTheme.typography.titleLarge)
        LazyColumn {
            items(list.voices) { item ->
                val kind = label(when (item.kind) {
                    "user" -> S.studio_custom
                    "bundled" -> S.studio_bundled
                    else -> S.studio_alias
                })
                ListItem(headlineContent = { Text(item.label) },
                    supportingContent = { Text(if (item.id == list.default) "$kind · ${label(S.studio_default)}" else kind) },
                    trailingContent = { RadioButton(voice == item.id, null) },
                    modifier = Modifier.clickable { edit(script.copy(voice = item.id)); expanded = false }
                        .semantics { selected = voice == item.id })
            }
        }
    }
}

@Composable
internal fun Export(
    file: File,
    mime: String,
    onSave: (android.net.Uri) -> Unit,
    share: () -> Intent,
    saveFailed: () -> Unit,
    shareFailed: () -> Unit,
) = key(file) {
    val ctx = LocalContext.current
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) {
        if (it != null) onSave(it)
    }
    Row(Modifier.fillMaxWidth().padding(vertical = Space.sm), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        HavenButton({
            runCatching { save.launch("HavenCore.${file.extension}") }.onFailure { saveFailed() }
        }, Modifier.weight(1f).heightIn(min = HavenTokens.Layout.TouchTarget)) {
            Icon(Icons.Rounded.Download, null)
            Spacer(Modifier.width(Space.sm))
            Text(label(S.studio_save))
        }
        HavenOutlinedButton({
            runCatching { ctx.startActivity(Intent.createChooser(share(), null)) }
                .onFailure { shareFailed() }
        }, Modifier.weight(1f).heightIn(min = HavenTokens.Layout.TouchTarget)) {
            Icon(Icons.Rounded.Share, null)
            Spacer(Modifier.width(Space.sm))
            Text(label(S.studio_share))
        }
    }
}
