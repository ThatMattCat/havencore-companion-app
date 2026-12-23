package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R.string as S
import ai.havencore.companion.audio.RoomReceiver
import ai.havencore.companion.pairing.Dashboard
import ai.havencore.companion.pairing.DisplayCommand
import ai.havencore.companion.pairing.Reading
import ai.havencore.companion.pairing.Tile
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenDarkColors
import ai.havencore.companion.ui.theme.HavenTokens.Hero
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Radius
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

@Composable
internal fun RoomDashboard(
    state: DisplayState,
    refresh: () -> Unit,
    unlock: () -> Unit,
    change: (DisplayCommand) -> Unit,
    now: ZonedDateTime,
    receiver: RoomReceiver? = null,
    ask: (() -> Unit)? = null,
    wakeFailed: Boolean = false,
    editing: (Boolean) -> Unit = {},
    alertsOffline: Boolean = false,
    requests: (List<DisplayCommand>) -> Unit = { it.singleOrNull()?.let(change) },
    cameras: DisplayController? = null,
    sleep: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val room = state.room
    if (room?.dashboard != null) {
        key(room.pairing_id, room.assignment, room.revision) {
            val mic = LocalContext.current.hasMicAccess()
            DeviceDashboard(room.dashboard, room.entities, state.preferences, now, unlock,
                live = GridControls(room, state.pending, state.reportFor, state.notice, change, editing,
                    cameras, state.preferences.liveCameras),
                actions = { wide ->
                    if (ask != null) GridVoice(wide, mic, state.pending == null, ask)
                    if (state.pending == null) DashboardRequests(state, editing, requests)
                    if (sleep != null) IconButton(sleep, Modifier.size(Layout.TouchTarget)) {
                        Icon(Icons.Rounded.Bedtime, label(S.display_sleep))
                    }
                    IconButton(refresh, Modifier.size(Layout.TouchTarget), enabled = state.pending == null) {
                        Icon(Icons.Rounded.Refresh, label(S.display_refresh))
                    }
                },
                messages = {
                    RequestReport(state)
                    if (alertsOffline) Banner(BannerSeverity.Warning, label(S.alert_offline))
                    if (receiver != null) ReceiverBar(receiver)
                    if (ask != null) VoiceHint(state, mic, wakeFailed, receiver?.active == true,
                        cameraAudible = cameras?.cameraAudio?.audible != null)
                })
        }
        return
    }
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        BoxWithConstraints(Modifier.safeDrawingPadding()) {
            val wide = maxWidth >= Layout.ReadingWidth + Hero.Disc * 2 && maxHeight >= Hero.Disc * 4
            val compact = maxWidth < Layout.TouchTarget * 8
            val gutter = if (wide) Space.xxl else Space.lg
            Column(Modifier.fillMaxSize().padding(horizontal = gutter, vertical = Space.lg),
                verticalArrangement = Arrangement.spacedBy(Space.lg)) {
                val illustrated = room != null && state.preferences.hills
                Box(Modifier.fillMaxWidth()) {
                    if (illustrated) Panorama(Modifier.matchParentSize().clip(MaterialTheme.shapes.extraLarge),
                        colors.background, centered = true, stacked = compact)
                    val inset = if (!illustrated) Modifier else Modifier.padding(
                        horizontal = if (compact) Space.sm else Space.lg, vertical = if (wide) Space.lg else Space.sm)
                    Row(Modifier.fillMaxWidth().then(inset), verticalAlignment = Alignment.CenterVertically) {
                        if (!compact) HavenMark()
                        Text(room?.room ?: label(S.display_name), Modifier.weight(1f).padding(start = if (compact) Space.xs else Space.md)
                            .semantics { heading() }, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = if (illustrated) HavenDarkColors.onSurface else colors.onBackground,
                            style = if (wide) type.headlineLarge else if (compact) type.titleMedium else type.headlineSmall)
                        HeaderControls(illustrated) {
                            RequestButton(state, wide, editing, change)
                            if (sleep != null) IconButton(sleep, Modifier.size(Layout.TouchTarget)) {
                                Icon(Icons.Rounded.Bedtime, label(S.display_sleep))
                            }
                            if (room != null) IconButton(refresh, Modifier.size(Layout.TouchTarget), enabled = state.pending == null) {
                                Icon(Icons.Rounded.Refresh, label(S.display_refresh))
                            }
                            IconButton(unlock, Modifier.size(Layout.TouchTarget)) { Icon(Icons.Rounded.Lock, label(S.display_owner)) }
                        }
                    }
                }
                if (alertsOffline) Banner(BannerSeverity.Warning, label(S.alert_offline))
                if (receiver != null && !wide) ReceiverBar(receiver)
                if (room == null) {
                    Recovery(state, refresh)
                } else key(room.assignment, room.revision) {
                    val favorites = state.favorites
                    val weather = favorites.firstOrNull { it.domain == "weather" }
                    val rows = favorites.filter { it != weather }
                    if (wide) {
                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gutter)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.lg)) {
                                ClockPanel(now, weather, Modifier.weight(1f).fillMaxWidth(),
                                    scroll = true, avatar = state.preferences.avatar)
                                if (receiver != null) ReceiverBar(receiver, wide = true)
                                if (ask != null) AskSelene(state, wakeFailed, receiver?.active == true, ask)
                                else if (receiver == null) QuietStrip()
                            }
                            Column(Modifier.weight(1.18f).verticalScroll(rememberScrollState())) {
                                Favorites(rows, state, change)
                            }
                        }
                    } else {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(Space.lg)) {
                            ClockPanel(now, weather, Modifier.fillMaxWidth())
                            if (ask != null) AskSelene(state, wakeFailed, receiver?.active == true, ask)
                            Favorites(rows, state, change)
                            if (receiver == null && ask == null) QuietStrip()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RequestButton(state: DisplayState, wide: Boolean, editing: (Boolean) -> Unit, change: (DisplayCommand) -> Unit) {
    val room = state.room ?: return
    if (state.pending == null) key(room.assignment, room.revision) {
        val rows = state.favorites
        RoomRequests(room.area_id, rows.mapNotNull { it.requestTarget(room) }, wide, shared = true, editing = editing) { target, on, _ ->
            rows.singleOrNull { it.requestTarget(room) == target }?.command(room)
                ?.takeIf { it.power == on }?.let(change)
        }
    }
}

@Composable
private fun QuietStrip() {
    Row(Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        Box(contentAlignment = Alignment.Center) {
            VoiceHalo(Modifier.size(Layout.TouchTarget))
            Icon(Icons.Rounded.MicOff, null, tint = MaterialTheme.colorScheme.primary)
        }
        Text(label(S.display_quiet), style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.secondary)
    }
}

@Composable
private fun Recovery(state: DisplayState, refresh: () -> Unit) {
    val (title, body) = when (state.connection) {
        Connection.Setup -> S.display_setup to S.display_setup_body
        Connection.Waiting -> S.display_wait to S.display_wait_body
        Connection.Offline -> S.display_offline to S.display_offline_body
        Connection.Revoked -> S.display_revoked to S.pair_revoked
        Connection.Locked -> S.display_locked to S.display_storage
        else -> return LoadingState()
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        val colors = MaterialTheme.colorScheme
        Column(Modifier.widthIn(max = Layout.ReadingWidth).padding(Space.lg),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.lg)) {
            HeroDisc(if (state.connection == Connection.Offline) Icons.Rounded.CloudOff else Icons.Rounded.Lock,
                colors.secondaryContainer, colors.onSecondaryContainer)
            Text(label(title), style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
            Text(label(body), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            if (state.progress != null) RequestReport(state)
            else state.notice?.let { Banner(BannerSeverity.Warning, label(it)) }
            if (state.pairingId != null) {
                HavenButton(refresh, Modifier.heightIn(min = Layout.TouchTarget)) { Text(label(S.display_retry)) }
            }
        }
    }
}

@Composable
private fun ClockPanel(
    now: ZonedDateTime, weather: Reading?, modifier: Modifier,
    scroll: Boolean = false, avatar: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val night = colors.background.luminance() < .5f
    Surface(modifier, shape = MaterialTheme.shapes.extraLarge, color = colors.primaryContainer) {
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            Hills(Modifier.matchParentSize(), night, low = !scroll)
            val showMoon = avatar && maxHeight >= Hero.Disc * 3.5f
            Column((if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(Space.xl),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                ClockFace(now, weather)
                if (showMoon) KioskAvatar(MoonFace(), Modifier.size(Hero.Disc), drift = false)
                else Spacer(Modifier.height(Layout.TouchTarget))
            }
        }
    }
}

@Composable
internal fun ClockFace(now: ZonedDateTime, weather: Reading?, idle: Boolean = false, tile: Tile? = null,
                       scenic: Boolean = false) {
    val type = MaterialTheme.typography
    val use24 = DateFormat.is24HourFormat(LocalContext.current)
    val time = now.format(DateTimeFormatter.ofPattern(if (use24) "HH:mm" else "h:mm"))
    Text(now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")),
        style = if (idle) type.headlineMedium else type.titleLarge, textAlign = TextAlign.Center)
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val target = type.displayLarge.fontSize * if (idle) 3f else 2f
        val limit = with(LocalDensity.current) {
            val available = if (use24) maxWidth else maxWidth - Layout.TouchTarget
            (available / (if (scenic) 3f else 2.7f)).toSp()
        }
        val size = if (target < limit) target else limit
        Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            Text(time, Modifier.alignByBaseline(), fontWeight = if (scenic) FontWeight.Normal else FontWeight.Medium, maxLines = 1,
                color = if (idle && !scenic) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                style = type.displayLarge.copy(fontSize = size, lineHeight = size * 1.1f,
                    letterSpacing = if (scenic) 0.em else type.displayLarge.letterSpacing))
            if (!use24) Text(now.format(DateTimeFormatter.ofPattern("a")), Modifier.alignByBaseline(),
                style = if (idle) type.titleLarge else type.titleMedium)
        }
    }
    if (weather != null) {
        // At larger text scales this line can cross the brightest part of the horizon.
        val backing = if (scenic) Modifier.background(MaterialTheme.colorScheme.background.copy(.64f), Radius.pill)
            .padding(horizontal = Space.lg, vertical = Space.sm) else Modifier
        Row(backing, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            Icon(when (weather.state) {
                "clear-night" -> Icons.Rounded.NightsStay
                "sunny" -> Icons.Rounded.WbSunny
                else -> Icons.Rounded.Cloud
            }, null)
            Text(readingValue(weather, tile = tile), style = type.titleLarge, textAlign = TextAlign.Center,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Favorites(rows: List<Reading>, state: DisplayState, change: (DisplayCommand) -> Unit) {
    val room = checkNotNull(state.room)
    val colors = MaterialTheme.colorScheme
    if (rows.isEmpty()) {
        EmptyState(Icons.Rounded.StarBorder, label(if (room.entities.isEmpty()) S.display_no_grants
            else if (state.order.isEmpty()) S.room_no_favorites else S.display_only_weather),
            label(if (room.entities.isEmpty()) S.display_wait_body else S.display_empty))
        return
    }
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = colors.surface) {
        Column(Modifier.padding(horizontal = Space.lg, vertical = Space.sm)) {
            rows.forEachIndexed { index, reading ->
                if (index != 0) HorizontalDivider(color = colors.outlineVariant)
                ReadingRow(reading, room, state.pending, change)
                if (state.reportFor == reading.entity_id && state.notice != null) {
                    Banner(if (state.notice == S.display_confirmed) BannerSeverity.Info else BannerSeverity.Warning,
                        label(state.notice), Modifier.padding(bottom = Space.sm).semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
        }
    }
}

@Composable
private fun ReadingRow(row: Reading, room: Dashboard, pending: String?, change: (DisplayCommand) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val active = row.state in listOf("on", "playing")
    val power = row.domain == "light" && row.writable
    val climate = row.domain == "climate" && row.writable
    val busy = row.entity_id == pending
    val icon = when (row.domain) {
        "climate" -> Icons.Rounded.Thermostat
        "light" -> Icons.Rounded.Lightbulb
        "media_player" -> Icons.Rounded.MusicNote
        "binary_sensor" -> Icons.Rounded.Sensors
        "automation" -> Icons.Rounded.Schedule
        "weather" -> Icons.Rounded.Cloud
        else -> if (row.unit?.contains("°") == true) Icons.Rounded.DeviceThermostat else Icons.Rounded.Speed
    }
    val interaction = if (power) Modifier.toggleable(active, enabled = pending == null, role = Role.Switch) {
        row.command(room)?.let(change)
    } else Modifier
    BoxWithConstraints(interaction.fillMaxWidth().heightIn(min = Hero.InnerDisc)) {
        val narrow = maxWidth < Hero.Disc * 3 || LocalDensity.current.fontScale > 1.15f
        val stackTemperature = narrow || maxWidth < Layout.TouchTarget * 10
        val controls: @Composable () -> Unit = {
            if (climate) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    for (direction in listOf(-1, 1)) {
                        val cmd = row.command(room, direction)
                        FilledTonalIconButton({ cmd?.let(change) }, Modifier.size(Layout.TouchTarget),
                            enabled = pending == null && cmd != null) {
                            Icon(if (direction < 0) Icons.Rounded.Remove else Icons.Rounded.Add,
                                label(if (direction < 0) S.display_lower else S.display_raise, row.name, measure(row.step, row.unit)))
                        }
                    }
                }
            } else if (power) Switch(active, null, enabled = pending == null)
        }
        Row(Modifier.fillMaxWidth().align(Alignment.Center).padding(vertical = Space.md),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            if (!narrow) AccentDisc(icon, if (active) colors.primaryContainer else colors.secondaryContainer,
                if (active) colors.onPrimaryContainer else colors.onSecondaryContainer)
            Column(Modifier.weight(1f).then(if (power) Modifier else Modifier.semantics(mergeDescendants = true) {})) {
                Text(row.name, style = type.titleLarge)
                Text(readingValue(row, stackTemperature), style = when {
                    row.unavailable || row.domain in listOf("sensor", "climate") -> type.headlineSmall
                    row.domain == "light" -> type.titleLarge
                    else -> type.titleMedium
                },
                    color = if (row.unavailable) colors.error else colors.secondary)
                if (busy) Text(label(S.display_pending), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = type.titleMedium, color = colors.primary)
                if (narrow && climate) {
                    Spacer(Modifier.height(Space.sm))
                    controls()
                }
            }
            if (!narrow || !climate) controls()
        }
    }
}

internal fun measure(value: Double?, unit: String?) = if (value == null) "" else
    formatReading(value.toBigDecimal(), unit, null, exact = true)

@Composable
internal fun readingValue(row: Reading, narrow: Boolean = false, tile: Tile? = null): String {
    val status = when (row.state) {
        "unavailable" -> label(S.room_unavailable)
        "unknown" -> label(S.room_unknown)
        "stale" -> label(S.display_stale)
        "on" -> when (row.kind ?: row.device_class) {
            "window", "door", "opening", "garage_door" -> label(S.display_open)
            "motion" -> label(S.display_motion)
            "occupancy" -> label(S.display_occupied)
            else -> row.level?.takeIf { it in 1..100 }?.let { label(S.room_on_level, it) } ?: label(S.room_on)
        }
        "off" -> label(when (row.kind ?: row.device_class) {
            "window", "door", "opening", "garage_door" -> S.display_closed
            "motion" -> S.display_no_motion
            "occupancy" -> S.display_vacant
            else -> S.room_off
        })
        "playing" -> label(S.display_playing)
        "paused" -> label(S.display_paused)
        "idle" -> label(S.display_idle)
        "heat" -> label(S.display_heat)
        "cool" -> label(S.display_cool)
        "auto" -> label(S.display_auto)
        "clear-night" -> label(S.display_night)
        "partlycloudy" -> label(S.display_partial)
        else -> row.state.replaceFirstChar { it.titlecase() }
    }
    if (row.unavailable) return status
    val time = row.triggered?.takeUnless { tile != null && row.domain == "binary_sensor" }?.let { runCatching {
        Instant.parse(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM, HH:mm"))
    }.getOrNull() }
    return when (row.domain) {
        "sensor" -> if (tile == null) row.unit?.let { label(S.room_measure, status, it) } ?: status else status
        "media_player" -> row.title?.let { label(S.room_metadata, status, it) } ?: status
        "automation" -> time?.let { label(S.room_metadata, status, label(S.display_last, it)) } ?: status
        "binary_sensor" -> time?.let { label(S.room_metadata, status, it) } ?: status
        "weather" -> row.current?.let {
            val temperature = if (tile == null) measure(it, row.unit)
                else formatReading(it.toBigDecimal(), row.unit, "temperature", tile.precision)
            label(S.room_metadata, temperature, status)
        } ?: status
        "climate" -> {
            val target = if (row.state == "off" || row.target == null) status
                else label(S.display_target, measure(row.target, row.unit))
            row.current?.let {
                val reading = label(S.display_current, if (tile == null) measure(it, row.unit)
                    else formatReading(it.toBigDecimal(), row.unit, "temperature", tile.precision))
                if (narrow) "$target\n$reading" else label(S.room_metadata, target, reading)
            } ?: target
        }
        else -> status
    }
}
