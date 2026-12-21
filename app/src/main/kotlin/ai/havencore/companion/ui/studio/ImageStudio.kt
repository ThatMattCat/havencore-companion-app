package ai.havencore.companion.ui.studio

import ai.havencore.companion.R.string as S
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException

@Composable
internal fun ColumnScope.ImageStudio(vm: ImageViewModel) {
    val draft = vm.draft
    if (draft.viewing) {
        Results(vm)
        return
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val grant = draft.pending
    LaunchedEffect(lifecycle, grant, vm.error) {
        if (grant != null && vm.error == null) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.follow(grant) }
        }
    }
    var settings by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Space.md)) {
        if (!vm.supported) Banner(BannerSeverity.Warning, label(S.image_https))
        else if (!vm.busy) ServiceStatus(vm.health, S.image_offline)
        OutlinedTextField(draft.prompt, { vm.edit(it) }, Modifier.fillMaxWidth(), readOnly = vm.busy,
            minLines = if (LocalDensity.current.fontScale > 1.15f) 3 else 5, maxLines = 8,
            shape = MaterialTheme.shapes.large,
            label = { Text(label(S.image_prompt)) }, placeholder = { Text(label(S.image_hint)) },
            supportingText = if (draft.prompt.length < 3500) null else ({
                Text(label(S.studio_limit, draft.prompt.length, 4000))
            }))
        if (vm.busy) {
            Text(label(S.image_wait_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Row(Modifier.fillMaxWidth().clickable { settings = true }.minimumInteractiveComponentSize(),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                AccentDisc(Icons.Rounded.Tune, MaterialTheme.colorScheme.secondaryContainer,
                    MaterialTheme.colorScheme.onSecondaryContainer)
                Column(Modifier.weight(1f)) {
                    Text(label(S.image_options), style = MaterialTheme.typography.titleMedium)
                    Text(label(if (draft.options == ImageOptions()) S.image_defaults else S.image_custom),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Rounded.ExpandMore, null)
            }
            if (draft.results.isNotEmpty()) {
                TextButton({ vm.view(true) }) {
                    Icon(Icons.Rounded.Collections, null)
                    Spacer(Modifier.width(Space.sm))
                    Text(label(S.image_browse))
                }
            }
        }
    }
    val error = vm.error
    if (error != null) {
        Banner(if (error == S.image_stopped) BannerSeverity.Info else BannerSeverity.Error,
            label(error), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            actionLabel = if (grant != null) label(S.home_retry) else null, onAction = vm::retryStatus)
    }
    when {
        vm.submitting -> StudioProgress(label(S.image_sending))
        grant != null -> {
            if (error == null) StudioProgress(label(S.image_waiting, clock(vm.elapsed)))
            TextButton(vm::stopTracking, Modifier.align(Alignment.CenterHorizontally)) { Text(label(S.image_stop)) }
        }
        else -> StudioAction(label(S.image_submit), vm.canSubmit,
            vm.destination?.takeIf { vm.supported }?.let { label(S.image_privacy, it) }, vm::submit)
    }
    if (settings) SettingsSheet(draft.options, { settings = false }) {
        vm.edit(options = it)
        settings = false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(initial: ImageOptions, dismiss: () -> Unit, apply: (ImageOptions) -> Unit) {
    var negative by rememberSaveable { mutableStateOf(initial.negative) }
    var seed by rememberSaveable { mutableStateOf(initial.seed) }
    var steps by rememberSaveable { mutableStateOf(initial.steps) }
    val options = ImageOptions(negative, seed, steps)
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.xl).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.md)) {
            Text(label(S.image_options), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(label(S.image_optional), color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(negative, { if (it.length <= 2000) negative = it }, Modifier.fillMaxWidth(),
                minLines = 2, maxLines = 4, label = { Text(label(S.image_negative)) },
                placeholder = { Text(label(S.image_avoid)) })
            val numbers = KeyboardOptions(keyboardType = KeyboardType.Number)
            OutlinedTextField(seed, { if (it.length <= 20) seed = it }, Modifier.fillMaxWidth(),
                singleLine = true, keyboardOptions = numbers, label = { Text(label(S.image_seed)) },
                isError = !options.validSeed, supportingText = if (options.validSeed) null else ({
                    Text(label(S.image_seed_hint))
                }))
            OutlinedTextField(steps, { if (it.length <= 4) steps = it }, Modifier.fillMaxWidth(),
                singleLine = true, keyboardOptions = numbers, label = { Text(label(S.image_steps)) },
                isError = !options.validSteps, supportingText = { Text(label(S.image_steps_hint)) })
            StudioAction(label(S.image_apply), options.valid) { apply(options) }
        }
    }
}

@Composable
private fun ColumnScope.Results(vm: ImageViewModel) {
    val draft = vm.draft
    val index = draft.selected
    val results = draft.results
    val art = results[index]
    val file = vm.file(art)
    val ctx = LocalContext.current
    var compare by rememberSaveable { mutableStateOf(false) }
    val other = (index + 1) % results.size
    val selected = loadArtwork(vm, art)
    val name = label(S.image_result, index + 1, results.size)
    BackHandler { vm.view(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton({ vm.view(false) }, Modifier.weight(1f), enabled = !vm.saving) {
            Icon(Icons.Rounded.Edit, null)
            Spacer(Modifier.width(Space.sm))
            Text(label(S.image_edit))
        }
        if (results.size > 1) {
            FilledTonalButton({ compare = !compare }, Modifier.weight(1f)) {
                Text(label(if (compare) S.image_single else S.image_compare))
            }
        }
    }
    val alternative = if (compare && other != index) loadArtwork(vm, results[other]) else null
    val otherName = label(S.image_result, other + 1, results.size)
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = Space.sm)) {
        val ratio = selected.bitmap?.let { it.width.toFloat() / it.height } ?: 1f
        when {
            alternative == null -> ArtworkPane(selected, name, Modifier.fillMaxSize())
            ratio > maxWidth / maxHeight -> Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                ArtworkPane(selected, name, Modifier.weight(1f).fillMaxWidth(), selected = true)
                ArtworkPane(alternative, otherName, Modifier.weight(1f).fillMaxWidth())
            }
            else -> Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                ArtworkPane(selected, name, Modifier.weight(1f).fillMaxHeight(), selected = true)
                ArtworkPane(alternative, otherName, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ vm.view(true, (index - 1 + results.size) % results.size) },
            enabled = results.size > 1 && !vm.saving) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, label(S.image_previous))
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            Text(if (compare) label(S.image_selected) else label(S.image_time, clock(art.elapsed)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton({ vm.view(true, other) }, enabled = results.size > 1 && !vm.saving) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, label(S.image_next))
        }
    }
    vm.exportFeedback?.let {
        Banner(if (it == S.image_saved) BannerSeverity.Info else BannerSeverity.Error, label(it),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
    if (vm.saving) StudioProgress(label(S.image_saving))
    else if (selected.bitmap != null) {
        Export(file, "image/png", { vm.save(file, it) }, {
            require(file.isFile)
            shareMedia(ctx, file, "image/png")
        }, { vm.exportFeedback = S.image_save_error }, { vm.exportFeedback = S.image_share_error })
    }
}

private data class Picture(
    val bitmap: Bitmap? = null,
    val retry: (() -> Unit)? = null,
    val expired: Boolean = false,
)

@Composable
private fun loadArtwork(vm: ImageViewModel, art: Artwork): Picture = key(art.local) {
    var attempt by remember { mutableIntStateOf(0) }
    var result by remember(attempt) { mutableStateOf(Picture()) }
    LaunchedEffect(attempt) {
        result = try {
            Picture(vm.load(art))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is ai.havencore.companion.net.StudioHttpError && e.code in listOf(401, 403, 404))
                Picture(expired = true)
            else Picture(retry = { attempt++ })
        }
    }
    result
}

@Composable
private fun ArtworkPane(picture: Picture, title: String, modifier: Modifier, selected: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            picture.bitmap != null -> PhotoPreview(picture.bitmap, title, Modifier.fillMaxSize(), selected)
            picture.expired -> Text(label(S.image_expired))
            picture.retry != null -> {
                Text(label(S.image_unavailable))
                TextButton(picture.retry) { Text(label(S.home_retry)) }
            }
            else -> StudioProgress(label(S.image_fetching))
        }
    }
}

@Composable
internal fun PhotoPreview(bitmap: Bitmap, title: String, modifier: Modifier, selected: Boolean = false) {
    var open by remember(bitmap) { mutableStateOf(false) }
    val action = label(S.image_open)
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(Modifier.aspectRatio(bitmap.width.toFloat() / bitmap.height).clip(MaterialTheme.shapes.large)
            .clickable(onClickLabel = action) { open = true }) {
            Image(bitmap.asImageBitmap(), title, Modifier.fillMaxSize())
            if (selected) {
                Surface(Modifier.padding(Space.sm), shape = HavenTokens.Radius.pill,
                    color = MaterialTheme.colorScheme.primary) {
                    Icon(Icons.Rounded.Check, label(S.image_selected), Modifier.padding(Space.sm))
                }
            }
            Surface(Modifier.align(Alignment.BottomEnd).padding(Space.sm), shape = HavenTokens.Radius.pill,
                color = MaterialTheme.colorScheme.secondaryContainer) {
                Icon(Icons.Rounded.Fullscreen, null, Modifier.padding(Space.sm))
            }
        }
    }
    if (open) Dialog({ open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            var size by remember { mutableStateOf(IntSize.Zero) }
            var scale by remember { mutableFloatStateOf(1f) }
            var offset by remember { mutableStateOf(Offset.Zero) }
            val gestures = rememberTransformableState { zoom, pan, _ ->
                scale = (scale * zoom).coerceIn(1f, 5f)
                val dx = size.width * (scale - 1) / 2
                val dy = size.height * (scale - 1) / 2
                offset = Offset((offset.x + pan.x).coerceIn(-dx, dx), (offset.y + pan.y).coerceIn(-dy, dy))
            }
            Column(Modifier.safeDrawingPadding()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ open = false }) { Icon(Icons.Rounded.Close, label(S.home_close)) }
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton({ scale = if (scale > 1f) 1f else 2f; offset = Offset.Zero }) {
                        if (scale > 1f) Icon(Icons.Rounded.ZoomOut, label(S.image_fit))
                        else Icon(Icons.Rounded.ZoomIn, label(S.image_zoom))
                    }
                }
                Image(bitmap.asImageBitmap(), title, Modifier.fillMaxSize().clipToBounds()
                    .onSizeChanged { size = it }.transformable(gestures).graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    })
            }
        }
    }
}
