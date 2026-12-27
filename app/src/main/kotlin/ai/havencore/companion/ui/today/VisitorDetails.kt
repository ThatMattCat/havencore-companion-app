package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource as label
import kotlinx.coroutines.delay

private val actionWidth = Modifier.fillMaxWidth().heightIn(min = HavenTokens.Layout.TouchTarget)

@Composable
internal fun VisitorDetail(session: VisitorSession, panel: VisitorPanel) {
    key(panel, session.saving, session.photo?.id) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.md)) {
            if (session.saving) {
                Banner(BannerSeverity.Progress, label(S.vis_saving))
                return@Column
            }
            val camera = session.camera
            val person = session.profile
            val title = when (panel) {
                VisitorPanel.Snapshot -> camera?.name.orEmpty()
                VisitorPanel.Profile -> person?.name ?: label(S.vis_people)
                VisitorPanel.Gallery -> label(S.gallery_title)
                VisitorPanel.Reference -> label(S.gallery_review)
            }
            RoutineTitle(title, session::close)
            if (session.loading) Banner(BannerSeverity.Progress, label(S.vis_loading))
            session.failure?.let { issue ->
                Warning(label(issue)) {
                    when {
                        panel == VisitorPanel.Gallery || panel == VisitorPanel.Reference -> session.coverage()
                        camera != null -> session.view(camera)
                        person != null && session.photo != null -> session.select(session.photo!!)
                        else -> session.refresh()
                    }
                }
            }
            if (panel == VisitorPanel.Gallery || panel == VisitorPanel.Reference) {
                if (person != null && session.failure == null) {
                    if (panel == VisitorPanel.Gallery) session.gallery?.let { Coverage(session, person, it) }
                    else Reference(session, person)
                }
                return@Column
            }
            PrivateImage(session)
            when (panel) {
                VisitorPanel.Snapshot -> if (camera != null && session.frame != null) {
                    var seconds by remember(session.fetched) { mutableLongStateOf(0L) }
                    LaunchedEffect(session.fetched) {
                        while (true) {
                            seconds = (SystemClock.elapsedRealtime() - session.fetched) / 1000
                            delay(1000)
                        }
                    }
                    Text(if (seconds < 5) label(S.vis_now) else label(S.vis_fetched, seconds),
                        style = MaterialTheme.typography.titleMedium)
                    Caption(label(S.vis_age_unknown))
                    HavenButton({ session.view(camera) }, actionWidth) { Text(label(S.vis_refresh)) }
                }
                VisitorPanel.Profile -> if (person != null) Profile(session, person)
                else -> Unit
            }
        }
    }
}

@Composable
private fun PrivateImage(session: VisitorSession) {
    val frame = session.frame ?: return
    var zoom by remember(frame) { mutableStateOf(false) }
    val title = label(if (session.camera != null) S.vis_still else S.vis_reference)
    BoxWithConstraints(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
        .background(MaterialTheme.colorScheme.surfaceVariant)) {
        val width = if (zoom) maxWidth * 2 else maxWidth
        val action = label(if (zoom) S.vis_fit else S.vis_zoom)
        Box(Modifier.horizontalScroll(rememberScrollState(), enabled = zoom)) {
            Image(frame.asImageBitmap(), title, Modifier.width(width).aspectRatio(frame.width.toFloat() / frame.height)
                .clickable(onClickLabel = action) { zoom = !zoom })
        }
        FilledTonalIconButton({ zoom = !zoom }, Modifier.align(Alignment.BottomEnd)) {
            Icon(if (zoom) Icons.Rounded.ZoomOut else Icons.Rounded.ZoomIn, action)
        }
    }
}

@Composable
private fun Profile(session: VisitorSession, person: Person) {
    val colors = MaterialTheme.colorScheme
    StatusPill(person.accessText(), colors.primaryContainer, colors.onPrimaryContainer)
    Caption(label(S.vis_profile_since, localTime(person.created_at.asInstant())))
    person.notes?.takeIf { it.isNotBlank() }?.let { Text(it) }
    HavenTonalButton(session::coverage, actionWidth) {
        Icon(Icons.Rounded.PersonSearch, null)
        Spacer(Modifier.width(Space.sm))
        Text(label(S.gallery_title))
    }
    SectionTitle(S.vis_gallery)
    if (person.images.isEmpty()) Caption(label(S.vis_reference_count, 0))
    person.images.forEach { photo ->
        val source = when (photo.source) {
            "upload" -> S.vis_upload
            "guided" -> S.gallery_guided
            "agent_enroll" -> S.vis_camera
            "detection_auto" -> S.gallery_automatic
            "detection_confirmed" -> S.gallery_approved
            else -> S.vis_reference
        }
        val selected = photo == session.photo
        Link(listOfNotNull(if (photo.is_primary) label(S.vis_primary) else null, label(source)).joinToString(" · "),
            if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.Image,
            listOfNotNull(localTime(photo.created_at.asInstant()), photo.quality_score?.let {
                label(S.vis_quality, it)
            }).joinToString("\n")) { session.select(photo) }
    }
}
