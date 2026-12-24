package ai.havencore.companion

import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.today.RecordingMode
import ai.havencore.companion.ui.today.RecordingPlayback
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

// Same generated scene and intervals as the dashboard's tests/visits.js.
// recording.png is its 400 ms picture, decoded offline for native UI renders.
internal object RecordedEvent {
    fun id(n: Int) = "c482f11a-605b-4e11-b5d0-${n.toString().padStart(12, '0')}"
    val version = "a".repeat(64)
    private val header = """"schema_version":1,"camera":"entry","visit_id":"${id(1)}","path_version":"$version""""
    private val ref = """"recording_id":"${id(90)}","review_at":"2026-12-20T15:20:00Z",
        "duration_ms":6300,"expires_at":"2099-01-01T00:00:00Z""""
    val detail = """{$header,"recording":{$ref},"labels":["person","animal"],"report_stage":"complete",
        "started_at":"2026-12-20T15:20:00Z","last_at":"2026-12-20T15:20:03Z","links":[],"evidence":[],
        "observations":[{"id":"${id(5)}","member_id":"${id(4)}","observed_at":"2026-12-20T15:20:00.200Z",
        "kind":"object","label":"person","validity":"current","face":{"outcome":"identified","person_id":"${id(43)}"}},
        {"id":"${id(14)}","member_id":"${id(15)}","observed_at":"2026-12-20T15:20:00.400Z",
        "kind":"object","label":"animal","validity":"current"}]}"""
    val intervals = """"parts":[[0,2000],[2300,4300],[4300,6300]],"gaps":[[2000,2300]]"""
    val clean = """{$header,$ref,$intervals}"""
    private val track = """"member_id":"${id(4)}","anchor_id":"${id(5)}","anchor_ms":200,"label":"person""""
    private fun pass(range: IntRange) = range.joinToString { i ->
        """{"ms":${i*200},"end_ms":${(i+1)*200},"score":0.94,"box":[${(i+.5)/10},0.25,${(i+1.5)/10},0.75]}"""
    }
    val annotated = """{$header,$ref,$intervals,"strokes":[
        {$track,"identity_observation_id":"${id(5)}","person_name":"Robin","samples":[${pass(1..3)}]},
        {$track,"samples":[${pass(5..7)}]},
        {"member_id":"${id(15)}","anchor_id":"${id(14)}","anchor_ms":400,"label":"animal",
        "samples":[{"ms":400,"end_ms":600,"score":0.87,"box":[0.65,0.5,0.8,0.7],"detail":"cat"}]},
        {$track,"samples":[{"ms":2300,"end_ms":2500,"score":0.8,"box":[0,0,0.25,0.25]}]}]}"""
    val paths = """{$header,"items":[
        {"member_id":"${id(4)}","anchor_id":"${id(5)}","simplified":true,"points":[
        {"ms":0,"x":0.2,"y":0.75,"start":true},{"ms":200,"x":0.3,"y":0.75,"start":false},
        {"ms":400,"x":0.4,"y":0.75,"start":false},{"ms":800,"x":0.6,"y":0.75,"start":false},
        {"ms":1200,"x":0.8,"y":0.75,"start":false},{"ms":2000,"x":0.1,"y":0.1,"start":false}]},
        {"member_id":"${id(15)}","anchor_id":"${id(14)}","simplified":false,"points":[
        {"ms":0,"x":0.725,"y":0.7,"start":true}]}],"next":null}"""
}

class RecordingTest {
    private val visit = Json.decodeFromString<VisitDetail>(RecordedEvent.detail)
    private val raw = Json.decodeFromString<RecordingIndex>(RecordedEvent.annotated)
    private val index = raw.check(visit, annotations = true, names = true)
    private val tracks = Json.decodeFromString<VisitPaths>(RecordedEvent.paths).items

    @Test fun pictureClockKeepsJoinsGapsAndMeasuredDurations() {
        assertEquals(listOf(0, 0, null, null, 1, 1, 2, null),
            listOf(0, 1999, 2000, 2299, 2300, 4299, 4300, 6300).map(index::partAt))
        val playback = RecordingPlayback(index, RecordingMode(labels = true), emptyList(), null, 2400, null, false)
        assertEquals(100, playback.offset)
        playback.picture(199999)
        assertEquals(2499, playback.frame)
        playback.picture(2000000)
        assertNull(playback.frame)
        assertTrue(index.labelsAt(199).isEmpty())
        val labels = index.labelsAt(400)
        assertEquals(listOf("person", "animal"), labels.map { it.label })
        assertEquals(listOf(400, 200), labels.map { it.measuredMs })
        assertEquals("cat", labels.last().sample.detail)
        assertEquals("Robin", labels.first().name)
        assertTrue(index.labelsAt(800).isEmpty())
        assertNull(index.labelsAt(1000).single().name)
        assertEquals(200, index.labelsAt(1000).single().measuredMs)
        assertTrue(index.labelsAt(2500).isEmpty())
    }

    @Test fun overviewRequiresExactAnchorTimeAndHonorsBothKindsOfBreak() {
        val paths = index.paths(tracks)
        assertEquals(listOf(200, 400, 600, 1000, 1400), paths.first().points.map { it.ms })
        assertEquals(listOf(true, false, false, true, false), paths.first().points.map { it.start })
        assertEquals(400, paths.last().points.single().ms)
        val first = tracks.first()
        val points = first.points.toMutableList()
        points[1] = points[1].copy(start = true)
        assertTrue(index.paths(listOf(first.copy(points = points))).single().points[1].start)
        assertTrue(index.paths(listOf(first.copy(anchor_id = "preview"))).isEmpty())
        assertTrue(index.paths(listOf(first.copy(member_id = "preview"))).isEmpty())
    }

    @Test fun namesNeedOneCurrentIdentifiedObservationOnThisStroke() {
        assertNull(raw.check(visit, true, false).labelsAt(200).single().name)
        for (row in listOf(visit.observations.first().copy(face = null),
            visit.observations.first().copy(face = VisitFace("unmatched")),
            visit.observations.first().copy(id = "other", observed_at = "2026-12-20T15:20:01Z"))) {
            val updated = if (row.id == "other") visit.copy(observations = visit.observations + row)
                else visit.copy(observations = listOf(row, visit.observations.last()))
            val strokes = raw.strokes!!.toMutableList()
            strokes[0] = strokes[0].copy(identity_observation_id = row.id)
            assertNull(raw.copy(strokes = strokes).check(updated, true, true).labelsAt(200).single().name)
        }
    }

    @Test fun rejectBadCoverageBindingsMeasurementsAndCrossGapStrokes() {
        val strokes = raw.strokes!!
        val person = strokes.first()
        fun replace(first: RecordedStroke) = raw.copy(strokes = listOf(first))
        val sample = person.samples.first()
        val invalid = listOf(
            raw.copy(schema_version = 2), raw.copy(camera = "other"), raw.copy(visit_id = "other"),
            raw.copy(path_version = "old"), raw.copy(recording_id = "another"), raw.copy(expires_at = "later"),
            raw.copy(duration_ms = 6400), raw.copy(review_at = "later"), raw.copy(strokes = null),
            raw.copy(parts = raw.parts.reversed()), raw.copy(gaps = emptyList()),
            raw.copy(gaps = listOf(listOf(2000, 2400))), raw.copy(parts = listOf(emptyList())),
            replace(person.copy(anchor_ms = 0)), replace(person.copy(member_id = "preview")),
            replace(person.copy(anchor_id = "preview")), replace(person.copy(label = "animal")),
            replace(person.copy(samples = emptyList())), replace(person.copy(samples = person.samples.reversed())),
            replace(person.copy(samples = person.samples + strokes.last().samples)),
            replace(person.copy(samples = listOf(sample.copy(end_ms = 2001)))),
            replace(person.copy(samples = listOf(sample.copy(detail = "car")))),
            replace(person.copy(samples = listOf(sample.copy(score = Float.NaN)))),
            replace(person.copy(samples = listOf(sample.copy(box = listOf(1f, 0f, .25f, .25f))))),
        )
        invalid.forEach { assertThrows(IllegalArgumentException::class.java) { it.check(visit, true, true) } }
        assertThrows(IllegalArgumentException::class.java) { raw.check(visit, false, false) }
    }
}
