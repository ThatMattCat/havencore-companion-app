package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.Role

private val full = Modifier.fillMaxWidth().heightIn(min = HavenTokens.Layout.TouchTarget)

private fun tag(value: String) = when (value) {
    "front" -> S.gallery_front
    "left" -> S.gallery_left
    "right" -> S.gallery_right
    "ir" -> S.gallery_ir
    "day" -> S.gallery_day
    "outdoor" -> S.gallery_outdoor
    "hat" -> S.gallery_hat
    else -> S.gallery_unknown
}

@Composable
private fun views(tags: List<String>) = tags.map { label(tag(it)) }.joinToString(", ")

@Composable
private fun Consent(text: String, checked: Boolean, set: (Boolean) -> Unit) {
    Row(full.toggleable(checked, role = Role.Checkbox, onValueChange = set),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        Checkbox(checked, null)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Coverage(session: VisitorSession, person: Person, gallery: FaceGallery) {
    val colors = MaterialTheme.colorScheme
    Text(person.name, style = MaterialTheme.typography.titleMedium)
    val missing = gallery.missing
    Banner(BannerSeverity.Info, if (missing.isEmpty()) label(S.gallery_all)
        else label(S.gallery_missing, views(missing)), icon = Icons.Rounded.PersonSearch)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm),
        verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        gallery.coverage.filterValues { it > 0 }.forEach { (view, count) ->
            StatusPill(label(S.gallery_counts, label(tag(view)), count),
                colors.secondaryContainer, colors.onSecondaryContainer)
        }
    }
    if (gallery.capture_cameras.isNotEmpty()) {
        var guiding by remember { mutableStateOf(false) }
        if (!guiding) {
            HavenButton({ guiding = true }, full) {
                Icon(Icons.Rounded.PhotoCamera, null)
                Spacer(Modifier.width(Space.sm))
                Text(label(S.gallery_start))
            }
        } else {
            val prompt = when {
                "front" in missing -> S.gallery_prompt_front
                "left" in missing -> S.gallery_prompt_left
                "right" in missing -> S.gallery_prompt_right
                else -> S.gallery_prompt_other
            }
            var camera by remember { mutableStateOf(gallery.capture_cameras.singleOrNull()) }
            var hat by remember { mutableStateOf(false) }
            Text(label(S.gallery_prompt, person.name, label(prompt)), style = MaterialTheme.typography.titleSmall)
            Caption(label(S.gallery_privacy))
            SectionTitle(S.gallery_select)
            Column(Modifier.selectableGroup()) {
                gallery.capture_cameras.forEach { source ->
                    Row(full.selectable(camera == source, role = Role.RadioButton, onClick = { camera = source }),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                        RadioButton(camera == source, null)
                        Text(source)
                    }
                }
            }
            Consent(label(S.gallery_tag), hat) { hat = it }
            HavenButton({ camera?.let { session.capture(it, hat) } }, full, enabled = camera != null) {
                Text(label(S.gallery_capture))
            }
            TextButton({ guiding = false }, full) { Text(label(S.vis_cancel)) }
            return
        }
    } else Caption(label(S.gallery_no_access))
    if (gallery.images.isNotEmpty()) SectionTitle(S.gallery_history)
    gallery.images.forEach { image ->
        val kind = label(if (image.automatic) S.gallery_automatic else S.gallery_approved)
        val source = image.camera ?: label(if (image.source == "upload") S.vis_upload else S.vis_reference)
        val primary = if (image.is_primary) label(S.vis_primary) else null
        Text(listOfNotNull(primary, kind, source).joinToString(" · "), style = MaterialTheme.typography.titleSmall)
        Caption(when {
            !image.available -> label(S.vis_photo_missing)
            image.conditions.tags.isEmpty() -> label(S.gallery_unknown)
            else -> views(image.conditions.tags)
        })
    }
}

@Composable
internal fun Reference(session: VisitorSession, person: Person) {
    val selected = session.selected
    if (selected == null) {
        TextButton(session::coverage, full) { Text(label(S.gallery_cancel)) }
        return
    }
    var consent by remember(selected) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        Image(selected.crop.asImageBitmap(), label(S.vis_crop), Modifier.size(HavenTokens.Hero.Disc)
            .clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceVariant))
        Text(person.name, style = MaterialTheme.typography.titleMedium)
        Text(selected.sample.camera)
        Caption(views(requireNotNull(selected.preview.conditions).tags))
    }
    Consent(label(S.gallery_consent, person.name), consent) { consent = it }
    HavenButton(session::saveReference, full, enabled = consent && !session.loading) {
        Text(label(S.vis_learn))
    }
    TextButton(session::coverage, full) { Text(label(S.gallery_discard)) }
}
