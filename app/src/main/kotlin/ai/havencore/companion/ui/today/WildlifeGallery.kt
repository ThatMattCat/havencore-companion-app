package ai.havencore.companion.ui.today

import ai.havencore.companion.R.plurals
import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource as label

@Composable
internal fun WildlifeGallery(session: VisitSession, recap: VisitRecap) {
    BackHandler(enabled = session.detail == null && !session.opening) {
        if (session.frame != null) session.hidePreview() else session.timeline()
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(Space.md),
        contentPadding = PaddingValues(bottom = Space.lg),
    ) {
        item {
            TextButton(session::timeline, Modifier.heightIn(min = Layout.TouchTarget)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, null)
                Text(label(S.recap_history), Modifier.padding(start = Space.sm))
            }
            SectionTitle(S.recap_title)
            Text(recap.camera, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Caption(label(S.recap_range, timestamp(recap.since), timestamp(recap.until)))
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                if (recap.partial) Banner(BannerSeverity.Info, label(S.recap_partial))
                Text(pluralStringResource(plurals.recap_visits, recap.visits, recap.visits),
                    style = MaterialTheme.typography.titleMedium)
                if (recap.by_label.isNotEmpty()) {
                    val counts = recap.by_label.map { (kind, count) -> label(S.recap_count, label(visitLabel(kind)), count) }
                    Caption(counts.joinToString("   /   "))
                }
                if (recap.gaps > 0) Banner(BannerSeverity.Info, label(S.recap_gaps, recap.gaps))
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    HavenOutlinedButton({ session.showRecap(recap.since) }, Modifier.weight(1f).heightIn(min = Layout.TouchTarget)) {
                        Text(label(S.recap_earlier))
                    }
                    HavenTonalButton({ session.showRecap() }, Modifier.weight(1f).heightIn(min = Layout.TouchTarget)) {
                        Text(label(S.recap_latest))
                    }
                }
            }
        }
        item {
            SectionTitle(S.recap_wildlife)
            if (recap.encounters.isEmpty()) EmptyState(Icons.Rounded.Pets, label(S.recap_empty))
            else {
                val size = recap.encounters.size
                Caption(pluralStringResource(plurals.recap_encounters, size, size))
                Caption(label(S.recap_grouped))
            }
        }
        for (encounter in recap.encounters) {
            item {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.padding(top = Space.md), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                    AccentDisc(Icons.Rounded.Pets, MaterialTheme.colorScheme.secondaryContainer,
                        MaterialTheme.colorScheme.onSecondaryContainer)
                    Column(Modifier.weight(1f)) {
                        Text(when (encounter.assessment) {
                            "possible" -> label(S.recap_possible, encounter.species.orEmpty())
                            "sensor_only" -> label(S.recap_sensor)
                            "conflicting" -> label(S.recap_conflict)
                            else -> label(S.recap_weak)
                        }, style = MaterialTheme.typography.titleMedium)
                        Caption(interval(encounter.started_at, encounter.last_at))
                        Caption(pluralStringResource(plurals.recap_sightings, encounter.sightings, encounter.sightings))
                    }
                }
                encounter.preview?.let { Preview(session, it) }
            }
            items(encounter.sources) { source ->
                TextButton({ session.open(source) }, Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)) {
                    Text(label(S.recap_source, timestamp(source.observed_at)))
                }
            }
        }
    }
}

@Composable
private fun Preview(session: VisitSession, frame: WildlifeFrame) {
    val full = Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)
    Column(Modifier.padding(top = Space.sm), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        if (session.frame != frame) {
            HavenOutlinedButton({ session.preview(frame) }, full) { Text(label(S.recap_preview)) }
        } else {
            val image = session.image
            when {
                session.frameUnavailable -> Banner(BannerSeverity.Info, label(S.visit_media_missing))
                image == null -> Banner(BannerSeverity.Progress, label(S.vis_loading))
                else -> {
                    Image(image.bitmap.asImageBitmap(), label(S.recap_image, timestamp(frame.observed_at)),
                        Modifier.fillMaxWidth().heightIn(max = Layout.DetailHeight).clip(MaterialTheme.shapes.medium))
                    Caption(label(S.visit_expires, timestamp(image.expires.toString())))
                }
            }
            HavenOutlinedButton(session::hidePreview, full) { Text(label(S.visit_hide)) }
        }
    }
}
