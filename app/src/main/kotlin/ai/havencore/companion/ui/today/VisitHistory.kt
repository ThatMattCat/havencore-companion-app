package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.DashboardIcons
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal enum class ReportStage(val title: Int, val description: Int) {
    Preliminary(S.visit_preliminary, S.visit_preliminary_info),
    Improved(S.visit_improved, S.visit_improved_info),
    Complete(S.visit_complete, S.visit_complete_info),
    Mixed(S.visit_mixed, S.visit_mixed_info),
    FirstPassOnly(S.visit_first_pass, S.visit_first_pass_info),
}

internal fun visitStage(value: String?) = when (value) {
    "preliminary" -> ReportStage.Preliminary
    "improved" -> ReportStage.Improved
    "complete" -> ReportStage.Complete
    "mixed" -> ReportStage.Mixed
    "first_pass_only" -> ReportStage.FirstPassOnly
    else -> null
}

@Composable
internal fun VisitHistory(session: VisitSession, open: (CameraAlert) -> Unit) {
    val error = session.failure
    val page = session.page
    val camera = session.camera
    val cameras = session.access?.visit_cameras.orEmpty()
    if (error != null) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            ErrorState(label(S.visit_title), label(error), session::refresh, Icons.Rounded.Lock, label(S.today_refresh))
        }
        return
    }
    session.health?.let {
        HealthPanel(session, it)
        return
    }
    val recap = session.recap
    if (recap != null) {
        WildlifeGallery(session, recap)
        VisitSheet(session)
        return
    }
    if (page == null || camera == null) return LoadingState()

    var choosing by remember(camera) { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.lg)) {
        if (session.alertsUnavailable) item {
            Banner(BannerSeverity.Info, label(S.camera_alert_offline), Modifier.padding(bottom = Space.md))
        }
        if (session.alerts.isNotEmpty()) {
            item { SectionTitle(S.camera_alert_recent) }
            items(session.alerts) { alert ->
                Link(label(alert.title()), Icons.Rounded.Notifications,
                    "${alert.camera} · ${alert.description()} · ${timestamp(alert.observed_at)}") { open(alert) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            item { SectionTitle(S.visit_tab, Modifier.padding(top = Space.lg, bottom = Space.sm)) }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                if (cameras.size > 1) {
                    HavenTonalButton({ choosing = true }, Modifier.weight(1f).heightIn(min = Layout.TouchTarget)) {
                        Icon(Icons.Rounded.Videocam, null)
                        Text(camera, Modifier.weight(1f).padding(horizontal = Space.sm))
                        Icon(Icons.Rounded.ExpandMore, label(S.visit_choose))
                    }
                } else Text(camera, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                RefreshButton(false, session::refresh)
            }
            TextButton({ session.showRecap() }, Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)) {
                Icon(Icons.Rounded.Pets, null)
                Text(label(S.recap_title), Modifier.padding(start = Space.sm))
            }
            TextButton(session::showHealth, Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)) {
                Icon(Icons.Rounded.MonitorHeart, null)
                Text(label(S.ch_title), Modifier.padding(start = Space.sm))
            }
            if (session.hasNewer) TextButton(session::newer, Modifier.fillMaxWidth()) { Text(label(S.visit_newer)) }
        }
        if (page.items.isEmpty()) item { EmptyState(Icons.Rounded.Timeline, label(S.visit_empty)) }
        items(page.items, key = { it.visit_id }) { row ->
            val names = row.labels.map { label(visitLabel(it)) }
            val time = interval(row.started_at, row.last_at)
            val report = visitStage(row.report_stage)
            Link(names.joinToString(" · ").ifEmpty { label(S.visit_detail) }, visitIcon(row.labels.firstOrNull { it != "coverage" } ?: "coverage"),
                if (report == null) time else "${label(report.title)}\n$time") { session.open(row) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        if (page.next != null) item {
            HavenOutlinedButton(session::older, Modifier.fillMaxWidth().padding(top = Space.md)) {
                Text(label(S.visit_older))
            }
        }
    }

    if (choosing) DetailSheet({ choosing = false }) {
        Column {
            RoutineTitle(label(S.visit_choose)) { choosing = false }
            LazyColumn {
                items(cameras) { name ->
                    Link(name, if (name == camera) Icons.Rounded.Check else Icons.Rounded.Videocam) {
                        choosing = false
                        if (name != camera) session.select(name)
                    }
                }
            }
        }
    }
    VisitSheet(session)
}

@Composable
private fun VisitSheet(session: VisitSession) {
    val detail = session.detail
    if (session.opening || detail != null) DetailSheet(session::close) {
        Column {
            RoutineTitle(label(S.visit_detail), session::close)
            if (detail == null) Banner(BannerSeverity.Progress, label(S.vis_loading))
            else key(detail.camera, detail.visit_id) { Sequence(session, detail) }
        }
    }
}

internal fun CameraAlert.title() = when (outcome) {
    "priority" -> S.camera_alert_priority
    "digest" -> S.camera_alert_digest
    else -> S.camera_alert_title
}

@Composable
private fun CameraAlert.description() = if (outcome == "digest")
    pluralStringResource(ai.havencore.companion.R.plurals.camera_alert_count, count, count)
else label(visitLabel(label))

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VisitHeader(session: VisitSession, visit: VisitDetail) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(visit.camera, style = MaterialTheme.typography.titleMedium, color = colors.primary)
            Caption(interval(visit.started_at, visit.last_at))
        }
        IconButton({ session.refreshVisit() }, Modifier.size(Layout.TouchTarget), enabled = session.canRefreshVisit) {
            Icon(DashboardIcons.RefreshCw, label(S.visit_refresh), Modifier.size(Space.xl))
        }
    }
    val live = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
    visitStage(visit.report_stage)?.let { report ->
        val tracks = remember(visit) {
            visit.observations.filter { it.kind == "object" }.distinctBy { it.member_id }.size
        }
        Column(live.padding(vertical = Space.sm), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm),
                verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                StatusPill(label(report.title), colors.primaryContainer, colors.onPrimaryContainer)
                Text(pluralStringResource(ai.havencore.companion.R.plurals.visit_tracks, tracks, tracks),
                    Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.labelMedium)
            }
            Text(label(report.description), style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (session.refreshing) Banner(BannerSeverity.Progress, label(S.visit_refreshing), live)
}

@Composable
internal fun Sequence(session: VisitSession, visit: VisitDetail) {
    // Keep member numbers local to this visit. A route does not carry identity.
    val numbers = remember(visit) {
        val counts = mutableMapOf<String, Int>()
        val result = mutableMapOf<String, Int>()
        for (row in visit.observations) result.getOrPut(row.member_id) {
            val next = counts.getOrDefault(row.label, 0) + 1
            counts[row.label] = next
            next
        }
        result
    }
    val rows = remember(visit) { visit.observations.associateBy { it.id } }
    val members = remember(visit) { visit.observations.associateBy { it.member_id } }
    @Composable fun caption(item: VisitEvidence): String {
        val member = members.getValue(item.member_id)
        val subject = label(S.visit_member, label(visitLabel(member.label)), numbers.getValue(item.member_id))
        val time = if (item.clip) interval(item.start_at!!, item.end_at!!)
            else timestamp(rows.getValue(item.observation_id!!).observed_at)
        return "$subject · $time"
    }
    val scroll = remember { LazyListState() }
    val selected = session.selection
    val recordingOpen = session.recordingOpen
    LaunchedEffect(selected, session.mediaError, recordingOpen) {
        if (recordingOpen) scroll.scrollToItem(1)
        if (selected != null || session.mediaError != null) scroll.scrollToItem(0)
    }
    val unavailable = session.unavailable
    val evidence = visit.evidence.filterNot { it.expired || it.evidence_id in unavailable }
    val reviews = remember(visit, evidence, session.access) {
        reviewLabels(visit, evidence, session.access?.review == true)
    }
    // Only an active, authorized inbox entry for this visit supplies a recorded outcome.
    val alert = (session.currentAlert?.let { listOf(it) } ?: session.alerts).firstOrNull {
        it.camera == visit.camera && it.visit_id == visit.visit_id && it.current(Instant.now())
    }
    LazyColumn(state = scroll, verticalArrangement = Arrangement.spacedBy(Space.md)) {
        item {
            VisitHeader(session, visit)
            if (selected == null && !recordingOpen) {
                val gap = visit.observations.lastOrNull { it.kind == "gap" }
                if (gap != null) {
                    Text(label(S.visit_gap_summary, timestamp(gap.observed_at)), color = MaterialTheme.colorScheme.error)
                    visit.observations.lastOrNull { it.kind != "gap" }
                        ?.let { Caption(label(S.visit_last, label(visitLabel(it.label)), timestamp(it.observed_at))) }
                }
                if (alert == null) Caption(label(S.visit_alert_unknown))
                else {
                    val outcome = when (alert.outcome) {
                        "priority" -> S.rules_priority
                        "digest" -> S.rules_digest
                        else -> S.rules_notify
                    }
                    Caption(label(S.visit_alert_record, label(outcome), timestamp(alert.observed_at)))
                    Caption(alert.description())
                    Caption(label(if (alert.posted) S.visit_alert_posted else S.visit_alert_unconfirmed))
                }
            }
        }
        if (visit.recording != null && selected == null) item(key = "recording") {
            RecordingPanel(session, visit, numbers)
        }
        if (selected != null) item {
            EvidenceViewer(session, selected, caption(selected), visit, numbers)
        }
        if (session.reviewSaved) item {
            Banner(BannerSeverity.Info, label(S.visit_review_saved),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        session.mediaError?.let { issue ->
            item {
                Banner(BannerSeverity.Info, label(issue), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    Icons.Rounded.HideImage)
            }
        }
        if (selected == null && !recordingOpen && visit.path_version != null) item(key = "paths") {
            ObjectPaths(session, visit, numbers)
        }
        item {
            SectionTitle(S.visit_evidence)
            if (evidence.isEmpty() && visit.recording == null) Caption(label(S.visit_no_media))
            if ("person" in visit.labels) {
                val reason = when {
                    session.access?.review != true -> S.visit_review_read_only
                    reviews.isEmpty() -> S.visit_review_none
                    S.visit_review_offered in reviews.values -> S.visit_review_offered
                    else -> reviews.values.distinct().singleOrNull() ?: S.visit_review_multiple
                }
                Caption(label(reason))
            }
        }
        items(evidence, key = { "media:${it.evidence_id}" }) { item ->
            Link(label(item.action()), if (item.clip) Icons.Rounded.PlayCircle else Icons.Rounded.Photo,
                caption(item)) { session.view(item) }
        }
        if (visit.links.isNotEmpty()) item { SectionTitle(S.visit_routes) }
        items(visit.links) { link ->
            Link(label(S.visit_route, link.peer(visit).camera, link.route_id), Icons.Rounded.Route,
                label(S.visit_trip, link.departure.camera, link.arrival.camera,
                    link.travel_ms / 1000.0, link.uncertainty_ms / 1000.0)) { session.follow(link) }
        }
        item {
            SectionTitle(S.visit_sequence)
            if (visit.observations.isEmpty()) Caption(label(S.visit_no_sequence))
        }
        items(visit.observations, key = { it.id }) { row ->
            Observation(row, numbers.getValue(row.member_id), reviews[row.id])
        }
    }
}

// Scores and thumbnails never authorize review. A match on this member can
// explain a missing offer, but never supplies a name for another sighting.
private fun reviewLabels(visit: VisitDetail, available: List<VisitEvidence>, canReview: Boolean): Map<String, Int> {
    val faces = visit.observations.filter { it.face != null }
    val matched = faces.filter { it.face?.outcome == "identified" }.map { it.member_id }.toSet()
    val crops = visit.evidence.filter { it.kind == "face" }.groupBy { it.observation_id }
    val current = available.filter { it.kind == "face" }.groupBy { it.observation_id }
    return faces.associate { row ->
        val face = checkNotNull(row.face)
        row.id to when {
            !canReview -> S.visit_review_read_only
            current[row.id].orEmpty().any { it.review != null } -> S.visit_review_offered
            face.reason == "dismissed" -> S.visit_review_dismissed
            face.outcome == "no_face" || face.reason == "below_quality_floor" -> S.visit_review_poor
            face.outcome == "unmatched" && row.member_id in matched -> S.visit_review_resolved
            row.id !in crops -> S.visit_review_missing
            row.id !in current -> S.visit_review_expired
            else -> S.visit_review_unavailable
        }
    }
}

private fun VisitEvidence.action() = if (review != null) S.visit_review else when (kind) {
    "clip" -> S.visit_play
    "thumbnail" -> S.visit_show_thumb
    else -> S.visit_show_face
}

@Composable
private fun EvidenceViewer(
    session: VisitSession, selected: VisitEvidence, caption: String, visit: VisitDetail, numbers: Map<String, Int>,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        when (val media = session.media) {
            null -> Banner(BannerSeverity.Progress, label(S.vis_loading))
            is VisitMedia.Still -> Image(media.bitmap.asImageBitmap(), label(selected.action()),
                Modifier.fillMaxWidth().heightIn(max = Layout.DetailHeight).clip(MaterialTheme.shapes.medium))
            is VisitMedia.Clip -> key(media) {
                VisitClip(media, dismiss = { if (session.media === media) session.closeMedia() }, controls = { seek ->
                    if (visit.path_version != null) ObjectPaths(session, visit, numbers, selected, seek)
                }) {
                    if (session.media === media) session.closeMedia(S.visit_unsupported)
                }
            }
        }
        val kind = when (selected.kind) {
            "clip" -> S.visit_clip_caption
            "thumbnail" -> S.visit_thumb_caption
            else -> S.visit_crop_caption
        }
        Caption(label(kind, caption))
        Caption(label(S.visit_expires, timestamp(selected.expires_at)))
        session.review?.let { before -> key(before) { ReviewVisit(session, before) } }
        HavenOutlinedButton({ session.closeMedia() }, Modifier.fillMaxWidth()) { Text(label(S.visit_hide)) }
    }
}

@Composable
private fun ReviewVisit(session: VisitSession, before: ReviewPreview) {
    val info = before.details
    val action = if (info.person_id == null) ReviewAction.Label else ReviewAction.Correct
    var choice by remember { mutableStateOf<VisitorReview?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val selected = choice
    val width = Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)
    Text(info.person_name ?: label(S.vis_unknown), style = MaterialTheme.typography.titleMedium)
    when {
        session.saving -> Banner(BannerSeverity.Progress, label(S.visit_review_saving))
        selected != null -> {
            val person = selected.person
            if (person != null) {
                Text(label(S.vis_selected, person.name, person.accessText(), person.id.take(8)))
                Caption(label(S.vis_label_only))
            } else Caption(label(S.visit_review_ignore))
            HavenButton({ session.saveReview(before, selected) }, width) {
                Text(label(if (person == null) S.visit_review_dismiss else S.vis_confirm))
            }
            TextButton({ choice = null }, width) { Text(label(S.vis_cancel)) }
        }
        choosing -> {
            Search(query, S.vis_search) { query = it }
            TextButton({ choosing = false }, width) { Text(label(S.vis_cancel)) }
            val matches = session.people.filter { it.id != info.person_id && it.name.contains(query.trim(), true) }
            if (matches.isEmpty()) Caption(label(S.home_none))
            matches.forEach { person ->
                Link(person.name, Icons.Rounded.AccountCircle, label(S.vis_identity, person.accessText(), person.id.take(8))) {
                    choosing = false
                    choice = VisitorReview(action, person)
                }
            }
        }
        else -> {
            HavenButton({ choosing = true }, width) {
                Text(label(if (info.person_id == null) S.vis_identify else S.vis_correct))
            }
            HavenOutlinedButton({ choice = VisitorReview(ReviewAction.Dismiss) }, width) {
                Text(label(if (info.person_id == null) S.vis_reject else S.vis_remove))
            }
        }
    }
}

@Composable
private fun Observation(row: VisitObservation, number: Int, review: Int?) {
    val colors = MaterialTheme.colorScheme
    val gap = row.kind == "gap"
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        AccentDisc(visitIcon(row.label), if (gap) colors.tertiaryContainer else colors.secondaryContainer,
            if (gap) colors.onTertiaryContainer else colors.onSecondaryContainer)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            val name = label(visitLabel(row.label))
            val subject = label(S.visit_member, name, number)
            Text(when (row.kind) {
                "gap" -> label(S.visit_gap)
                "sound" -> label(S.visit_sound, name)
                "ha" -> label(S.visit_sensor, name)
                else -> subject
            }, style = MaterialTheme.typography.titleMedium)
            Caption(timestamp(row.observed_at))
            if (gap) Caption(label(S.visit_gap_detail))
            if (row.validity == "late") Caption(label(S.visit_late))
            when (row.ha_state) {
                "ring" -> Caption(label(S.visit_ring))
                "on" -> Caption(label(S.visit_on))
                "off" -> Caption(label(S.visit_off))
            }
            row.score?.let { Caption(label(S.visit_score, it)) }
            row.face?.let { FaceResult(it) }
            review?.let { Caption(label(it)) }
            row.spatial.forEach { fact ->
                val action = when (fact.kind) {
                    "entry" -> S.visit_enter
                    "exit" -> S.visit_exit
                    "dwell" -> S.visit_dwell
                    "stop" -> S.visit_stop
                    "crossing" -> S.visit_cross
                    else -> return@forEach
                }
                val direction = when (fact.direction) {
                    "negative_to_positive" -> label(S.visit_positive)
                    "positive_to_negative" -> label(S.visit_negative)
                    else -> null
                }
                Caption(listOfNotNull(label(action), fact.zone ?: fact.line, direction,
                    fact.duration_ms?.let { label(S.visit_duration, it / 1000.0) }).joinToString(" · "))
            }
        }
    }
}

@Composable
private fun FaceResult(face: VisitFace) {
    val status = when (face.outcome) {
        "identified" -> S.visit_identified
        "unmatched" -> S.vis_unknown
        "no_face" -> S.vis_no_usable_face
        else -> S.vis_unclear
    }
    val reason = when (face.reason) {
        "owner_label" -> S.vis_confirmed
        "dismissed" -> S.vis_rejected
        "identity_removed" -> S.visit_removed
        "conflicting_views" -> S.visit_conflict
        "ambiguous_identity" -> S.visit_ambiguous
        "below_quality_floor" -> S.vis_low_quality
        "not_detected" -> S.vis_no_face
        "small_crop", "small_eye_distance" -> S.ch_small
        "low_sharpness" -> S.path_blur
        "low_feature_contrast" -> S.path_contrast
        "underexposed", "clipped_shadows" -> S.path_dark
        "overexposed", "clipped_highlights" -> S.path_glare
        "clipped_crop" -> S.path_cut
        "pose_unavailable", "large_pose_angle", "asymmetric_pose" -> S.path_angle
        "low_detector_confidence" -> S.path_weak
        "ambiguous_subject" -> S.path_multiple
        "gallery_changed" -> S.path_gallery
        null -> when (face.outcome) {
            "identified" -> S.path_match
            "unmatched" -> S.path_no_match
            else -> null
        }
        else -> null
    }
    Text(listOfNotNull(label(status), reason?.let { label(it) },
        face.person_id?.let { label(S.visit_profile, it.take(8)) }).joinToString(" · "))
    val scores = listOfNotNull(face.quality?.let { label(S.visit_quality, it) },
        face.similarity?.let { label(S.visit_similarity, it) })
    if (scores.isNotEmpty()) Caption(scores.joinToString(" · "))
}

internal fun timestamp(iso: String) = cameraTimestamp(Instant.parse(iso), FormatStyle.MEDIUM)

@Composable
internal fun faceTime(iso: String) = iso.asInstant()?.let { cameraTimestamp(it, FormatStyle.SHORT) }
    ?: label(S.today_time_unknown)

internal fun cameraTimestamp(instant: Instant, style: FormatStyle): String {
    val local = instant.atZone(ZoneId.systemDefault())
    // Keep a day period with the clock and preserve localized date order.
    val time = DateTimeFormatter.ofLocalizedTime(style).format(local)
    return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, style).format(local)
        .replace(time, time.replace(' ', '\u00a0'))
}

@Composable
internal fun interval(from: String, to: String): String {
    val ms = Duration.between(Instant.parse(from), Instant.parse(to)).toMillis()
    val span = when {
        ms == 0L -> label(S.visit_instant)
        ms < 60_000 -> label(S.visit_duration, ms / 1000.0)
        else -> label(S.visit_minutes, ms / 60_000, ms / 1000 % 60)
    }
    return timestamp(from) + " · " + span
}

private fun visitIcon(value: String?) = when (value) {
    "coverage" -> Icons.Rounded.WarningAmber
    "animal" -> Icons.Rounded.Pets
    "vehicle" -> Icons.Rounded.DirectionsCar
    "person" -> Icons.Rounded.Person
    "package" -> Icons.Rounded.Inventory2
    "motion", "contact", "doorbell" -> Icons.Rounded.Sensors
    else -> Icons.Rounded.GraphicEq
}

internal fun visitLabel(value: String) = when (value) {
    "person" -> S.visit_person
    "vehicle" -> S.visit_vehicle
    "animal" -> S.visit_animal
    "package" -> S.visit_package
    "doorbell" -> S.visit_doorbell
    "motion" -> S.visit_motion
    "contact" -> S.visit_contact
    "coverage" -> S.visit_gap
    "knock" -> S.visit_knock
    "bark" -> S.visit_bark
    "impact" -> S.visit_impact
    "alarm" -> S.visit_alarm
    "horn" -> S.visit_horn
    "glass_break" -> S.visit_glass
    "loud_change" -> S.visit_loud
    else -> S.visit_detail
}
