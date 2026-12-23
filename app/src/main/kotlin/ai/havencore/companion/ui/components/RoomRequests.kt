package ai.havencore.companion.ui.components

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*

internal data class RoomTarget(
    val area: String, val room: String, val id: String, val name: String,
    val power: Boolean? = null, val temperature: String? = null,
)

private fun temperature(value: String, unit: String?) =
    if (value.toDoubleOrNull()?.isFinite() == true && unit in setOf("°C", "°F", "°", "K")) "$value $unit" else null

internal fun HomeEntity.requestTarget(): RoomTarget? {
    val areaId = area_id ?: return null
    val room = area ?: return null
    val power = if (domain == "light" && canChange && power_control) state == "on" else null
    val reading = if (domain == "sensor") temperature(state, unit) else null
    if (power == null && reading == null) return null
    return RoomTarget(areaId, room, entity_id, title, power, reading)
}

internal fun Reading.requestTarget(room: Dashboard): RoomTarget? {
    // Published kiosks have a separate resolver over the complete tile document.
    if (unavailable || room.dashboard != null) return null
    val power = if (domain == "light" && command(room)?.power != null) state == "on" else null
    val reading = when (domain) {
        "sensor" -> temperature(state, unit)
        "climate" -> current?.let { temperature(it.toString(), unit) }
        else -> null
    }
    if (power == null && reading == null) return null
    return RoomTarget(room.area_id, room.room, entity_id, name, power, reading)
}

internal enum class RoomIntent(val title: Int, val power: Boolean?) {
    On(S.request_on, true), Off(S.request_off, false), Temperature(S.request_temp, null),
}

internal data class RoomRequest(val intent: RoomIntent, val destination: String? = null) {
    fun choices(source: String?, targets: List<RoomTarget>): List<RoomTarget> = targets.filter {
        // An unknown or ambiguous explicit name must never fall back to the source.
        val matches = if (destination != null) it.room.equals(destination, true) || it.area == destination
            else source == null || source == it.area
        matches && (intent.power == null) == (it.temperature != null)
    }

    companion object {
        fun parse(text: String): RoomRequest? {
            val parts = text.trim().trimEnd('?', '.').replace('’', '\'').split(Regex("(?i) +in +"), limit = 2)
            val intent = when (parts.first().lowercase()) {
                "turn on the lights", "turn on lights" -> RoomIntent.On
                "turn off the lights", "turn off lights" -> RoomIntent.Off
                "what's the temperature", "what is the temperature", "temperature" -> RoomIntent.Temperature
                else -> return null
            }
            return RoomRequest(intent, parts.getOrNull(1))
        }
    }
}

/** Local only. Both entry points supply a paired snapshot, never chat labels or a saved session. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RoomRequests(source: String?, targets: List<RoomTarget>, wide: Boolean = false, shared: Boolean = false,
    editing: (Boolean) -> Unit = {}, change: (RoomTarget, Boolean, Boolean) -> Unit) {
    if (targets.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    if (wide) TextButton({ open = true }, Modifier.heightIn(min = Layout.TouchTarget)) {
        Icon(Icons.Rounded.QuestionAnswer, null)
        Spacer(Modifier.width(Space.sm))
        Text(label(S.request_title))
    } else IconButton({ open = true }, Modifier.size(Layout.TouchTarget)) {
        Icon(Icons.Rounded.QuestionAnswer, label(S.request_title))
    }
    if (!open) return
    val report by rememberUpdatedState(editing)
    DisposableEffect(Unit) {
        report(true)
        onDispose { report(false) }
    }
    var query by remember { mutableStateOf("") }
    val request = RoomRequest.parse(query)
    val choices = request?.choices(source, targets).orEmpty()
    val area = targets.firstOrNull { it.area == source }
    ModalBottomSheet(onDismissRequest = { open = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), sheetMaxWidth = Layout.ReadingWidth) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Space.xl).padding(bottom = Space.xl),
            verticalArrangement = Arrangement.spacedBy(Space.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label(S.request_title), Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge)
                IconButton({ open = false }) { Icon(Icons.Rounded.Close, label(S.home_close)) }
            }
            Text(if (area != null) label(if (shared) S.request_only else S.request_here, area.room) else label(S.request_choose),
                color = MaterialTheme.colorScheme.secondary)
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(label(S.request_title)) }, shape = MaterialTheme.shapes.large,
                trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) {
                    Icon(Icons.Rounded.Clear, label(S.request_clear))
                } })
            if (request == null) {
                if (query.isNotBlank()) Text(label(S.request_hint), style = MaterialTheme.typography.bodyMedium)
                RoomIntent.entries.forEach { intent ->
                    val phrase = label(intent.title)
                    HavenOutlinedButton({ query = phrase }, Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)) {
                        Text(phrase)
                    }
                }
            } else {
                when {
                    choices.isEmpty() -> Banner(BannerSeverity.Info, label(S.request_none))
                    choices.distinctBy { it.area }.size > 1 || source == null && request.destination == null ->
                        Text(label(S.request_which_room), style = MaterialTheme.typography.titleMedium)
                    choices.size > 1 -> Text(label(S.request_which), style = MaterialTheme.typography.titleMedium)
                }
                choices.forEach { target ->
                    HorizontalDivider()
                    Text(label(S.room_metadata, target.room, target.name), style = MaterialTheme.typography.titleMedium)
                    Text(label(S.room_metadata, target.area, target.id), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary)
                    val on = request.intent.power
                    if (on == null) Text(target.temperature.orEmpty(), style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary)
                    else if (on == target.power) Text(label(if (on) S.room_on else S.room_off))
                    else HavenButton({
                        open = false
                        change(target, on, source != null && request.destination == null)
                    }, Modifier.fillMaxWidth().heightIn(min = Layout.TouchTarget)) {
                        Text(label(S.room_metadata, label(if (on) S.room_turn_on else S.room_turn_off), target.name))
                    }
                }
            }
        }
    }
}
