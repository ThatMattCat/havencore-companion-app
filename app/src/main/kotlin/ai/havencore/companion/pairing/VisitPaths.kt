package ai.havencore.companion.pairing

import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant

@Serializable
internal data class VisitPosition(val ms: Int, val x: Double, val y: Double, val start: Boolean)

@Serializable
internal data class MemberPath(
    val member_id: String, val anchor_id: String, val simplified: Boolean, val points: List<VisitPosition>,
) {
    fun clipOffset(anchor: VisitObservation, point: VisitPosition, item: VisitEvidence): Long? {
        if (!item.clip || item.expired || item.member_id != member_id || anchor.id != anchor_id ||
            anchor.member_id != member_id || point !in points) return null
        val start = Instant.parse(item.start_at)
        val at = Instant.parse(anchor.observed_at).plusMillis(point.ms.toLong())
        if (at < start || at >= Instant.parse(item.end_at)) return null
        return Duration.between(start, at).toMillis()
    }
}

@Serializable
internal data class VisitPaths(
    val schema_version: Int, val camera: String, val visit_id: String, val path_version: String,
    val items: List<MemberPath>, val next: String?,
) {
    fun check(visit: VisitDetail, after: String?) {
        require(schema_version == 1 && camera == visit.camera && visit_id == visit.visit_id)
        require(path_version == visit.path_version && items.size <= 16)
        require(next == null || items.size == 16 && next == items.last().member_id)
        val anchors = visit.observations.associateBy { it.id }
        var previous = after
        for (path in items) {
            val row = requireNotNull(anchors[path.anchor_id])
            require(row.kind == "object" && row.member_id == path.member_id)
            previous?.let { require(path.member_id > it) }
            previous = path.member_id
            require(path.points.size in 1..128 && path.points.first().start)
            var last = -1
            for (point in path.points) {
                require(point.ms > last && point.x in 0.0..1.0 && point.y in 0.0..1.0)
                last = point.ms
            }
        }
    }
}
