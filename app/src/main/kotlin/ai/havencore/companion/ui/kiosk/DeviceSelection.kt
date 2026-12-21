package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.pairing.*

internal const val TileLimit = 64

// The catalog contains capabilities, never live values. Keep every channel individually selectable.
internal val CatalogEntry.domain get() = entity_id.substringBefore('.')
private val supported = setOf(
    "light", "climate", "sensor", "binary_sensor", "weather", "automation", "media_player", "fan", "switch",
)
internal val CatalogEntry.selectable get() = available && domain in supported

internal val CatalogEntry.controls get() =
    if (selectable) displayActions(domain).filter { it in actions } else emptyList()

internal fun CatalogEntry.metadata() = Reading(
    entity_id, name, if (available) "unknown" else "unavailable", unit = unit, device_name = device_name,
    area_id = area_id, area_name = area_name, device_class = device_class, camera_mode = camera_mode,
)

internal fun Catalog.channels(): List<CatalogEntry> = entities
    .filter { it.domain in supported }
    .groupBy { it.device_id ?: it.entity_id }
    .values.map { rows ->
        rows.sortedWith(compareBy<CatalogEntry> {
            when {
                it.device_class == "battery" -> 2
                it.domain in setOf("sensor", "binary_sensor") -> 1
                else -> 0
            }
        }.thenBy { it.name.lowercase() })
    }.sortedBy { (it.first().device_name ?: it.first().name).lowercase() }.flatten()

internal fun CatalogEntry.matches(query: String, room: String?, type: String?, typeName: String): Boolean =
    (room == null || room == area_id.orEmpty()) && (type == null || type == domain) &&
        listOfNotNull(entity_id, name, device_name, area_name, device_class, typeName, unit)
            .any { it.contains(query.trim(), ignoreCase = true) }

/** Add all eligible IDs or none. Keep every existing span, gap and saved grid width. */
internal fun LayoutDocument.select(rows: List<CatalogEntry>, include: Boolean): LayoutDocument {
    val ids = rows.filter { it.domain in supported }.mapTo(mutableSetOf()) { it.entity_id }
    if (!include) return copy(tiles = tiles.filterNot { it.entity_id in ids })
    val existing = access
    val additions = rows.filter { it.selectable && it.entity_id !in existing }.distinctBy { it.entity_id }
    if (additions.isEmpty() || tiles.size + additions.size > TileLimit) return this
    val keys = tiles.firstOrNull()?.grids?.keys ?: setOf("1", "2", "3", "4")
    val combined = copy(tiles = tiles + additions.map { Tile(it.entity_id, emptyMap()) })
    val devices = combined.devices(additions.map { it.metadata() }, "")
    val placements = keys.associateWith { placeTiles(devices, it.toInt(), filtered = false, adding = true) }
    return combined.copy(tiles = combined.tiles.map { tile ->
        if (tile.entity_id in existing) tile else tile.copy(grids = placements.mapValues { it.value.getValue(tile.entity_id) })
    })
}

/** Plan a single camera placement before requesting a receipt. A fragmented grid
 * can have space for another sensor but no two adjacent rows for a camera. */
internal fun LayoutDocument.addCamera(camera: CatalogEntry): LayoutDocument? {
    require(camera.streamable && camera.entity_id !in access)
    if (tiles.size >= TileLimit) return null
    val grids = (tiles.firstOrNull()?.grids?.keys ?: setOf("1", "2", "3", "4")).associateWith { key ->
        val columns = key.toInt()
        val used = Occupancy(columns)
        for (tile in tiles) if (!used.reserve(tile.entity_id, tile.grids.getValue(key))) return null
        val width = minWidth(camera.entity_id, columns)
        used.free(width, TileKind.Camera.rows) ?: used.free(width, minHeight(camera.entity_id)) ?: return null
    }
    return copy(tiles = tiles + Tile(camera.entity_id, grids, listOf("stream")))
}

internal fun CatalogEntry?.permits(tile: Tile) = this != null && selectable && entity_id == tile.entity_id &&
    tile.actions.distinct() == tile.actions && controls.containsAll(tile.actions)
