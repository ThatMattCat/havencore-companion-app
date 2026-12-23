package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.HavenButton
import ai.havencore.companion.ui.components.HavenOutlinedButton
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.Role

@Composable
internal fun RelatedReview(session: VisitorSession, group: RelatedFaces) {
    val saved = session.savedBatch
    if (saved != null) {
        Text(label(S.vis_batch_saved), style = MaterialTheme.typography.titleMedium)
        Caption(label(S.vis_restore_batch, saved.items.size))
        HavenButton(session::undoSelected, Modifier.fillMaxWidth()) { Text(label(S.vis_batch_undo)) }
        TextButton(session::dismiss, Modifier.fillMaxWidth()) { Text(label(S.vis_batch_done)) }
        return
    }
    if (group.items.size == 1) {
        Caption(label(S.vis_no_related))
        return
    }
    var selected by remember(group) { mutableStateOf(setOf(group.items.first())) }
    var choice by remember(group) { mutableStateOf<VisitorReview?>(null) }
    val target = choice
    val included = group.items.filter { it in selected }
    Caption(label(S.vis_batch_hint))
    for (row in if (target == null) group.items else included) {
        val checked = row in selected
        val modifier = if (target == null) Modifier.toggleable(checked, role = Role.Checkbox) {
            selected = if (it) selected + row else selected - row
        } else Modifier
        Row(modifier.fillMaxWidth().padding(vertical = Space.sm), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            if (target == null) Checkbox(checked, onCheckedChange = null)
            Image(requireNotNull(row.preview.crop).asImageBitmap(), label(S.vis_crop),
                Modifier.weight(1f).widthIn(max = HavenTokens.Hero.Disc).aspectRatio(1f).clip(MaterialTheme.shapes.medium))
            Column(Modifier.weight(2f)) {
                Text(group.anchor.camera, style = MaterialTheme.typography.titleSmall)
                Caption(localTime(row.time.asInstant()) + "\n" + row.preview.details.id.take(8))
            }
        }
    }
    Text(label(S.vis_selection, included.size, group.items.size - included.size),
        style = MaterialTheme.typography.titleMedium)
    if (target != null) {
        val person = target.person
        Text(if (person != null) label(S.vis_selected, person.name, person.accessText(), person.id.take(8))
            else label(S.vis_ignore_batch))
        HavenButton({ session.applySelected(included, target) }, Modifier.fillMaxWidth()) { Text(label(S.vis_save_batch)) }
        TextButton({ choice = null }, Modifier.fillMaxWidth()) { Text(label(S.vis_cancel)) }
    } else if (selected.isNotEmpty()) {
        HavenOutlinedButton({ choice = VisitorReview(ReviewAction.Dismiss) }, Modifier.fillMaxWidth()) {
            Text(label(S.vis_ignore_batch))
        }
        var query by remember { mutableStateOf("") }
        Search(query, S.vis_search) { query = it }
        session.people.filter { it.name.contains(query.trim(), ignoreCase = true) }.forEach { person ->
            Link(person.name, Icons.Rounded.AccountCircle, label(S.vis_identity, person.accessText(), person.id.take(8))) {
                choice = VisitorReview(ReviewAction.Label, person)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CleanupPreview(session: VisitorSession, counts: CleanupCounts) {
    val all = counts.scope == "all_unknowns"
    Caption(label(S.vis_cleanup_hint))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        (listOf(null) + session.timeline?.cameras.orEmpty()).forEach { camera ->
            FilterChip(counts.camera == camera, { session.previewCleanup(camera, all) },
                label = { Text(camera ?: label(S.vis_all_cameras)) })
        }
    }
    FilterChip(!all, { session.previewCleanup(counts.camera, false) }, label = { Text(label(S.vis_ignored_only)) })
    FilterChip(all, { session.previewCleanup(counts.camera, true) }, label = { Text(label(S.vis_unlinked)) })
    Text(label(S.vis_cleanup_counts, counts.events, counts.ignored, counts.no_face, counts.snapshots),
        style = MaterialTheme.typography.bodyLarge)
}
