package ai.havencore.companion.ui.studio

import ai.havencore.companion.R.string as S
import ai.havencore.companion.net.VisionResponse
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import android.Manifest
import android.content.pm.PackageManager
import android.widget.VideoView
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.io.File
import kotlinx.coroutines.delay

@Composable
internal fun ColumnScope.VisionStudio(vm: VisionViewModel, chat: (String) -> Unit) {
    val draft = vm.draft
    val media = vm.file
    val answer = draft.answer
    val idle = vm.work == null
    var playable by remember(media) { mutableStateOf(false) }
    val scroll = rememberScrollState()
    LaunchedEffect(media, answer != null) { scroll.scrollTo(0) }
    LifecycleResumeEffect(vm) {
        onPauseOrDispose { if (vm.work == VisionWork.Analyzing) vm.cancel() }
    }
    Column(Modifier.weight(1f).verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        if (answer != null) {
            Answer(answer, vm::editAnswer)
            TextButton(vm::askAgain) { Text(label(S.vision_again)) }
        } else {
            ServiceStatus(vm.health, S.vision_offline)
        }
        when {
            media == null -> EmptyState(Icons.Rounded.ImageSearch, label(S.vision_title), label(S.vision_hint))
            draft.video -> key(media) { ClipPreview(media, idle && answer == null) { playable = it } }
            else -> vm.photo?.let {
                val height = if (LocalDensity.current.fontScale > 1.15f) HavenTokens.Hero.Disc
                    else HavenTokens.Layout.DetailHeight
                PhotoPreview(it, label(S.share_preview), Modifier.fillMaxWidth().height(height))
            }
        }
        if (media != null && answer == null) {
            Question(draft.question, idle, vm::edit)
        }
        if (media != null) {
            MediaPicker(vm, idle)
        }
    }
    vm.error?.let {
        Banner(BannerSeverity.Error, label(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
    when (vm.work) {
        VisionWork.Opening -> StudioProgress(label(S.vision_loading), label(S.share_cancel), vm::cancel)
        VisionWork.Analyzing -> StudioProgress(label(S.share_analyzing), label(S.share_cancel), vm::cancel)
        null -> when {
            answer != null -> StudioAction(label(S.share_open_chat), answer.response.isNotBlank()) {
                chat(answer.response)
            }
            media == null -> {
                Text(label(S.vision_local), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                MediaPicker(vm, true)
            }
            else -> StudioAction(label(S.vision_submit),
                vm.ready && draft.question.isNotBlank() && media.isFile &&
                    (if (draft.video) playable else vm.photo != null),
                vm.destination?.let { label(if (draft.video) S.vision_video_privacy else S.vision_photo_privacy, it) },
                vm::analyze)
        }
    }
}

@Composable
private fun MediaPicker(vm: VisionViewModel, enabled: Boolean) {
    val ctx = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.pick(it)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture(), vm::cameraResult)
    fun launchCamera() {
        runCatching { camera.launch(vm.cameraUri()) }.onFailure {
            vm.cameraResult(false)
            vm.error = S.vision_camera_error
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) launchCamera() else vm.error = S.vision_denied
    }
    val compact = LocalDensity.current.fontScale > 1.15f && vm.file != null
    val button = Modifier.heightIn(min = HavenTokens.Layout.TouchTarget)
    Row(Modifier.fillMaxWidth().padding(vertical = Space.sm),
        horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
        HavenOutlinedButton({
            val cameraPermission = Manifest.permission.CAMERA
            if (ContextCompat.checkSelfPermission(ctx, cameraPermission) == PackageManager.PERMISSION_GRANTED)
                launchCamera() else permission.launch(cameraPermission)
        }, button.weight(1f), enabled, contentPadding = PaddingValues(Space.sm)) {
            if (!compact) {
                Icon(Icons.Rounded.PhotoCamera, null)
                Spacer(Modifier.width(Space.xs))
            }
            Text(label(S.vision_camera))
        }
        HavenTonalButton({
            runCatching { picker.launch(arrayOf("image/*", "video/mp4", "video/webm")) }
                .onFailure { vm.error = S.vision_import_error }
        }, button.weight(1f), enabled, contentPadding = PaddingValues(Space.sm)) {
            if (!compact) {
                Icon(Icons.Rounded.PhotoLibrary, null)
                Spacer(Modifier.width(Space.xs))
            }
            Text(label(S.vision_gallery))
        }
        if (vm.file != null) {
            IconButton(vm::clear, enabled = enabled) { Icon(Icons.Rounded.DeleteOutline, label(S.vision_clear)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Question(text: String, enabled: Boolean, edit: (String) -> Unit) {
    OutlinedTextField(text, edit, Modifier.fillMaxWidth(), readOnly = !enabled, minLines = 2, maxLines = 5,
        label = { Text(label(S.vision_question)) }, shape = MaterialTheme.shapes.large,
        supportingText = if (text.length < 3500) null else ({ Text(label(S.studio_limit, text.length, 4000)) }))
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        listOf(S.vision_describe_label to S.vision_describe, S.vision_read_label to S.vision_read,
            S.vision_objects_label to S.vision_objects, S.vision_unusual_label to S.vision_unusual)
            .forEach { (title, preset) ->
                val prompt = label(preset)
                FilterChip(text == prompt, { edit(prompt) }, { Text(label(title)) }, enabled = enabled)
            }
    }
}

@Composable
private fun Answer(answer: VisionResponse, edit: (String) -> Unit) {
    val usage = answer.usage
    val info = listOfNotNull(answer.model?.takeIf { it.isNotBlank() },
        answer.latency?.let { label(S.vision_latency, it) },
        usage?.input?.let { label(S.vision_input, it) },
        usage?.output?.let { label(S.vision_output, it) },
        usage?.total?.let { label(S.vision_tokens, it) })
    OutlinedTextField(answer.response, edit, Modifier.fillMaxWidth(), minLines = 4, maxLines = 9,
        label = { Text(label(S.vision_answer)) }, shape = MaterialTheme.shapes.large)
    if (info.isNotEmpty()) Text(info.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(label(S.vision_review), style = MaterialTheme.typography.bodyMedium)
}

/** Only a private, bounded local copy is played. Never send a clip the phone cannot preview. */
@Composable
private fun ClipPreview(file: File, enabled: Boolean, ready: (Boolean) -> Unit) {
    var player by remember { mutableStateOf<VideoView?>(null) }
    var duration by remember { mutableIntStateOf(0) }
    var position by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    fun pause() {
        player?.pause()
        playing = false
    }
    LifecycleResumeEffect(file) { onPauseOrDispose { pause() } }
    LaunchedEffect(enabled) { if (!enabled) pause() }
    LaunchedEffect(playing) {
        while (playing) {
            position = player?.currentPosition ?: 0
            delay(250)
        }
    }
    if (failed) {
        Banner(BannerSeverity.Error, label(S.vision_import_error))
        return
    }
    Box(Modifier.fillMaxWidth().height(HavenTokens.Layout.DetailHeight), contentAlignment = Alignment.Center) {
        AndroidView(factory = { context ->
            VideoView(context).apply {
                player = this
                setOnPreparedListener { mp ->
                    duration = mp.duration
                    failed = duration <= 0 || mp.videoWidth <= 0
                    ready(!failed)
                    seekTo(1)
                }
                setOnCompletionListener {
                    playing = false
                    position = 0
                    seekTo(1)
                }
                setOnErrorListener { _, _, _ ->
                    playing = false
                    failed = true
                    ready(false)
                    true
                }
                setVideoPath(file.path)
            }
        }, onRelease = { it.stopPlayback(); player = null })
    }
    if (duration > 0) {
        val seek = label(S.studio_seek)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton({
                if (playing) pause() else {
                    player?.start()
                    playing = true
                }
            }, enabled = enabled) {
                if (playing) Icon(Icons.Rounded.Pause, label(S.vision_pause))
                else Icon(Icons.Rounded.PlayArrow, label(S.vision_play))
            }
            Slider(position.toFloat(), {
                pause()
                position = it.toInt()
                player?.seekTo(position)
            }, Modifier.weight(1f).semantics { contentDescription = seek }, enabled = enabled,
                valueRange = 0f..duration.toFloat())
            Text(clock(duration.toLong()), style = MaterialTheme.typography.labelMedium)
        }
    } else StudioProgress(label(S.vision_loading))
}
