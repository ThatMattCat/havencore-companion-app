package ai.havencore.companion.pairing

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant

@Serializable
internal class VisitRecap(
    val schema_version: Int, val camera: String, val since: String, val until: String,
    val partial: Boolean, val visits: Int, val by_label: Map<String, Int>,
    val gaps: Int, val encounters: List<Encounter>,
) {
    fun validate(access: VisitAccess, expected: String, end: String?) {
        require(schema_version == 1 && camera == expected && visits in 0..4096 && gaps in 0..4096)
        val from = Instant.parse(since)
        val to = Instant.parse(until)
        require(from < to && Duration.between(from, to) <= Duration.ofDays(1))
        require(end == null || to == Instant.parse(end))
        access.checkLabels(camera, by_label.keys.toList())
        require(by_label.values.all { it in 1..visits })
        require(encounters.size <= 4096 && encounters.isEmpty() == ("animal" !in by_label))
        for (group in encounters) {
            val start = Instant.parse(group.started_at)
            val last = Instant.parse(group.last_at)
            require(start >= from && start <= last && last < to)
            require(group.sources.size in 1..visits && group.sightings in group.sources.size..4096)
            require(group.sources.distinctBy { it.visit_id }.size == group.sources.size)
            group.sources.forEach {
                uuid(it.visit_id)
                require(Instant.parse(it.observed_at) in start..last)
            }
            when (group.assessment) {
                "possible" -> require(group.species in animalTypes && group.sightings >= 2)
                "insufficient", "conflicting", "sensor_only" -> require(group.species == null)
                else -> error("Unknown wildlife assessment")
            }
            group.preview?.let { frame ->
                require(camera in access.clip_cameras && group.assessment != "sensor_only")
                uuid(frame.observation_id)
                require(group.sources.any { it.visit_id == frame.visit_id })
                require(Instant.parse(frame.observed_at) in start..last)
            }
        }
    }
}

internal val animalTypes = setOf("bird", "cat", "dog", "horse", "sheep", "cow", "elephant", "bear", "zebra", "giraffe")

@Serializable
internal class Encounter(
    val started_at: String, val last_at: String, val sightings: Int,
    val assessment: String, val species: String?, val sources: List<EncounterSource>,
    val preview: WildlifeFrame?,
)

@Serializable
internal class EncounterSource(val visit_id: String, val observed_at: String)

@Serializable
internal class WildlifeFrame(val visit_id: String, val observation_id: String, val observed_at: String)

internal class WildlifeImage(val bitmap: Bitmap, val expires: Instant)

@Serializable
internal class WildlifeResponse(
    val schema_version: Int, val camera: String, val visit_id: String, val observation_id: String,
    val observed_at: String, val expires_at: String, val png: String,
) {
    fun decode(expected: String, frame: WildlifeFrame): WildlifeImage {
        require(schema_version == 1 && camera == expected && visit_id == frame.visit_id)
        require(observation_id == frame.observation_id && observed_at == frame.observed_at)
        val expires = Instant.parse(expires_at)
        require(expires.isAfter(Instant.now()))
        val bytes = Base64.decode(png, Base64.DEFAULT)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outMimeType == "image/png" && bounds.outWidth in 1..640 && bounds.outHeight in 1..640)
        return WildlifeImage(requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)), expires)
    }
}
