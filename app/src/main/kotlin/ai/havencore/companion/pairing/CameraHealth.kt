package ai.havencore.companion.pairing

import java.time.Duration
import java.time.Instant
import kotlinx.serialization.Serializable

@Serializable
internal class HealthStream(
    val preferred: String? = null, val target_fps: Long? = null, val lag_ms: Long? = null,
    val samples: Long? = null, val repeated: Long? = null, val scans: Long? = null,
    val mean_scan_ms: Long? = null, val gaps: Long? = null, val timeouts: Long? = null,
    val rate_limited: Long? = null, val pending: Long? = null, val overwritten: Long? = null,
)

@Serializable
internal class HealthRecognition(
    val identified: Long? = null, val unknown: Long? = null, val no_face: Long? = null,
    val no_frames: Long? = null, val failed: Long? = null, val rejections: Map<String, Long>? = null,
)

@Serializable
internal class HealthAudio(val status: String, val flag: String? = null, val dropped: Long? = null)

@Serializable
internal class CameraHealth(
    val schema_version: Int, val camera: String, val status: String,
    val observed_at: String? = null, val expires_at: String? = null,
    val started_at: String? = null, val last_sample: String? = null, val last_scan: String? = null,
    val backend: String? = null, val reason: String? = null, val stream: HealthStream? = null,
    val recognition: HealthRecognition? = null, val sensor_inputs: Long? = null,
    val sensor_offline: Long? = null, val sensor_dropped: Long? = null, val audio: HealthAudio? = null,
) {
    fun current(now: Instant): Boolean {
        val at = observed_at?.let(Instant::parse) ?: return false
        val end = expires_at?.let(Instant::parse) ?: return false
        return at <= now && now < end && Duration.between(at, end) <= Duration.ofSeconds(5)
    }

    // Check scope again on the client. Do not let an older or delayed report
    // populate an active view after the post-read grant check.
    fun checked(access: VisitAccess, expected: String, now: Instant): CameraHealth {
        access.checkCamera(expected)
        require(schema_version == 1 && camera == expected)
        require(recognition == null || access.people)
        require(audio == null || camera in access.sound_cameras)
        if (status in setOf("stale", "missing")) return CameraHealth(1, camera, status)
        if (!current(now)) return CameraHealth(1, camera, "stale")
        require(status in setOf("running", "waiting", "stalled", "idle", "ended", "sensor_only", "paused", "stopped"))
        if (status == "paused" || status == "stopped") return CameraHealth(1, camera, status, observed_at, expires_at)
        require(status != "running" || last_sample != null)
        require(status != "sensor_only" || stream == null && recognition == null && backend == null)
        for (value in listOfNotNull(last_sample, last_scan, started_at)) {
            require(Instant.parse(value) <= Instant.parse(observed_at))
        }
        val counts = listOfNotNull(sensor_inputs, sensor_offline, sensor_dropped, audio?.dropped,
            stream?.target_fps, stream?.lag_ms, stream?.samples, stream?.repeated, stream?.scans,
            stream?.mean_scan_ms, stream?.gaps, stream?.timeouts, stream?.rate_limited, stream?.pending,
            stream?.overwritten, recognition?.identified, recognition?.unknown, recognition?.no_face,
            recognition?.no_frames, recognition?.failed)
        val reasons = recognition?.rejections.orEmpty()
        require(reasons.size <= 16 && (counts + reasons.values).all { it in 0L..9_007_199_254_740_991L })
        return this
    }
}
