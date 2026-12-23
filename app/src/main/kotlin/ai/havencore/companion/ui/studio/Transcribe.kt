package ai.havencore.companion.ui.studio

import ai.havencore.companion.R.string as S
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.text.style.TextAlign
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay

@Composable
internal fun ColumnScope.Transcribe(vm: StudioViewModel, chat: (String) -> Unit, studio: () -> Unit) {
    val input = vm.draft.input
    val imported = vm.draft.imported
    val source = vm.recognition
    val idle = vm.work == null
    val file = vm.inputFile()
    val hasTranscript = input.elapsed != null
    var remove by remember { mutableStateOf(false) }
    var replace by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) vm.record() else vm.error = S.studio_mic_denied
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.importClip(it)
    }
    val recording = vm.work in listOf(Work.Recording, Work.Starting, Work.Stopping)
    LifecycleResumeEffect(vm) { onPauseOrDispose { vm.leave() } }
    DisposableEffect(vm) { onDispose { vm.clearFeedback() } }
    BackHandler(recording) { vm.cancel() }

    fun useTranscript() {
        vm.edit(vm.draft.script.copy(text = input.text))
        studio()
    }

    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Space.md)) {
        ServiceStatus(source, S.studio_stt_offline)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(S.studio_record, S.studio_file).forEachIndexed { index, name ->
                SegmentedButton(imported == (index == 1), { vm.chooseInput(index == 1) },
                    SegmentedButtonDefaults.itemShape(index, 2), enabled = idle,
                    modifier = Modifier.heightIn(min = HavenTokens.Layout.TouchTarget)) { Text(label(name)) }
            }
        }
        if (file == null) {
            Column(Modifier.fillMaxWidth().padding(vertical = Space.xxl),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.lg)) {
                val amplitude by vm.amplitude.collectAsState()
                Box(Modifier.size(HavenTokens.Hero.Disc), contentAlignment = Alignment.Center) {
                    VoiceHalo(Modifier.fillMaxSize(), amplitude / 6000f)
                    HeroDisc(if (recording) Icons.Rounded.Stop else if (imported) Icons.Rounded.AudioFile else Icons.Rounded.Mic,
                        MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                }
                if (recording) RecordTime(vm)
                else Text(label(if (imported) S.studio_file_hint else S.studio_mic_hint),
                    Modifier.padding(horizontal = Space.lg), textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            if (!file.isFile) Banner(BannerSeverity.Warning, label(S.studio_lost))
            else if (idle) Preview(vm, file, requireNotNull(input.clip).mime, label(if (imported) S.studio_file else S.studio_clip))
            if (hasTranscript) {
                OutlinedTextField(input.text, {
                    if (it.length <= StudioViewModel.MAX_TRANSCRIPT) vm.edit(input.copy(text = it))
                }, Modifier.fillMaxWidth(), minLines = 3, maxLines = 7, enabled = idle,
                    label = { Text(label(S.studio_transcript)) }, shape = MaterialTheme.shapes.large,
                    supportingText = { Text(label(S.studio_transcribed, requireNotNull(input.elapsed))) })
                if (input.text.length > StudioViewModel.MAX_SCRIPT) {
                    Text(label(S.studio_too_long), style = MaterialTheme.typography.bodySmall)
                }
                HavenOutlinedButton({ chat(input.text) }, Modifier.fillMaxWidth().heightIn(min = HavenTokens.Layout.TouchTarget),
                    enabled = idle && input.text.isNotBlank()) { Text(label(S.share_open_chat)) }
            } else {
                OutlinedTextField(input.language, {
                    if (it.length <= 3 && it.all(Char::isLetter)) vm.edit(input.copy(language = it.lowercase()))
                }, Modifier.fillMaxWidth(), singleLine = true, enabled = idle,
                    label = { Text(label(S.studio_language)) }, placeholder = { Text(label(S.studio_auto)) },
                    supportingText = { Text(label(S.studio_language_hint)) })
            }
            TextButton({ if (hasTranscript) remove = true else vm.discardInput() },
                Modifier.align(Alignment.CenterHorizontally), enabled = idle) {
                Icon(Icons.Rounded.DeleteOutline, null)
                Spacer(Modifier.width(Space.sm))
                Text(label(S.studio_discard))
            }
        }
    }
    Feedback(vm)

    when (vm.work) {
        Work.Recording -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = vm::cancel) { Text(label(S.share_cancel)) }
            HavenButton(vm::stopMic, Modifier.weight(1f).heightIn(min = HavenTokens.Layout.TouchTarget)) {
                Icon(Icons.Rounded.Stop, null)
                Text(label(S.studio_stop))
            }
        }
        Work.Starting, Work.Stopping, Work.Importing, Work.Transcribing ->
            StudioProgress(label(when (vm.work) {
                Work.Starting -> S.studio_starting
                Work.Stopping -> S.studio_stopping
                Work.Importing -> S.studio_importing
                else -> S.studio_transcribing
            }), actionLabel = label(S.share_cancel), onAction = vm::cancel)
        else -> when {
            hasTranscript -> StudioAction(label(S.studio_use), idle && input.text.isNotBlank() &&
                input.text.length <= StudioViewModel.MAX_SCRIPT) {
                if (vm.draft.script.text.isNotBlank() && vm.draft.script.text != input.text) replace = true
                else useTranscript()
            }
            file != null -> StudioAction(label(S.studio_transcribe), idle && file.isFile &&
                !source.failed && !source.refreshing && source.value == true,
                label(S.studio_stt_privacy, vm.destination), vm::transcribe)
            imported -> StudioAction(label(S.studio_pick), idle) {
                runCatching { picker.launch(arrayOf("audio/*")) }.onFailure { vm.error = S.studio_import_error }
            }
            else -> StudioAction(label(S.studio_start), idle) {
                val mic = Manifest.permission.RECORD_AUDIO
                if (ContextCompat.checkSelfPermission(ctx, mic) == PackageManager.PERMISSION_GRANTED) vm.record()
                else permission.launch(mic)
            }
        }
    }

    if (remove || replace) {
        fun dismiss() { remove = false; replace = false }
        AlertDialog(onDismissRequest = ::dismiss,
            title = { Text(label(if (remove) S.studio_discard_title else S.studio_replace)) },
            text = { Text(label(if (remove) S.studio_discard_body else S.studio_replace_body)) },
            confirmButton = {
                TextButton({
                    if (remove) vm.discardInput() else useTranscript()
                    dismiss()
                }) { Text(label(if (remove) S.studio_discard else S.studio_replace_action)) }
            },
            dismissButton = { TextButton(::dismiss) { Text(label(S.share_cancel)) } })
    }
}

@Composable
private fun RecordTime(vm: StudioViewModel) {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(vm.started) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(250)
        }
    }
    Text(label(S.studio_recording, clock((now - vm.started).coerceAtLeast(0))),
        style = MaterialTheme.typography.titleLarge)
}
