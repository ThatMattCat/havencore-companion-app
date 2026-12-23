package ai.havencore.companion.ui.studio

import ai.havencore.companion.R.string as S
import ai.havencore.companion.net.ImageSize
import ai.havencore.companion.ui.components.Banner
import ai.havencore.companion.ui.components.BannerSeverity
import ai.havencore.companion.ui.components.HavenTonalButton
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*

@Composable
internal fun ImageControls(vm: ImageViewModel) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val draft = vm.draft
    val selected = vm.sizes.firstOrNull { it.ratio == draft.aspectRatio }
    if (draft.suggestion != null) {
        SuggestionSheet(vm, draft.suggestion)
    } else if (vm.enhancing) {
        StudioProgress(label(S.image_enhancing), label(S.image_cancel), vm::discard)
    } else if (vm.supportsEnhance || draft.undo != null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (vm.supportsEnhance) {
                HavenTonalButton({ focus.clearFocus(); vm.enhance() }, enabled = vm.canEnhance) {
                    Icon(Icons.Rounded.AutoFixHigh, null, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(label(S.image_enhance))
                }
            }
            Spacer(Modifier.weight(1f))
            if (draft.undo != null) TextButton(vm::undo) {
                Icon(Icons.AutoMirrored.Rounded.Undo, null, Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(label(S.image_undo))
            }
        }
        if (vm.enhanceFailed) RewriteError()
    }
    if (!vm.supportedRatio && vm.ready) {
        Banner(BannerSeverity.Warning, label(S.image_ratio_unavailable),
            actionLabel = label(S.image_square), onAction = { vm.edit(ratio = "1:1") })
    }
    if (vm.sizes.isEmpty()) return
    Row(Modifier.fillMaxWidth().clickable { focus.clearFocus(); choosing = true }.minimumInteractiveComponentSize(),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        selected?.let { RatioIcon(it) }
        Column(Modifier.weight(1f)) {
            Text(label(S.image_aspect), style = MaterialTheme.typography.titleMedium)
            Text(selected?.description() ?: draft.aspectRatio, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Rounded.ExpandMore, null)
    }
    if (choosing) RatioSheet(vm.sizes, selected, { choosing = false }) {
        vm.edit(ratio = it.ratio)
        choosing = false
    }
}

@Composable
private fun ImageSize.description() = label(S.image_size, ratio, width, height)

@Composable
private fun RatioIcon(preset: ImageSize) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(HavenTokens.Hero.Icon)) {
        val scale = (size.minDimension - Space.sm.toPx()) / maxOf(preset.width, preset.height, 1)
        val rect = Size(preset.width * scale, preset.height * scale)
        drawRoundRect(color, Offset((size.width - rect.width) / 2, (size.height - rect.height) / 2),
            rect, CornerRadius(HavenTokens.Radius.xs.toPx()), Stroke(Space.xs.toPx() / 2))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RatioSheet(sizes: List<ImageSize>, current: ImageSize?, dismiss: () -> Unit, choose: (ImageSize) -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.xl).verticalScroll(rememberScrollState())
            .selectableGroup().padding(bottom = Space.lg), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
            Text(label(S.image_aspect), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            sizes.forEach { size ->
                val selected = size == current
                Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) { choose(size) }
                    .minimumInteractiveComponentSize(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.lg)) {
                    RatioIcon(size)
                    Text(size.description(), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    RadioButton(selected, onClick = null)
                }
            }
        }
    }
}

@Composable
private fun RewriteError() {
    Banner(BannerSeverity.Error, label(S.image_enhance_error),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SuggestionSheet(vm: ImageViewModel, suggestion: String) {
    ModalBottomSheet(onDismissRequest = vm::discard,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.xl).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.sm)) {
            Text(label(S.image_original), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text(vm.draft.prompt, Modifier.heightIn(max = HavenTokens.Layout.DetailHeight)
                .verticalScroll(rememberScrollState()),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(suggestion, vm::revise, Modifier.fillMaxWidth(), readOnly = vm.enhancing,
                minLines = 5, maxLines = 10, shape = MaterialTheme.shapes.large,
                label = { Text(label(S.image_enhanced)) },
                supportingText = { Text(label(S.studio_limit, suggestion.length, 4000)) })
            if (vm.enhanceFailed) RewriteError()
            if (vm.enhancing) StudioProgress(label(S.image_enhancing))
            else StudioAction(label(S.image_accept), suggestion.isNotBlank(), action = vm::accept)
            Row(Modifier.fillMaxWidth().padding(bottom = Space.sm), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(vm::discard) { Text(label(S.image_discard)) }
                TextButton(vm::enhance, enabled = vm.canEnhance) { Text(label(S.image_again)) }
            }
        }
    }
}
