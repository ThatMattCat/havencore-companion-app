package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import android.content.Context
import java.util.Locale

/** The locked document is the entire vocabulary. Never consult the editor, filtered grid or phone. */
internal fun Context.requestTiles(room: Dashboard): List<DeviceTile> =
    checkNotNull(room.dashboard).let { layout ->
        layout.copy(tiles = layout.tiles.filterNot { it.entity_id.startsWith("camera.") })
            .devices(room.entities.filterNot { it.domain == "camera" }, getString(S.grid_unnamed), ::measurementName)
    }

private val spaces = Regex("\\s+")
private fun String.words() = lowercase().replace('·', ' ').trim().replace(spaces, " ")

private val power = Regex("turn (on|off) (.+)")
private val trailingPower = Regex("turn (.+) (on|off)( in .+| here)?")
private val setting = Regex("""set (.+) to (-?\d{1,3}(?:\.\d+)?) *(%|percent|degrees?)?( in .+| here)?""")
private val types = mapOf(
    "light" to "light", "lights" to "light", "fan" to "fan", "fans" to "fan",
    "switch" to "switch", "switches" to "switch", "thermostat" to "climate", "thermostats" to "climate",
)

private data class Request(
    val subject: String, val area: String? = null, val on: Boolean? = null,
    val level: Int? = null, val levelAction: String? = null,
    val direction: Int? = null, val target: Double? = null,
) {
    val read = on == null && level == null && direction == null && target == null
    val all = subject.startsWith("all ")
    val name = subject.removePrefix("all ").removePrefix("the ")
    val domain = types[name]

    fun command(item: DeviceTile, room: Dashboard): DisplayCommand? {
        val row = item.row
        val command = when {
            on != null -> row.command(room)?.takeIf { it.power == on }
            level != null && (levelAction == null || levelAction in item.controls) -> row.levelCommand(room, level)
            direction != null -> row.command(room, direction)?.takeIf { it.target != null }
            target != null -> listOf(-1, 1).mapNotNull { row.command(room, it) }.singleOrNull { it.target == target }
            else -> null
        }
        return command?.copy(expected_area = row.area_id.orEmpty())
    }

    fun reason(item: DeviceTile): Int? = when {
        item.row.unavailable -> null
        read -> if (item.writable) null else S.grid_view
        on != null && item.row.state == (if (on) "on" else "off") -> S.selene_already
        level != null && item.row.level == level || target != null && item.row.target == target -> S.selene_already
        !item.writable -> S.grid_view
        else -> S.selene_unsupported
    }
}

private fun parseRequest(text: String): Request {
    val phrase = text.words().trimEnd('!', '.', '?').replace('’', '\'')
        .removePrefix("hey selene, ").removePrefix("hey selene ")
    fun request(subject: String): Request {
        val name = subject.substringBeforeLast(" in ").removeSuffix(" here").removePrefix("the ")
        val area = when {
            " in " in subject -> subject.substringAfterLast(" in ").removePrefix("the ")
            subject.endsWith(" here") -> "here"
            else -> null
        }
        return Request(name, area)
    }
    power.matchEntire(phrase)?.let { return request(it.groupValues[2]).copy(on = it.groupValues[1] == "on") }
    trailingPower.matchEntire(phrase)?.let {
        val (name, state, location) = it.destructured
        return request(name + location).copy(on = state == "on")
    }
    if (phrase.startsWith("raise ") || phrase.startsWith("lower ")) {
        return request(phrase.substringAfter(' ')).copy(direction = if (phrase.startsWith("raise ")) 1 else -1)
    }
    setting.matchEntire(phrase)?.let {
        val (device, value, unit, location) = it.destructured
        val change = request(device + location)
        val name = change.subject
        if (unit == "%" || unit == "percent") {
            val percent = value.toIntOrNull() ?: return request("")
            val action = when {
                name.endsWith(" brightness") || name.startsWith("brightness of ") -> "brightness"
                name.endsWith(" speed") || name.startsWith("speed of ") -> "speed"
                else -> null
            }
            val subject = if (action == null) name else name.removePrefix("$action of ").removeSuffix(" $action")
            return change.copy(subject = subject, level = percent, levelAction = action)
        }
        return change.copy(target = value.toDouble())
    }
    val subject = phrase.removePrefix("what's ").removePrefix("what is ").removePrefix("check ")
        .removePrefix("the ").removePrefix("status of ")
    if (!subject.startsWith("is ")) return request(subject)
    val check = request(subject.drop(3).removeSuffix(" on").removeSuffix(" off"))
    return check.copy(subject = check.subject.removeSuffix(" on").removeSuffix(" off"))
}

internal data class RequestItem(val device: DeviceTile, val command: DisplayCommand?, val note: Int?) {
    val id get() = device.row.entity_id
}

internal data class DashboardReview(
    val pairing: String, val assignment: String, val revision: Long,
    val items: List<RequestItem>, val bulk: Boolean, val read: Boolean,
) {
    val commands = items.mapNotNull { it.command }

    fun current(state: DisplayState): Boolean {
        val room = state.room ?: return false
        if (state.pending != null || state.connection != Connection.Online || room.pairing_id != pairing ||
            room.assignment != assignment || room.revision != revision) return false
        val layout = room.dashboard ?: legacyLayout(state.favorites)
        return items.all { choice ->
            layout.tiles.singleOrNull { it.entity_id == choice.id } == choice.device.tile &&
                room.entities.singleOrNull { it.entity_id == choice.id } == choice.device.row
        }
    }
}

/** Model output is a proposal. Do not parse words in a spoken answer as commands. */
internal fun Context.conversationAnswer(reply: DisplayReply, state: DisplayState): VoiceAnswer {
    val room = checkNotNull(state.room)
    reply.answer?.let { return VoiceAnswer(null, it) }
    val commands = reply.commands
    val layout = room.dashboard ?: legacyLayout(state.favorites)
    val devices = layout.devices(state.favorites, getString(S.grid_unnamed), ::measurementName)
    val items = commands.map { command ->
        val device = devices.single { it.row.entity_id == command.entity_id }
        check(state.allows(listOf(command)))
        if (room.dashboard != null) check(command.expected_area == device.row.area_id.orEmpty())
        RequestItem(device, command, null)
    }
    check(items.isNotEmpty() && items.distinctBy { it.id }.size == items.size)
    val bulk = reply.together && commands.size > 1
    if (bulk) check(state.allows(commands))
    val review = DashboardReview(room.pairing_id, room.assignment, room.revision, items, bulk, read = false)
    val caption = when {
        bulk -> S.selene_review_all
        items.size > 1 -> S.selene_which
        else -> S.selene_review
    }
    return VoiceAnswer(null, getString(caption), review = review)
}

/** Explicit names search the whole selection. Unqualified categories keep the room default.
 * Only an explicit "all" plus a device type can propose a multi-device change. */
internal fun Context.reviewRequest(text: String, room: Dashboard, selectedId: String? = null): DashboardReview {
    val request = if (selectedId == null) parseRequest(text) else Request("")
    val tiles = requestTiles(room)
    val area = request.area
    val located = tiles.filter {
        val row = it.row
        when (area) {
            null -> true
            "here", "this room" -> row.area_id == room.area_id
            "unassigned" -> row.area_id == null
            else -> area.isNotBlank() && (row.area_name?.words() == area || row.area_id?.words() == area)
        }
    }
    val items = located.mapNotNull { item ->
        val row = item.row
        val named = listOf(item.title, item.tile.label, row.device_name, row.name, row.entity_id)
            .any { it?.words() == request.name }
        val category = when {
            request.domain != null -> request.domain == row.domain
            request.name == "temperature" -> item.kind == TileKind.Temperature ||
                item.kind == TileKind.Climate || item.kind == TileKind.Weather
            else -> request.read && measurementName(row.device_class)?.words() == request.name
        }
        val matches = when {
            selectedId != null -> row.entity_id == selectedId
            request.name.isBlank() -> false
            request.all -> request.domain != null && category
            request.domain != null || request.name == "temperature" -> category && (area != null || row.area_id == room.area_id)
            else -> named || category && (area != null || row.area_id == room.area_id)
        }
        if (!matches) return@mapNotNull null
        val command = if (selectedId == null) request.command(item, room)
            else row.command(room)?.copy(expected_area = row.area_id.orEmpty())
        RequestItem(item, command, if (command == null) request.reason(item) else null)
    }
    // Even an explicit bulk request cannot silently combine two places with the same name.
    val ambiguousArea = area != null && located.map { it.row.area_id }.distinct().size > 1
    return DashboardReview(room.pairing_id, room.assignment, room.revision, items,
        request.all && request.on != null && !ambiguousArea, request.read)
}

private fun DeviceTile.quantity(): Measurement? {
    if (row.unavailable) return null
    return reading ?: row.current?.let { measurement(it.toBigDecimal(), row.unit, "temperature", tile.precision) }
}

/** Only fixed phrases and formatted numbers with known units may go to speech synthesis. */
internal fun Context.dashboardAnswer(text: String, state: DisplayState): VoiceAnswer {
    val review = reviewRequest(text, checkNotNull(state.room))
    val match = review.items.singleOrNull()?.device
    val caption = when {
        review.items.isEmpty() -> getString(S.selene_no_match)
        review.bulk && review.commands.isNotEmpty() -> getString(S.selene_review_all)
        review.items.size > 1 -> getString(if (review.read) S.selene_many else S.selene_which)
        review.commands.isNotEmpty() -> getString(S.selene_review)
        match == null || match.row.unavailable -> getString(S.room_unavailable)
        !review.read -> getString(checkNotNull(review.items.single().note))
        else -> {
            val amount = match.quantity()
            val spoken = amount?.let { describeQuantity(it, Locale.US) }
            when {
                spoken != null && spoken.matches(Regex("""[\p{L}\d .,-]{1,100}""")) ->
                    spoken.replace(Regex("-(?=[0-9])"), getString(S.selene_minus, "")).replace('-', ' ')
                match.row.domain in setOf("light", "switch", "fan") && match.row.state in setOf("on", "off") ->
                    getString(if (match.row.state == "on") S.room_on else S.room_off)
                else -> getString(S.selene_report)
            }
        }
    }
    return VoiceAnswer(null, caption, understood = review.items.isNotEmpty(), review = review)
}
