package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.CameraHealth
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign

@Composable
internal fun HealthPanel(session: VisitSession, report: CameraHealth) {
    BackHandler { session.timeline() }
    val colors = MaterialTheme.colorScheme
    val issue = when (report.status) {
        "missing" -> S.ch_missing
        "stale" -> S.ch_expired
        "offline" -> S.ch_offline
        else -> null
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.xl),
        verticalArrangement = Arrangement.spacedBy(Space.md)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(session::timeline, Modifier.weight(1f, fill = false).heightIn(min = Layout.TouchTarget)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, null)
                    Text(label(S.recap_history), Modifier.padding(start = Space.sm))
                }
                RefreshButton(false, session::showHealth)
            }
            SectionTitle(S.ch_title)
            Text(report.camera, style = MaterialTheme.typography.titleMedium, color = colors.primary)
        }
        if (issue != null) {
            item { Banner(BannerSeverity.Warning, label(issue)) }
            return@LazyColumn
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                if (session.healthExpired) Banner(BannerSeverity.Warning, label(S.ch_expired))
                Caption(label(S.ch_report, timestamp(checkNotNull(report.observed_at))))
                StatusPill(label(when (report.status) {
                    "running" -> S.ch_running
                    "stalled" -> S.ch_stalled
                    "idle" -> S.ch_idle
                    "sensor_only" -> S.ch_sensor_only
                    "ended" -> S.ch_ended
                    "paused" -> S.ch_paused
                    "stopped" -> S.ch_stopped
                    else -> S.ch_waiting
                }), colors.secondaryContainer, colors.onSecondaryContainer)
                if (report.status == "stalled") Caption(label(S.ch_gap))
            }
        }
        if (report.status == "paused" || report.status == "stopped") return@LazyColumn
        val stream = report.stream
        if (report.status != "sensor_only") {
            item {
                val fallback = report.backend == "cpu" && stream?.preferred == "coral_usb"
                val detector = when (report.backend) {
                    "cpu" -> if (fallback) S.ch_fallback else S.ch_cpu
                    "coral_usb" -> S.ch_coral
                    "sensor_only", "closed" -> S.ch_no_detector
                    else -> S.ch_unknown
                }
                val reason = when (report.reason) {
                    "worker_lost" -> S.ch_lost
                    "worker_unavailable" -> S.ch_unavailable
                    "timeout", "initialization_timeout" -> S.ch_timeout
                    null, "cpu_selected", "no_video_configured", "closed" -> null
                    else -> S.ch_failed
                }
                val message = listOfNotNull(label(detector), reason?.let { label(it) }).joinToString("\n")
                Banner(if (fallback || reason != null) BannerSeverity.Warning else BannerSeverity.Info,
                    message, Modifier.padding(vertical = Space.sm), Icons.Rounded.MonitorHeart)
                stream?.gaps?.takeIf { it > 0 }?.let {
                    Text(label(S.ch_gaps_summary, it), color = colors.error)
                }
                Caption(label(S.ch_last_scan, report.last_scan?.let { timestamp(it) } ?: label(S.ch_unknown)))
                Caption(label(S.ch_last_sample, report.last_sample?.let { timestamp(it) } ?: label(S.ch_unknown)))
            }
        }
        report.sensor_offline?.takeIf { it > 0 }?.let { item { Text(label(S.ch_sensor_summary, it), color = colors.error) } }
        report.started_at?.let { item { Caption(label(S.ch_since, timestamp(it))) } }
        if (report.status != "sensor_only") {
            item {
                Group(S.ch_stream)
                if (stream == null) Caption(label(S.ch_no_stream))
                else {
                    Metric(S.ch_lag, stream.lag_ms, S.ch_ms)
                    Metric(S.ch_limit, stream.target_fps, S.ch_fps)
                    Metric(S.ch_samples, stream.samples)
                    Metric(S.ch_repeats, stream.repeated)
                    Metric(S.ch_gaps, stream.gaps)
                }
            }
            item {
                Group(S.ch_detector)
                if (stream == null) Caption(label(S.ch_no_load))
                else {
                    Metric(S.ch_scans, stream.scans)
                    Metric(S.ch_mean, stream.mean_scan_ms, S.ch_ms)
                    Metric(S.ch_queued, stream.pending)
                    Metric(S.ch_overwritten, stream.overwritten)
                    Metric(S.ch_throttled, stream.rate_limited)
                    Metric(S.ch_timeouts, stream.timeouts)
                }
            }
            if (session.access?.people == true) item {
                Group(S.ch_recognition)
                val faces = report.recognition
                if (faces == null) Caption(label(S.ch_no_results))
                else {
                    Caption(label(S.ch_bursts))
                    Metric(S.ch_identified, faces.identified)
                    Metric(S.ch_unmatched, faces.unknown)
                    Metric(S.ch_no_face, faces.no_face)
                    Metric(S.ch_no_frames, faces.no_frames)
                    Metric(S.ch_failures, faces.failed)
                    Spacer(Modifier.height(Space.sm))
                    Group(S.ch_rejections)
                    if (faces.rejections.isNullOrEmpty()) Caption(label(S.ch_no_reasons))
                    faces.rejections?.forEach { (key, count) -> Metric(rejection(key), count) }
                }
            }
        }
        item {
            Group(S.ch_inputs)
            Metric(S.ch_sensors, report.sensor_inputs)
            Metric(S.ch_disconnected, report.sensor_offline)
            Metric(S.ch_sensor_drops, report.sensor_dropped)
            if (report.camera in session.access?.sound_cameras.orEmpty()) {
                val audio = report.audio
                Reading(S.ch_audio, label(when (audio?.status) {
                    "off" -> S.visit_off
                    "starting" -> S.ch_starting
                    "running" -> when (audio.flag) {
                        "silence" -> S.ch_silence
                        "clipping" -> S.ch_clipping
                        else -> S.ch_listening
                    }
                    "ended" -> S.ch_ended
                    "stopped" -> S.ch_stopped
                    else -> S.ch_unknown
                }))
                Metric(S.ch_audio_drops, audio?.dropped)
            }
        }
    }
}

@Composable
private fun Group(name: Int) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Text(label(name), Modifier.semantics { heading() }.padding(vertical = Space.sm),
        style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun Metric(name: Int, count: Long?, unit: Int? = null) {
    Reading(name, when {
        count == null -> label(S.ch_unknown)
        unit != null -> label(unit, count)
        else -> count.toString()
    })
}

@Composable
private fun Reading(name: Int, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = Space.xs).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        Text(label(name), Modifier.weight(1.4f), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.End)
    }
}

private fun rejection(code: String) = when (code) {
    "not_detected" -> S.ch_not_detected
    "ambiguous" -> S.ch_ambiguous
    "too_small" -> S.ch_small
    "partial" -> S.ch_partial
    "pose" -> S.ch_pose
    "lighting" -> S.ch_lighting
    "blur" -> S.ch_blur
    "low_contrast" -> S.ch_contrast
    "low_quality" -> S.ch_quality
    "below_review" -> S.ch_review
    else -> S.ch_other
}
