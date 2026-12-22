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
            val event = session.event
            val person = session.profile
            val choice = session.choice
            val title = when (panel) {
                VisitorPanel.Snapshot -> camera?.name.orEmpty()
                VisitorPanel.Profile -> person?.name ?: label(S.vis_people)
                VisitorPanel.Event -> event?.activityTitle() ?: label(S.vis_events)
                VisitorPanel.Filters -> label(S.vis_filters)
                VisitorPanel.Choose -> label(S.vis_identify)
                VisitorPanel.Confirm -> when {
                    choice?.name != null -> label(S.vis_create, choice.name)
                    choice?.person_id != null -> label(S.vis_target,
                        session.people.first { it.id == choice.person_id }.name)
                    else -> label(S.vis_ignore_title)
                }
            }
            RoutineTitle(title, session::close)
            if (session.loading) Banner(BannerSeverity.Progress, label(S.vis_loading))
            session.failure?.let { issue ->
                Warning(label(issue)) {
                    when {
                        panel == VisitorPanel.Choose -> session.identify()
                        camera != null -> session.view(camera)
                        event != null -> session.inspect(event)
                        person != null && session.photo != null -> session.select(session.photo!!)
                        else -> session.refresh()
                    }
                }
            }
            if (panel == VisitorPanel.Filters) {
                EventFilters(session)
                return@Column
            }
            if (event != null) {
                Caption(event.camera + " · " + localTime(event.captured_at.asInstant()))
            }
            if (panel != VisitorPanel.Choose) PrivateImage(session)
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
                    Button({ session.view(camera) }, actionWidth) { Text(label(S.vis_refresh)) }
                }
                VisitorPanel.Profile -> if (person != null) Profile(session, person)
                VisitorPanel.Event -> if (event != null) DetectionInfo(session, event)
                VisitorPanel.Choose -> if (!session.loading && session.failure == null) ChoosePerson(session)
                VisitorPanel.Confirm -> if (choice != null) {
                    val reject = choice.action == "reject"
                    choice.person_id?.let { id ->
                        val target = session.people.first { it.id == id }
                        Caption(label(S.vis_identity, target.accessText(), id.take(8)))
                    }
                    Banner(if (reject) BannerSeverity.Info else BannerSeverity.Warning,
                        label(if (reject) S.vis_ignore_detail else S.vis_warning))
                    Button(session::submit, actionWidth) { Text(label(if (reject) S.vis_reject else S.vis_confirm)) }
                    TextButton(session::cancel, actionWidth) { Text(label(S.vis_cancel)) }
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun PrivateImage(session: VisitorSession) {
    val frame = session.frame ?: return
    var zoom by remember(frame) { mutableStateOf(false) }
    val title = label(when {
        session.camera != null -> S.vis_still
        session.event != null -> S.vis_saved
        else -> S.vis_reference
    })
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
private fun DetectionInfo(session: VisitorSession, event: Detection) {
    val colors = MaterialTheme.colorScheme
    StatusPill(label(event.statusTitle(session)), colors.secondaryContainer, colors.onSecondaryContainer)
    if (session.photoUnavailable(event)) Caption(label(S.vis_photo_missing))
    if (!event.noFace) {
        event.confidence?.let { Caption(label(S.vis_confidence, it)) }
        event.quality_score?.let { Caption(label(S.vis_quality, it)) }
        event.age?.let { Caption(label(S.vis_age, it)) }
        event.sex?.let { Caption(label(S.vis_sex, it)) }
    }
    if (event.person_id != null) {
        Link(event.person_name ?: label(S.vis_people), Icons.Rounded.AccountCircle, label(S.home_people)) {
            session.show(event.person_id)
        }
    } else if (session.canReview && !session.loading) {
        Button(session::identify, actionWidth) { Text(label(S.vis_identify)) }
        OutlinedButton({ session.confirm(VisitorReview("reject")) }, actionWidth) { Text(label(S.vis_reject)) }
    }
}

@Composable
private fun Profile(session: VisitorSession, person: Person) {
    val colors = MaterialTheme.colorScheme
    StatusPill(person.accessText(), colors.primaryContainer, colors.onPrimaryContainer)
    Caption(person.lastSeen())
    Caption(label(S.vis_profile_since, localTime(person.created_at.asInstant())))
    person.notes?.takeIf { it.isNotBlank() }?.let { Text(it) }
    SectionTitle(S.vis_gallery)
    if (person.images.isEmpty()) Caption(label(S.vis_reference_count, 0))
    person.images.forEach { photo ->
        val source = when (photo.source) {
            "upload" -> S.vis_upload
            "agent_enroll" -> S.vis_camera
            "detection_auto", "detection_confirmed" -> S.vis_detected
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

@Composable
private fun ChoosePerson(session: VisitorSession) {
    var new by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    if (new) {
        val duplicate = session.people.any { it.name.equals(input.trim(), true) }
        OutlinedTextField(input, { if (it.length <= 200) input = it }, Modifier.fillMaxWidth(),
            label = { Text(label(S.vis_name)) }, singleLine = true, isError = duplicate)
        if (duplicate) Caption(label(S.vis_same_name), MaterialTheme.colorScheme.error)
        Button({ session.confirm(VisitorReview("confirm", name = input.trim())) }, actionWidth,
            enabled = input.isNotBlank() && !duplicate) {
            Text(label(S.vis_next))
        }
        TextButton({ new = false }, actionWidth) { Text(label(S.vis_existing)) }
    } else {
        Search(input, S.vis_search) { input = it }
        FilledTonalButton({ new = true }, actionWidth) { Text(label(S.vis_new)) }
        val matches = session.people.filter { it.name.contains(input.trim(), true) }
        if (matches.isEmpty()) Caption(label(S.home_none))
        matches.forEach { person ->
            Link(person.name, Icons.Rounded.AccountCircle,
                label(S.vis_identity, person.accessText(), person.id.take(8))) {
                session.confirm(VisitorReview("confirm", person_id = person.id))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EventFilters(session: VisitorSession) {
    var query by remember { mutableStateOf(session.filters) }
    Text(label(S.vis_camera), style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        (listOf(null) + session.timeline?.cameras.orEmpty()).forEach { camera ->
            FilterChip(query.camera == camera, { query = query.copy(camera = camera) },
                label = { Text(camera ?: label(S.vis_all)) })
        }
    }
    Text(label(S.vis_review_state), style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        listOf(null, "auto", "confirmed", "rejected", "pending").forEach { state ->
            FilterChip(query.state == state, { query = query.copy(state = state) },
                label = { Text(label(reviewTitle(state))) })
        }
    }
    Text(label(S.vis_limit), style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        listOf(20, 50, 100, 200).forEach { limit ->
            FilterChip(query.limit == limit, { query = query.copy(limit = limit) },
                label = { Text(limit.toString()) })
        }
    }
    Button({ session.refresh(query) }, actionWidth) { Text(label(S.vis_apply)) }
}
