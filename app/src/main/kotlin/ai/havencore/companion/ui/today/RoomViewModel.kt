package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.data.SettingsRepository
import ai.havencore.companion.pairing.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant

internal data class RoomState(
    val inventory: RoomInventory? = null,
    val fetched: Instant? = null,
    val loading: Boolean = false,
    val pending: String? = null,
    val error: Int? = null,
    val result: Int? = null,
    val target: String? = null,
) {
    val busy get() = loading || pending != null
    val writable get() = !busy && error == null
}

internal class RoomViewModel(
    private val origin: String,
    private val id: String,
    private val pairing: PairingController,
    private val settings: SettingsRepository,
) : ViewModel() {
    var state by mutableStateOf(RoomState())
        private set
    val favorites = settings.favorites(id)

    fun favorite(entity: HomeEntity) {
        viewModelScope.launch { settings.toggleFavorite(id, entity.entity_id) }
    }

    fun refresh() = request(null)

    fun dismissResult() {
        if (!state.busy) state = state.copy(result = null, target = null)
    }

    fun change(entity: HomeEntity, on: Boolean, level: Int? = null, fromRoom: Boolean? = null) {
        if (!state.writable || !entity.canChange || entity !in state.inventory?.entities.orEmpty()) return
        if (level != null && (!on || !entity.adjustable || level !in 1..100)) return
        if (level == null && !entity.power_control) return
        val desired = if (on) "on" else "off"
        if (desired == entity.state && (level == null || level == entity.level)) return
        request(HomeCommand(entity.entity_id, entity.updated!!, desired,
            expected_area = entity.area_id.takeIf { fromRoom != null },
            local_room = fromRoom == true,
            brightness_pct = level.takeIf { entity.domain == "light" },
            percentage = level.takeIf { entity.domain == "fan" }))
    }

    // One operation at a time, including across rotation. Only a read can be retried.
    private fun request(command: HomeCommand?) {
        if (state.busy) return
        val before = state
        state = before.copy(loading = command == null, pending = command?.entity_id,
            error = null, result = null, target = command?.entity_id)
        viewModelScope.launch {
            state = try {
                withContext(Dispatchers.IO) {
                    if (settings.wallDisplayEnabledFlow.first() ||
                        httpsOrigin(settings.configFlow.first().baseUrl) != origin) throw RoomError(401)
                    if (command == null) {
                        RoomState(pairing.rooms(origin, id), Instant.now())
                    } else {
                        val response = pairing.change(origin, id, command)
                        val inventory = checkNotNull(before.inventory)
                        val updated = inventory.entities.map {
                            if (it.entity_id != command.entity_id) it
                            else response.entity.copy(area_id = it.area_id, area = it.area)
                        }
                        val message = when {
                            command.confirmedBy(response) -> S.room_confirmed
                            response.outcome == "changed" -> S.room_changed
                            else -> S.room_unconfirmed
                        }
                        before.copy(inventory = inventory.copy(entities = updated),
                            result = message, target = command.entity_id)
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                when ((e as? RoomError)?.status) {
                    401 -> RoomState(error = S.room_revoked)
                    403 -> RoomState(error = S.room_denied)
                    404 -> if (command == null) RoomState(error = S.room_old_agent)
                        else before.copy(error = S.room_missing, result = null)
                    503 -> if (command == null) RoomState(error = S.room_config)
                        else before.copy(error = S.room_uncertain, result = null)
                    else -> before.copy(result = null,
                        error = if (command == null) S.room_offline else S.room_uncertain)
                }
            }
        }
    }
}
