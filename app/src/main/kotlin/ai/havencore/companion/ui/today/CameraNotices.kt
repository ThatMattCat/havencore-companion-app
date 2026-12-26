package ai.havencore.companion.ui.today

import ai.havencore.companion.HavenCoreApp
import ai.havencore.companion.R
import ai.havencore.companion.R.string as S
import ai.havencore.companion.data.SettingsRepository
import ai.havencore.companion.pairing.CameraNotice
import ai.havencore.companion.pairing.EventError
import ai.havencore.companion.pairing.PairingController
import ai.havencore.companion.pairing.RoomError
import ai.havencore.companion.pairing.httpsOrigin
import ai.havencore.companion.ui.components.Banner
import ai.havencore.companion.ui.components.BannerSeverity
import ai.havencore.companion.ui.components.EmptyState
import ai.havencore.companion.ui.components.LoadingState
import ai.havencore.companion.ui.components.StatusPill
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The notifications of one visit: the newest, and the ones it replaced. */
internal class NoticeGroup(val head: CameraNotice, val earlier: List<CameraNotice>)

/** The last seven days of this phone's camera notifications. Read from the paired server each
 * time the list opens and held in memory only. Dropped when the phone locks, the app leaves the
 * screen or access ends. */
internal class NoticeSession(
    private val scope: CoroutineScope, private val origin: String, private val id: String,
    private val pairing: PairingController, private val settings: SettingsRepository,
    private val lock: KeyguardManager,
    /** Hands opened notifications to the inbox, which tells the server. */
    private val seen: (List<String>) -> Unit,
) {
    var groups by mutableStateOf(emptyList<NoticeGroup>())
        private set
    var loaded by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    /** The owner has not turned Camera notifications on for this phone. The usual state. */
    var denied by mutableStateOf(false)
        private set
    var failure by mutableStateOf<Int?>(null)
        private set
    val thumbs = mutableStateMapOf<String, Bitmap>()

    private val work = SupervisorJob(scope.coroutineContext[Job])
    private val asked = mutableSetOf<String>()
    private var active = false
    private var turn = 0

    val unseen get() = groups.flatMap { listOf(it.head) + it.earlier }.filterNot { it.seen }

    private suspend fun api() = withContext(Dispatchers.IO) {
        if (settings.wallDisplayEnabledFlow.first() || httpsOrigin(settings.configFlow.first().baseUrl) != origin ||
            lock.isDeviceLocked || lock.isKeyguardLocked) throw RoomError(401)
        pairing.notices(origin, id)
    }

    private fun launch(block: suspend CoroutineScope.() -> Unit) = scope.launch(work + Dispatchers.Main.immediate, block = block)

    fun start() {
        if (active) return
        active = true
        load()
    }

    fun stop() {
        active = false
        turn++
        work.cancelChildren()
        groups = emptyList()
        loaded = false
        loading = false
        denied = false
        failure = null
        thumbs.clear()
        asked.clear()
    }

    fun refresh() {
        if (active) load()
    }

    private fun load() {
        val mine = ++turn
        loading = true
        launch {
            try {
                val found = withContext(Dispatchers.IO) { api().list() }
                if (mine != turn) return@launch
                // Newest first. A visit is listed where its newest notification is.
                groups = found.sortedByDescending { it.createdAt }.groupBy { it.visit }.values
                    .map { NoticeGroup(it.first(), it.drop(1)) }
                denied = false
                failure = null
                loaded = true
                val kept = found.map { it.id }.toSet()
                thumbs.keys.retainAll(kept)
                asked.retainAll(thumbs.keys)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (mine != turn) return@launch
                groups = emptyList()
                thumbs.clear()
                asked.clear()
                val status = (e as? EventError)?.status
                denied = status == 403
                failure = when {
                    e is RoomError || status == 401 -> S.room_revoked
                    status == 403 -> null
                    status in setOf(404, 405, 501) -> S.note_unsupported
                    status == 502 || status == 503 -> S.evt_camera_down
                    else -> S.vis_offline
                }
                loaded = true
            } finally {
                if (mine == turn) loading = false
            }
        }
    }

    /** Called as a row scrolls into view. */
    fun picture(notice: CameraNotice) {
        if (!active || notice.thumbVersion == null || !asked.add(notice.id)) return
        val mine = turn
        launch {
            val found = try {
                api().picture(notice)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (mine == turn && found != null) thumbs[notice.id] = found
        }
    }

    private fun mark(ids: Set<String>) {
        fun CameraNotice.marked() = if (id in ids) copy(seen = true) else this
        groups = groups.map { NoticeGroup(it.head.marked(), it.earlier.map { old -> old.marked() }) }
        seen(ids.toList())
    }

    /** Opening one marks its whole visit as seen. */
    fun opened(group: NoticeGroup) {
        val ids = (listOf(group.head) + group.earlier).filterNot { it.seen }.map { it.id }.toSet()
        if (ids.isNotEmpty()) mark(ids)
    }

    fun markAll() {
        val ids = unseen.map { it.id }.toSet()
        if (ids.isNotEmpty()) mark(ids)
    }
}

/** The home's own wall-clock time, whatever zone the phone is in. */
@Composable
internal fun noticeTime(notice: CameraNotice): String {
    val home = notice.startedAt ?: return cameraTimestamp(notice.createdAt, FormatStyle.SHORT)
    return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).format(home.toLocalDateTime())
}

@Composable
private fun roseWords(notice: CameraNotice): String? {
    val before = notice.previousLevel?.takeIf { notice.kind == "escalation" && it != notice.level } ?: return null
    if (notice.level == "concern" && before == "notable") return label(S.note_rose_concern)
    return label(S.note_rose, label(levelTitle(notice.level)).lowercase(), label(levelTitle(before)).lowercase())
}

@Composable
private fun androidAllows(): Pair<Boolean, () -> Unit> {
    val context = LocalContext.current
    fun check() = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    var allowed by remember { mutableStateOf(check()) }
    LifecycleResumeEffect(Unit) {
        allowed = check()
        onPauseOrDispose { }
    }
    val app = (context.applicationContext as HavenCoreApp).container
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = granted && check()
        // What is waiting and may still alert is posted now.
        if (allowed) app.cameraNotices.refresh()
    }
    return allowed to {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

/** The history of this phone's camera notifications, inside the Camera events screen.
 * [gone] is the line for an event that could not be opened. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NoticeList(session: NoticeSession, gone: Int?, back: () -> Unit, touch: () -> Unit, open: (String) -> Unit) {
    val activity = LocalContext.current as Activity
    val app = (activity.application as HavenCoreApp).container
    val phoneOn by app.settings.cameraNotifyFlow.collectAsStateWithLifecycle(true)
    val (allowed, allow) = androidAllows()
    PullToRefreshBox(session.loading, { touch(); session.refresh() }, Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.lg),
            verticalArrangement = Arrangement.spacedBy(Space.md)) {
            item(key = "head") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, label(S.note_back)) }
                    SectionTitle(S.note_heading, Modifier.weight(1f))
                    RefreshButton(session.loading) { touch(); session.refresh() }
                }
                Caption(label(S.note_source))
            }
            if (gone != null) item(key = "gone") { Banner(BannerSeverity.Warning, label(gone)) }
            val failure = session.failure
            when {
                !session.loaded -> item(key = "loading") { LoadingState() }
                session.denied -> item(key = "denied") {
                    EmptyState(Icons.Rounded.Lock, label(S.note_denied_title), label(S.note_denied))
                }
                failure != null -> item(key = "failure") { Warning(label(failure)) { touch(); session.refresh() } }
                else -> {
                    if (!phoneOn) item(key = "off") { Banner(BannerSeverity.Info, label(S.note_phone_off)) }
                    else if (!allowed) item(key = "android") {
                        Banner(BannerSeverity.Warning, label(S.note_android_off), actionLabel = label(S.note_allow), onAction = allow)
                    }
                    if (session.groups.isEmpty()) item(key = "none") {
                        EmptyState(Icons.Rounded.Notifications, label(S.note_empty), label(S.note_empty_hint))
                    }
                    items(session.groups, key = { it.head.id }) { group ->
                        NoticeCard(session, group) {
                            touch()
                            session.opened(group)
                            group.head.event?.let(open)
                        }
                    }
                    if (session.unseen.isNotEmpty()) item(key = "all") {
                        TextButton(onClick = { touch(); session.markAll() }) { Text(label(S.note_mark_all)) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoticeCard(session: NoticeSession, group: NoticeGroup, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val notice = group.head
    val fresh = !notice.seen || group.earlier.any { !it.seen }
    val state = label(if (fresh) S.note_new else S.note_seen)
    val picture = session.thumbs[notice.id]
    LaunchedEffect(notice.id) { session.picture(notice) }
    val card = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(colors.surfaceContainerLow)
        .semantics { stateDescription = state }
    // A test has no event behind it, so there is nothing to open.
    val tappable = if (notice.event != null) card.clickable(onClickLabel = label(S.note_open), onClick = open) else card
    Column(tappable.padding(Space.md), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.md), verticalAlignment = Alignment.CenterVertically) {
            val slot = Modifier.width(HavenTokens.Hero.Disc).aspectRatio(16f / 9).clip(MaterialTheme.shapes.medium)
            if (picture != null) {
                Image(picture.asImageBitmap(), label(S.note_picture), slot, contentScale = ContentScale.Crop)
            } else {
                Box(slot.background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
                    Icon(if (notice.test) Icons.Rounded.Notifications else Destination.CameraEvents.icon, null,
                        tint = colors.onSurfaceVariant)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                // The pills wrap to a second line at large text instead of squeezing.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    if (notice.test) StatusPill(label(S.note_test), colors.surfaceVariant, colors.onSurfaceVariant)
                    else VerdictPill(notice.level)
                    if (fresh) StatusPill(label(S.note_new), colors.primaryContainer, colors.onPrimaryContainer)
                }
                Text(if (notice.test) label(S.note_card_title) else notice.cameraName ?: eventWords(notice.camera.orEmpty()),
                    Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                Caption(noticeTime(notice))
            }
        }
        roseWords(notice)?.let { Text(it, style = MaterialTheme.typography.labelLarge) }
        Text(notice.sentence ?: label(if (notice.test) S.note_test_body else S.note_no_sentence),
            style = MaterialTheme.typography.bodyMedium)
        if (notice.more > 0) Caption(pluralStringResource(R.plurals.note_more, notice.more, notice.more))
        // The earlier notifications of the same visit, which this one replaced.
        group.earlier.forEach { old ->
            Caption(label(S.note_earlier, label(levelTitle(old.level)), noticeTime(old)))
        }
    }
}
