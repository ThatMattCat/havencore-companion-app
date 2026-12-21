package ai.havencore.companion.pairing

import kotlinx.serialization.Serializable
import java.time.Instant

/** Keep editor authority in memory, scoped to the display that received it. */
internal class EditorGrant(saved: Pairing, private val token: String, val expiresAt: Instant) {
    private val origin = saved.origin
    private val pairingId = saved.id

    fun header(saved: Pairing): String {
        check(origin == saved.origin && pairingId == saved.id && expiresAt.isAfter(Instant.now()))
        return token
    }
}

@Serializable internal data class Catalog(val areas: Map<String, String>, val entities: List<CatalogEntry>)

@Serializable internal data class CatalogEntry(
    val entity_id: String, val name: String, val available: Boolean, val actions: List<String>,
    val device_id: String? = null, val device_name: String? = null,
    val area_id: String? = null, val area_name: String? = null,
    val device_class: String? = null, val unit: String? = null,
    val camera_mode: String? = null,
)

internal val cameraId = Regex("""camera\.[a-z0-9_]{1,248}""")
internal val CatalogEntry.streamable get() = cameraId.matches(entity_id) && available &&
    camera_mode == "stream" && actions == listOf("stream")

@Serializable internal data class CameraSelection(val entity_id: String, val revision: Long)

@Serializable internal data class Cell(val x: Int, val y: Int, val width: Int, val height: Int)

@Serializable internal data class Tile(
    val entity_id: String, val grids: Map<String, Cell>, val actions: List<String> = emptyList(),
    val label: String? = null, val precision: Int? = null,
)

@Serializable internal data class LayoutDocument(
    val tiles: List<Tile>, val version: Int = 1, val header: String = "compact",
) {
    init {
        require(version == 1 && header in setOf("compact", "thin", "scenic"))
        require(tiles.size <= 64 && tiles.distinctBy { it.entity_id }.size == tiles.size)
    }

    val access get() = tiles.associate { it.entity_id to it.actions }
}

@Serializable internal data class Publication(
    val assignment: String?, val area_id: String, val revision: Long, val dashboard: LayoutDocument,
)

@Serializable internal data class Published(
    val pairing_id: String, val assignment: String, val revision: Long, val dashboard: LayoutDocument,
)
