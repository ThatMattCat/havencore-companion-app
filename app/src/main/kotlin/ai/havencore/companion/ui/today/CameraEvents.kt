package ai.havencore.companion.ui.today

import ai.havencore.companion.HavenCoreApp
import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.EventRow
import ai.havencore.companion.pairing.EventVerdict
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.DashboardIcons
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import android.app.Activity
import android.app.KeyguardManager
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle
import java.util.Locale

/** The server sends UTC with an offset, which `Instant.parse` only accepts on newer Android. */
internal fun eventInstant(text: String?): Instant? = try {
    text?.let { OffsetDateTime.parse(it).toInstant() }
} catch (_: DateTimeParseException) {
    null
}

@Composable
internal fun eventTime(text: String?) = eventInstant(text)?.let { cameraTimestamp(it, FormatStyle.SHORT) }
    ?: label(S.today_time_unknown)

/** The clock in an event id. The dashboard names a neighbouring event the same way. */
internal fun eventClock(id: String) = "${id.substring(9, 11)}:${id.substring(11, 13)}:${id.substring(13, 15)}"

internal fun clipClock(millis: Long): String {
    val seconds = millis.coerceAtLeast(0) / 1000
    return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
}

@Composable
internal fun eventLength(millis: Long): String {
    val seconds = ((millis + 500) / 1000).toInt()
    return if (seconds < 60) label(S.evt_seconds, seconds) else label(S.evt_minutes, seconds / 60, seconds % 60)
}

internal fun eventWords(value: String) = value.replace('_', ' ')

internal fun stateNote(state: String): Int? = when (state) {
    "recording" -> S.evt_state_recording
    "recorded" -> S.evt_state_recorded
    "empty" -> S.evt_state_empty
    "fluent_only" -> S.evt_state_fluent_only
    "analysis_failed" -> S.evt_state_analysis_failed
    else -> null
}

internal fun tagWords(tag: String): Int? = when (tag) {
    "at_door" -> S.evt_tag_at_door
    "on_property" -> S.evt_tag_on_property
    "on_driveway" -> S.evt_tag_on_driveway
    "crossed_onto" -> S.evt_tag_crossed_onto
    "crossed_off" -> S.evt_tag_crossed_off
    "on_street" -> S.evt_tag_on_street
    "in_other" -> S.evt_tag_in_other
    else -> null
}

internal fun levelTitle(level: String?) = when (level) {
    "concern" -> S.evt_level_concern
    "notable" -> S.evt_level_notable
    "none" -> S.evt_level_none
    else -> S.evt_level_unknown
}

/** Recognised names first, then what the analysis confirmed, then why there is nothing to name. */
@Composable
internal fun seenTitle(names: List<String>, labels: Map<String, Int>, state: String): String = when {
    names.isNotEmpty() -> names.joinToString(", ")
    labels.isNotEmpty() -> labels.keys.sorted().joinToString(", ", transform = ::eventWords)
        .replaceFirstChar { it.uppercase() }
    else -> label(stateNote(state) ?: S.evt_nothing)
}

@Composable
internal fun VerdictPill(level: String?) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when (level) {
        "concern" -> colors.errorContainer to colors.onErrorContainer
        "notable" -> colors.tertiaryContainer to colors.onTertiaryContainer
        "none" -> colors.secondaryContainer to colors.onSecondaryContainer
        else -> colors.surfaceVariant to colors.onSurfaceVariant
    }
    StatusPill(label(levelTitle(level)), container, content)
}

/** Recorded events for a personal phone. The caller has already checked the pairing and
 * marked the window secure. */
@Composable
internal fun CameraEvents(origin: String, id: String, switch: (Destination) -> Unit) {
    val activity = LocalContext.current as Activity
    val app = (activity.application as HavenCoreApp).container
    val lock = activity.application.getSystemService(KeyguardManager::class.java)
    val scope = rememberCoroutineScope()
    val resume: EventResume = viewModel()
    val session = remember(origin, id) {
        EventSession(scope, origin, id, app.pairing, app.settings, lock, { clip, at, play, failure ->
            app.eventPlayers(activity.applicationContext, clip, at, play, failure)
        }, { name -> activity.getString(S.evt_probably, name) })
    }
    var visible by remember(session) { mutableStateOf(false) }
    LifecycleResumeEffect(session) {
        visible = !lock.isDeviceLocked && !lock.isKeyguardLocked
        if (visible) session.start(resume.filter, resume.marker)
        resume.filter = null
        resume.marker = null
        onPauseOrDispose {
            visible = false
            session.stop()
        }
    }
    DisposableEffect(session) {
        // Only a rotation reopens the event. Locking, leaving the app or the page closes it.
        fun keep() {
            val parked = session.parked
            if (activity.isChangingConfigurations && parked != null) {
                resume.filter = parked.first
                resume.marker = parked.second
            }
        }
        val lifecycle = (activity as LifecycleOwner).lifecycle
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_DESTROY) keep() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            keep()
        }
    }
    if (session.full) DisposableEffect(activity) {
        // Turning the screen rebuilds the activity. Keep the request until full screen ends.
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            if (!activity.isChangingConfigurations) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
    // The notification history replaces the list while it is open. It is asked for each time.
    var history by rememberSaveable { mutableStateOf(false) }
    val notices = remember(origin, id) {
        NoticeSession(scope, origin, id, app.pairing, app.settings, lock) { ids -> app.cameraNotices.seen(ids) }
    }
    val listed = history && visible && session.failure == null
    DisposableEffect(notices, listed) {
        if (listed) notices.start()
        onDispose { notices.stop() }
    }
    // A tapped notification waits until the phone is unlocked and the screen is showing.
    val link by app.noticeLink.collectAsStateWithLifecycle()
    LaunchedEffect(link, visible) {
        val wanted = link ?: return@LaunchedEffect
        if (!visible) return@LaunchedEffect
        app.noticeLink.value = null
        // A test has no event behind it. It is in the history.
        history = wanted.event == null
        if (wanted.event != null) session.inspect(wanted.event, linked = true)
    }
    if (!visible) return
    BackHandler(session.open != null) { session.dismiss() }
    BackHandler(history && session.open == null) {
        history = false
        session.acknowledge()
    }
    // Kept here so that closing an event returns to the same place in the list.
    val place = rememberLazyListState()
    Column {
        if (session.open == null) VisitorTabs(Destination.CameraEvents, switch)
        val error = session.failure
        when {
            error != null -> Column(Modifier.verticalScroll(rememberScrollState())) {
                ErrorState(label(S.home_events), label(error), { session.refresh() },
                    Icons.Rounded.Lock, label(S.today_refresh))
            }
            session.open != null -> EventDetail(session)
            history -> NoticeList(notices, session.notice, {
                history = false
                session.acknowledge()
            }, session::touch) { event -> session.inspect(event, linked = true) }
            !session.loaded -> LoadingState()
            else -> EventList(session, place) {
                session.acknowledge()
                history = true
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EventList(session: EventSession, place: LazyListState, notifications: () -> Unit) {
    PullToRefreshBox(session.loading, { session.refresh() }, Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), place, contentPadding = PaddingValues(bottom = Space.lg),
            verticalArrangement = Arrangement.spacedBy(Space.md)) {
            item(key = "head") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle(S.evt_heading, Modifier.weight(1f))
                    // What this phone was told about. The list keeps its room for events.
                    IconButton(onClick = notifications) {
                        Icon(DashboardIcons.Bell, label(S.note_entry), Modifier.size(Space.xl))
                    }
                    RefreshButton(session.loading) { session.refresh() }
                }
                Caption(label(S.evt_source))
                session.notice?.let { Banner(BannerSeverity.Warning, label(it), Modifier.padding(vertical = Space.sm)) }
                EventFilters(session)
            }
            if (session.rows.isEmpty() && !session.loading) item(key = "none") {
                EmptyState(Destination.CameraEvents.icon, label(S.evt_empty), label(S.evt_empty_hint))
            }
            items(session.rows, key = { it.id }) { row -> EventCard(session, row) }
            if (session.next != null) item(key = "more") {
                val failure = session.pageFailure
                if (failure != null) Warning(label(failure)) { session.more() }
                else {
                    // Reaching the end of the list asks for the next older page.
                    LaunchedEffect(session.next) { session.more() }
                    Banner(BannerSeverity.Progress, label(S.evt_older))
                }
            } else if (session.truncated) item(key = "truncated") { Caption(label(S.evt_truncated)) }
        }
    }
}

@Composable
private fun EventFilters(session: EventSession) {
    val filter = session.filter
    val allCameras = label(S.evt_all_cameras)
    val levels = listOf(null, "concern", "notable", "none", "unknown").map {
        it to label(if (it == null) S.evt_any_level else levelTitle(it))
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
        Choice(listOf(null to allCameras) + session.cameras.map { it.id to it.name }, filter.camera) {
            session.choose(filter.copy(camera = it))
        }
        Choice(levels, filter.level) { session.choose(filter.copy(level = it)) }
        val quiet = label(if (filter.quiet) S.evt_quiet_on else S.evt_quiet_off)
        FilterChip(filter.quiet, { session.choose(filter.copy(quiet = !filter.quiet)) },
            { Text(label(S.evt_quiet)) }, Modifier.semantics { stateDescription = quiet },
            leadingIcon = if (filter.quiet) {
                { Icon(Icons.Rounded.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }
            } else null)
    }
}

/** One filter as a chip that opens its choices. The first option means no filter. */
@Composable
private fun Choice(options: List<Pair<String?, String>>, selected: String?, choose: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.first == selected } ?: options.first()
    Box {
        FilterChip(selected != null, { open = true }, { Text(current.second) }, trailingIcon = {
            Icon(Icons.Rounded.ArrowDropDown, null, Modifier.size(FilterChipDefaults.IconSize))
        })
        DropdownMenu(open, { open = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem({ Text(text) }, {
                    open = false
                    choose(value)
                }, leadingIcon = if (value == selected) {
                    { Icon(Icons.Rounded.Check, null) }
                } else null)
            }
        }
    }
}

/** Says what a row's picture shows: the kind of subject it was cut around, when it was. */
@Composable
private fun thumbTitle(row: EventRow): String {
    val subject = row.thumbs?.takeIf { it.shows == "subject" }?.label
    return if (subject != null) label(S.evt_thumbnail_of, eventWords(subject)) else label(S.evt_thumbnail)
}

@Composable
private fun EventCard(session: EventSession, row: EventRow) {
    val colors = MaterialTheme.colorScheme
    val key = thumbKey(row)
    val picture = session.thumbs[key]
    // From two pixels to the dp the slot is wider than the smaller picture, as on the dashboard.
    val sharp = LocalDensity.current.density >= 2f
    LaunchedEffect(key, row.available) { session.thumbnail(row, sharp) }
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(colors.surfaceContainerLow)
        .clickable(onClickLabel = label(S.evt_open)) { session.inspect(row.id) }.padding(Space.md),
        verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.md), verticalAlignment = Alignment.CenterVertically) {
            // One 16:9 slot for every row. The small subject picture has that shape. A whole view,
            // or the first picture of an event without small ones, is a panorama cropped to fill it.
            val slot = Modifier.width(HavenTokens.Hero.Disc).aspectRatio(16f / 9).clip(MaterialTheme.shapes.medium)
            if (picture != null) {
                Image(picture.asImageBitmap(), thumbTitle(row), slot, contentScale = ContentScale.Crop)
            } else {
                Box(slot.background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
                    Icon(Destination.CameraEvents.icon, null, tint = colors.onSurfaceVariant)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                Text(seenTitle(row.names, row.labels, row.state), style = MaterialTheme.typography.titleMedium)
                Caption((session.cameras.find { it.id == row.camera }?.name ?: row.camera) + " · " +
                    eventTime(row.started_at))
                val objects = if (row.names.isNotEmpty()) row.labels.keys.sorted().map(::eventWords) else emptyList()
                val places = row.tags.mapNotNull { tag -> tagWords(tag)?.let { label(it) } }
                if (objects.isNotEmpty() || places.isNotEmpty()) Caption((objects + places).joinToString(" · "))
            }
        }
        row.verdict?.let { RowVerdict(it) }
        if (row.names.isNotEmpty() || row.labels.isNotEmpty()) stateNote(row.state)?.let { Caption(label(it)) }
        if (!row.available) Caption(label(S.evt_share_away), colors.error)
    }
}

@Composable
private fun RowVerdict(verdict: EventVerdict) {
    if (verdict.level == null) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        VerdictPill(verdict.level)
        if (verdict.pictures) Caption(label(S.evt_pictures))
    }
    // The dashboard also keeps the sentence for the verdicts that need a look.
    if (verdict.level != "none") verdict.reason?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
}
