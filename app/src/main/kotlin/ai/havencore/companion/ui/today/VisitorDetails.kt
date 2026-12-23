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
            val review = session.preview
            val title = when (panel) {
                VisitorPanel.Snapshot -> camera?.name.orEmpty()
                VisitorPanel.Profile -> person?.name ?: label(S.vis_people)
                VisitorPanel.Gallery -> label(S.gallery_title)
                VisitorPanel.Reference -> label(S.gallery_review)
                VisitorPanel.Event -> event?.activityTitle() ?: label(S.vis_events)
                VisitorPanel.Related -> label(S.vis_related)
                VisitorPanel.Cleanup -> label(S.vis_cleanup)
                VisitorPanel.Filters -> label(S.vis_filters)
                VisitorPanel.Review -> label(S.vis_review)
                VisitorPanel.Choose -> label(if (event?.namedMatch == true) S.vis_correct else S.vis_identify)
                VisitorPanel.Confirm -> when {
                    choice?.action == ReviewAction.AddReference -> label(S.vis_learn_title, review?.details?.person_name.orEmpty())
                    choice?.action == ReviewAction.Undo -> label(S.vis_undo_title)
                    choice?.name != null -> label(S.vis_create, choice.name)
                    choice?.person != null -> label(S.vis_target, choice.person.name)
                    else -> label(S.vis_ignore_title)
                }
            }
            RoutineTitle(title, session::dismiss)
            if (session.loading) Banner(BannerSeverity.Progress, label(S.vis_loading))
            session.failure?.let { issue ->
                Warning(label(issue)) {
                    when {
                        panel == VisitorPanel.Gallery || panel == VisitorPanel.Reference -> session.coverage()
                        panel in listOf(VisitorPanel.Review, VisitorPanel.Related, VisitorPanel.Cleanup) -> session.refresh()
                        panel == VisitorPanel.Choose -> session.identify()
                        camera != null -> session.view(camera)
                        event != null -> session.inspect(event)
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
            if (panel == VisitorPanel.Related || panel == VisitorPanel.Cleanup) {
                if (panel == VisitorPanel.Related) session.related?.let { RelatedReview(session, it) }
                else session.cleanup?.let { CleanupPreview(session, it) }
                return@Column
            }
            if (panel == VisitorPanel.Filters) {
                EventFilters(session)
                return@Column
            }
            if (event != null) {
                Caption(event.camera + " · " + faceTime(event.captured_at))
            }
            if (review != null && panel != VisitorPanel.Choose) SelectedFace(review)
            else if (review == null) PrivateImage(session)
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
                VisitorPanel.Event -> if (event != null) DetectionInfo(session, event)
                VisitorPanel.Choose -> if (!session.loading && session.failure == null) ChoosePerson(session)
                VisitorPanel.Review -> if (review != null) ReviewActions(session, review.details)
                VisitorPanel.Confirm -> if (choice != null && review != null) ConfirmReview(session, review.details, choice)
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
    Caption(label(S.vis_source))
    StatusPill(label(event.statusTitle(session)), colors.secondaryContainer, colors.onSecondaryContainer)
    if (session.photoUnavailable(event)) Caption(label(S.vis_photo_missing))
    else if (!session.loading && !session.canReview) {
        Caption(label(if (session.timeline?.can_review == true) S.vis_not_offered else S.vis_read_only))
    }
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
    }
    if (session.canReview && !session.loading) {
        HavenButton(session::reviewFace, actionWidth) {
            Icon(Icons.Rounded.PersonSearch, null)
            Spacer(Modifier.width(Space.sm))
            Text(label(if (event.review_state == "rejected" || session.photoUnavailable(event))
                S.vis_check_undo else S.vis_review))
        }
        if (event.group_revision != null) {
            HavenOutlinedButton(session::suggestions, actionWidth) { Text(label(S.vis_related)) }
        }
    }
}

@Composable
private fun SelectedFace(review: ReviewPreview) {
    val info = review.details
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        review.crop?.let {
            Image(it.asImageBitmap(), label(S.vis_crop), Modifier.size(HavenTokens.Hero.Disc)
                .clip(MaterialTheme.shapes.large).background(colors.surfaceVariant))
        } ?: Caption(label(S.vis_no_crop))
        StatusPill(label(reviewTitle(info.review_state)), colors.secondaryContainer, colors.onSecondaryContainer)
        info.person_name?.let {
            Text(label(S.vis_current, it), style = MaterialTheme.typography.titleMedium)
            Caption(label(S.vis_profile_id, info.person_id!!.take(8)))
        }
        if (info.embedding_contributed) Caption(label(S.vis_contributed))
    }
}

@Composable
private fun ReviewActions(session: VisitorSession, info: ReviewDetails) {
    val actions = info.actions
    if (ReviewAction.Label in actions || ReviewAction.Correct in actions) {
        Caption(label(S.vis_label_only))
        HavenButton(session::identify, actionWidth) {
            Text(label(if (ReviewAction.Correct in actions) S.vis_correct else S.vis_identify))
        }
    }
    if (ReviewAction.Dismiss in actions) {
        HavenOutlinedButton({ session.confirm(VisitorReview(ReviewAction.Dismiss)) }, actionWidth) {
            Text(label(if (info.person_id != null) S.vis_remove else S.vis_reject))
        }
    }
    if (ReviewAction.AddReference in actions) {
        HorizontalDivider()
        Caption(label(S.vis_learn_detail, info.person_name!!))
        HavenOutlinedButton({ session.confirm(VisitorReview(ReviewAction.AddReference)) }, actionWidth) {
            Text(label(S.vis_learn))
        }
    }
    if (ReviewAction.Undo in actions) {
        TextButton({ session.confirm(VisitorReview(ReviewAction.Undo)) }, actionWidth) { Text(label(S.vis_undo)) }
    }
}

@Composable
private fun ConfirmReview(session: VisitorSession, info: ReviewDetails, choice: VisitorReview) {
    choice.person?.let {
        Caption(label(S.vis_selected, it.name, it.accessText(), it.id.take(8)))
    }
    val learn = choice.action == ReviewAction.AddReference
    val explanation = when (choice.action) {
        ReviewAction.AddReference -> label(S.vis_learn_detail, info.person_name!!)
        ReviewAction.Dismiss -> label(S.vis_ignore_detail)
        ReviewAction.Label, ReviewAction.Correct -> label(S.vis_label_only)
        ReviewAction.Undo -> {
            val previous = requireNotNull(info.undo)
            val action = label(when (previous.action) {
                ReviewAction.Label -> S.vis_saved_label
                ReviewAction.Correct -> S.vis_saved_correction
                ReviewAction.Dismiss -> S.vis_saved_dismiss
                ReviewAction.AddReference -> S.vis_saved_reference
                ReviewAction.Undo -> error("Invalid previous action")
            })
            val target = previous.person_name?.let { "$it · " + label(S.vis_profile_id, previous.person_id!!.take(8)) }
                ?: label(S.vis_no_name)
            label(S.vis_restore, action, target, label(reviewTitle(previous.review_state)))
        }
    }
    Banner(if (learn || info.embedding_contributed) BannerSeverity.Warning else BannerSeverity.Info,
        if (info.embedding_contributed) explanation + " " + label(S.vis_retract) else explanation)
    HavenButton(session::submit, actionWidth) {
        Text(label(when (choice.action) {
            ReviewAction.Dismiss -> S.vis_reject
            ReviewAction.AddReference -> S.vis_learn
            ReviewAction.Undo -> S.vis_apply_undo
            else -> S.vis_confirm
        }))
    }
    TextButton(session::cancel, actionWidth) { Text(label(S.vis_cancel)) }
}

@Composable
private fun Profile(session: VisitorSession, person: Person) {
    val colors = MaterialTheme.colorScheme
    StatusPill(person.accessText(), colors.primaryContainer, colors.onPrimaryContainer)
    Caption(person.lastSeen())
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

@Composable
private fun ChoosePerson(session: VisitorSession) {
    val action = if (session.event?.namedMatch == true) ReviewAction.Correct else ReviewAction.Label
    var new by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    if (new) {
        val duplicate = session.people.any { it.name.equals(input.trim(), true) }
        OutlinedTextField(input, { if (it.length <= 200) input = it }, Modifier.fillMaxWidth(),
            label = { Text(label(S.vis_name)) }, singleLine = true, isError = duplicate)
        if (duplicate) Caption(label(S.vis_same_name), MaterialTheme.colorScheme.error)
        HavenButton({ session.confirm(VisitorReview(action, name = input.trim())) }, actionWidth,
            enabled = input.isNotBlank() && input.length <= 200 && input.none(Char::isISOControl) && !duplicate) {
            Text(label(S.vis_next))
        }
        TextButton({ new = false }, actionWidth) { Text(label(S.vis_existing)) }
    } else {
        Search(input, S.vis_search) { input = it }
        HavenTonalButton({ new = true }, actionWidth) { Text(label(S.vis_new)) }
        val matches = session.people.filter { it.id != session.event?.person_id && it.name.contains(input.trim(), true) }
        if (matches.isEmpty()) Caption(label(S.home_none))
        matches.forEach { person ->
            Link(person.name, Icons.Rounded.AccountCircle,
                label(S.vis_identity, person.accessText(), person.id.take(8))) {
                session.confirm(VisitorReview(action, person = person))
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
    HavenButton({ session.refresh(query) }, actionWidth) { Text(label(S.vis_apply)) }
}
