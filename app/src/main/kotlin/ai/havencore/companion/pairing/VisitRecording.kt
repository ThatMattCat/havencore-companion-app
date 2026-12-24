package ai.havencore.companion.pairing

import kotlinx.serialization.Serializable
import java.time.Instant

@Serializable
internal data class VisitRecording(
    val recording_id: String, val review_at: String, val duration_ms: Int, val expires_at: String,
) {
    val expired get() = !Instant.parse(expires_at).isAfter(Instant.now())
}

@Serializable
internal data class RecordedSample(
    val ms: Int, val end_ms: Int, val box: List<Float>, val score: Float, val detail: String? = null,
)

@Serializable
internal data class RecordedStroke(
    val member_id: String, val anchor_id: String, val anchor_ms: Int, val label: String,
    val samples: List<RecordedSample>, val identity_observation_id: String? = null, val person_name: String? = null,
)

internal data class PictureLabel(
    val number: Int, val member: String, val label: String, val name: String?,
    val sample: RecordedSample, val measuredMs: Int,
)

private val vehicleTypes = setOf("bicycle", "car", "motorcycle", "bus", "truck")

@Serializable
internal data class RecordingIndex(
    val schema_version: Int, val camera: String, val visit_id: String, val path_version: String,
    val recording_id: String, val review_at: String, val duration_ms: Int, val expires_at: String,
    val parts: List<List<Int>>, val gaps: List<List<Int>>, val strokes: List<RecordedStroke>? = null,
) {
    fun partAt(ms: Int) = parts.binarySearch { interval ->
        when {
            ms < interval[0] -> 1
            ms >= interval[1] -> -1
            else -> 0
        }
    }.takeIf { it >= 0 }

    fun check(visit: VisitDetail, annotations: Boolean, names: Boolean): RecordingIndex {
        require(schema_version == 1 && camera == visit.camera && visit_id == visit.visit_id)
        require(path_version == visit.path_version && (strokes != null) == annotations)
        require(VisitRecording(recording_id, review_at, duration_ms, expires_at) == visit.recording)
        require(parts.size <= 262144 && gaps.size <= 262145)
        var cursor = 0
        var part = 0
        var gap = 0
        while (part < parts.size || gap < gaps.size) {
            val pair = if (parts.getOrNull(part)?.firstOrNull() == cursor) parts[part++] else requireNotNull(gaps.getOrNull(gap++))
            require(pair.size == 2 && pair[0] == cursor && pair[1] > cursor)
            cursor = pair[1]
        }
        require(cursor == duration_ms)
        if (strokes == null) return this

        val rows = visit.observations.associateBy { it.id }
        val start = Instant.parse(review_at)
        val previous = mutableMapOf<String, RecordedStroke>()
        var count = 0
        return copy(strokes = strokes.map { stroke ->
            val (member, anchor, offset, label, samples) = stroke
            val row = requireNotNull(rows[anchor])
            require(row.member_id == member && row.kind == "object" && row.label == label)
            require(label in setOf("person", "animal", "vehicle") && samples.isNotEmpty())
            require(offset in 0..samples.first().ms && start.plusMillis(offset.toLong()) == Instant.parse(row.observed_at))
            val prior = previous.put(member, stroke)
            require(prior == null || prior.anchor_id == anchor)
            var end = prior?.samples?.last()?.end_ms ?: 0
            var index = requireNotNull(partAt(samples.first().ms))
            for (sample in samples) {
                require(++count <= 8192 && sample.ms >= end && sample.end_ms > sample.ms)
                // A size change can divide one stroke. A video gap must break it.
                while (sample.ms >= parts[index][1]) {
                    require(index < parts.lastIndex && parts[index][1] == parts[index + 1][0])
                    index++
                }
                require(sample.end_ms <= parts[index][1])
                end = sample.end_ms
                val box = sample.box
                require(box.size == 4 && box.all { it in 0f..1f } && box[0] < box[2] && box[1] < box[3])
                require(sample.score in 0f..1f)
                require(sample.detail == null || label == "animal" && sample.detail in animalTypes ||
                    label == "vehicle" && sample.detail in vehicleTypes)
            }
            // An observation on another pass of the same person cannot name this stroke.
            val identity = rows[stroke.identity_observation_id]
            if (names && label == "person" && identity?.kind == "object" && identity.label == label &&
                identity.member_id == member && identity.face?.outcome == "identified" && identity.face.person_id != null &&
                samples.any { start.plusMillis(it.ms.toLong()) == Instant.parse(identity.observed_at) }) stroke
            else stroke.copy(identity_observation_id = null, person_name = null)
        })
    }

    /** Keep only simplified points supported by the exact recorded picture and anchor.
     * An omitted or unmatched run must never turn into a connecting line. */
    fun paths(items: List<MemberPath>): List<MemberPath> {
        val tracks = strokes.orEmpty().groupBy { it.member_id }
        return items.mapNotNull { path ->
            val runs = tracks[path.member_id] ?: return@mapNotNull null
            if (path.anchor_id != runs.first().anchor_id) return@mapNotNull null
            val segments = mutableMapOf<Int, Int>()
            runs.forEachIndexed { i, run -> run.samples.forEach { segments[it.ms - run.anchor_ms] = i } }
            var previous: Int? = null
            val matched = path.points.mapNotNull { point ->
                val segment = segments[point.ms]
                val newStart = point.start || segment != previous
                previous = segment
                segment?.let { point.copy(ms = point.ms + runs.first().anchor_ms, start = newStart) }
            }
            if (matched.isEmpty()) null else path.copy(points = matched)
        }.sortedByDescending { it.points.size }
    }

    fun labelsAt(ms: Int): List<PictureLabel> {
        val numbers = mutableMapOf<String, Int>()
        return buildList {
            for (stroke in strokes.orEmpty()) {
                val number = numbers.getOrPut(stroke.member_id) { numbers.size + 1 }
                if (ms < stroke.samples.first().ms || ms >= stroke.samples.last().end_ms) continue
                var measured = 0
                for (sample in stroke.samples) {
                    if (sample.ms > ms) break
                    measured += sample.end_ms - sample.ms
                    if (ms < sample.end_ms) {
                        add(PictureLabel(number, stroke.member_id, stroke.label, stroke.person_name, sample, measured))
                        break
                    }
                }
            }
        }
    }
}
