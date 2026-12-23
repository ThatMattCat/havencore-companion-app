package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R
import ai.havencore.companion.net.StudioHttpError
import ai.havencore.companion.pairing.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.*
import java.time.Instant

internal enum class Connection { Checking, Setup, Waiting, Online, Offline, Revoked, Locked }

internal data class RequestProgress(val total: Int, val confirmed: Int = 0)

internal data class DisplayState(
    val connection: Connection = Connection.Checking,
    val room: Dashboard? = null,
    val order: List<String> = emptyList(),
    val pending: String? = null,
    val notice: Int? = null,
    val reportFor: String? = null,
    val pairingId: String? = null,
    val origin: String? = null,
    val layoutId: String? = room?.assignment,
    val preferences: DisplayPreferences = DisplayPreferences(),
    val syncFailed: Boolean = false,
    val publication: PublicationOutcome? = null,
    val progress: RequestProgress? = null,
) {
    val favorites: List<Reading> get() {
        val rows = room?.entities?.associateBy { it.entity_id }.orEmpty()
        return order.mapNotNull(rows::get)
    }

    /** Reconstruct from current grants and values, both before showing a proposal and at the tap. */
    fun allows(commands: List<DisplayCommand>): Boolean {
        val room = room ?: return false
        if (connection != Connection.Online || pending != null || commands.isEmpty()) return false
        if (commands.distinctBy { it.entity_id }.size != commands.size) return false
        if (commands.size > 1 && commands.any {
                it.expected_area == null || it.power == null || it.power != commands.first().power ||
                    it.entity_id.substringBefore('.') != commands.first().entity_id.substringBefore('.')
            }) return false
        val rows = favorites
        return commands.all { command ->
            val row = rows.singleOrNull { it.entity_id == command.entity_id } ?: return false
            if (command.expected_area != null && (room.dashboard == null || command.expected_area != row.area_id.orEmpty())) return false
            val action = command.copy(expected_area = null)
            val level = action.speed ?: action.brightness
            if (level != null) action == row.levelCommand(room, level)
            else action == row.command(room, 1) || action == row.command(room, -1)
        }
    }
}

/** Main thread. Polling and Retry can fetch snapshots but never repeat a write. */
internal class DisplayController(
    val store: DisplayStore,
    private val api: PairingApi = PairingApi(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    val decoder: (android.content.Context) -> CameraDecoder = ::HlsCameraDecoder,
) {
    val cameraAudio = CameraAudio()
    private var snapshot by mutableStateOf(DisplayState())
    var state: DisplayState
        get() = snapshot
        private set(value) {
            snapshot = value
            if (editing && draft?.current(value) != true) resetDraft()
        }
    var claiming by mutableStateOf(false)
        private set
    var claimError by mutableStateOf<Int?>(null)
        private set
    private var foreground: Any? = null
    var session by mutableStateOf(Any())
        private set
    private var operation: Job? = null
    private var timer: Job? = null

    private var editing = false
    var draft by mutableStateOf<OwnerDraft?>(null)
        private set

    private fun resetDraft() {
        draft?.close()
        draft = if (editing && state.pending == null &&
            state.connection in listOf(Connection.Waiting, Connection.Online)) OwnerDraft(state, ::releaseEditor) else null
    }

    fun beginEditing() {
        editing = true
        resetDraft()
    }

    fun endEditing() {
        editing = false
        resetDraft()
    }

    private fun releaseEditor(grant: EditorGrant) {
        // Local relock never waits for the network. The server also expires lost sessions.
        scope.launch(Dispatchers.IO) {
            runCatching { store.pairing()?.let { api.closeEditor(it, grant) } }
        }
    }

    suspend fun loadCatalog(owner: OwnerDraft) {
        withEditor(owner) { owner.loadCatalog(api, it, scope) }
    }

    suspend fun camera(owner: OwnerDraft, choice: CatalogEntry?) {
        withEditor(owner) { owner.camera(api, it, choice) }
    }

    private suspend fun withEditor(owner: OwnerDraft, action: suspend (Pairing) -> Unit) {
        val saved = withContext(Dispatchers.IO) { checkNotNull(store.pairing()) }
        check(owner === draft && owner.current(state))
        try {
            action(saved)
        } catch (e: RoomError) {
            if (owner === draft && e.status == 401) revoke(saved.id)
            if (owner === draft && e.status == 409) refresh()
            throw e
        }
    }

    private suspend fun revoke(pairingId: String) {
        if (operation !== currentCoroutineContext()[Job]) operation?.cancel()
        val current = session
        state = DisplayState(Connection.Checking)
        withContext(NonCancellable + Dispatchers.IO) { runCatching { store.replace(pairingId, null) } }
        if (foreground != null && current === session) state = DisplayState(Connection.Revoked)
    }

    // Consume the draft once. Even a lost response may have committed.
    // Only GET may enable commands again, using the authoritative layout.
    fun publish(owner: OwnerDraft): Publication {
        check(owner === draft && foreground != null)
        val publication = owner.publication(state)
        val grant = owner.takeGrant()
        operation?.cancel()
        state = DisplayState(Connection.Checking, pairingId = state.pairingId, origin = state.origin)
        request(publication = publication)
        if (grant != null) operation?.invokeOnCompletion { releaseEditor(grant) } ?: releaseEditor(grant)
        return publication.body
    }

    fun resume(owner: Any) {
        endEditing()
        operation?.cancel()
        timer?.cancel()
        foreground = owner
        session = Any()
        state = DisplayState()
        refresh()
        timer = scope.launch {
            while (isActive) {
                delay(15_000)
                if (state.connection !in listOf(Connection.Setup, Connection.Revoked, Connection.Locked)) refresh()
            }
        }
    }

    fun pause(owner: Any) {
        if (foreground !== owner) return
        endEditing()
        foreground = null
        timer?.cancel()
        operation?.cancel()
        state = DisplayState()
    }

    fun enroll(origin: String, label: String, invitation: String) {
        if (foreground == null || claiming || state.connection !in listOf(Connection.Setup, Connection.Revoked)) return
        claiming = true
        claimError = null
        // Persist the one-use response even if Android recreates the activity during enrollment.
        scope.launch {
            claimError = try {
                withContext(Dispatchers.IO) {
                    store.replace(null, api.enrollDisplay(origin, label, invitation))
                }
                null
            } catch (_: Denied) {
                R.string.display_denied
            } catch (_: Exception) {
                R.string.display_uncertain
            }
            claiming = false
            if (foreground != null) refresh()
        }
    }

    // Ignore a racing poll even when the dismissal receipt was lost.
    private val dismissed = mutableMapOf<String, Instant>()

    fun isDismissed(event: RoomAlert): Boolean {
        dismissed.values.removeAll { it <= Instant.now() }
        return event.receipt in dismissed
    }

    fun dismiss(api: DisplayAlertApi, event: RoomAlert) {
        dismissed[event.receipt] = event.end
        scope.launch { runCatching { api.dismiss(event) } }
    }

    fun alerts(room: Dashboard): DisplayAlertApi {
        val snapshot = checkNotNull(store.snapshot())
        check(snapshot.pairing.id == room.pairing_id && snapshot.assignment == room.assignment)
        check(room.alerts && snapshot.preferences.alerts || room.camera_alerts && snapshot.preferences.cameraAlerts)
        return api.alerts(snapshot.pairing, room.assignment)
    }

    suspend fun stream(room: Dashboard, id: String): CameraStream {
        val current = session
        val snapshot = withContext(Dispatchers.IO) { checkNotNull(store.snapshot()) }
        val latest = checkNotNull(state.room)
        check(session === current && foreground != null && !editing && store.active.value &&
            latest.pairing_id == room.pairing_id && latest.assignment == room.assignment &&
            latest.revision == room.revision && latest.canStream(id, state.preferences))
        return api.stream(snapshot, latest, id)
    }

    suspend fun converse(before: DisplayState, text: String, history: List<Exchange>): DisplayReply {
        val current = session
        val room = checkNotNull(before.room)
        val snapshot = withContext(Dispatchers.IO) { checkNotNull(store.snapshot()) }
        check(session === current && foreground != null && !editing && store.active.value &&
            snapshot.pairing.id == room.pairing_id && snapshot.pairing.origin == before.origin &&
            snapshot.assignment == room.assignment && snapshot.revision == room.revision &&
            snapshot.preferences.voice && snapshot.preferences.onlineAnswers == before.preferences.onlineAnswers &&
            state.room == room && state.order == before.order && state.pending == null && room.voice_chat)
        val selection = before.favorites.filterNot { it.domain == "camera" }.map { it.entity_id }
        return try {
            api.converse(snapshot.pairing, DisplayQuestion(room.assignment, room.revision, selection, text,
                history, before.preferences.onlineAnswers))
        } catch (e: StudioHttpError) {
            if (current === session && e.code in listOf(401, 403, 409)) accessDenied(room, e.code)
            throw e
        }
    }

    fun accessDenied(room: Dashboard, status: Int) {
        val latest = state.room ?: return
        if (latest.pairing_id != room.pairing_id || latest.assignment != room.assignment ||
            latest.revision != room.revision || editing) return
        // A camera-specific refusal can leave the rest of the dashboard usable.
        // A stale revision or pairing invalidates all current surfaces immediately.
        if (status == 401) {
            scope.launch { revoke(room.pairing_id) }
            return
        }
        if (status == 409) {
            operation?.cancel()
            operation = null
            state = DisplayState(Connection.Checking)
        }
        refresh()
    }

    fun receiver(id: String, assignment: String): RoomAudioApi {
        val snapshot = checkNotNull(store.snapshot())
        check(snapshot.pairing.id == id && snapshot.assignment == assignment && snapshot.preferences.audio.enabled)
        return api.roomAudio(snapshot.pairing)
    }

    fun refresh() = request()

    fun change(command: DisplayCommand) = changeAll(listOf(command))

    fun changeAll(commands: List<DisplayCommand>) {
        if (editing || !state.allows(commands)) return
        request(commands.toList())
    }

    private fun request(
        commands: List<DisplayCommand> = emptyList(), publication: PublishRequest? = null,
        interrupted: RequestProgress? = null,
    ) {
        val command = commands.firstOrNull()
        if (foreground == null || claiming || state.pending != null || !store.active.value) return
        if (operation?.isActive == true) {
            if (command == null) return
            operation?.cancel() // A tap supersedes a poll. The server checks the displayed revision.
        }
        val power = (foreground as? KioskWindow)?.reading ?: PowerReading()
        val before = state
        var progress = if (command?.expected_area != null) RequestProgress(commands.size) else interrupted
        if (command != null) state = before.copy(pending = command.entity_id, notice = null, progress = progress)
        operation = scope.launch {
            val snapshot = try {
                withContext(Dispatchers.IO) { store.snapshot() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state = DisplayState(Connection.Locked)
                return@launch
            }
            if (snapshot == null) {
                state = DisplayState(Connection.Setup)
                return@launch
            }
            val saved = snapshot.pairing
            val blank = DisplayState(pairingId = saved.id, origin = saved.origin, progress = interrupted)
            // Keep a definite refusal through a failed readback, including an
            // unassigned tablet whose ordinary display GET returns 403.
            var refusal = before.publication?.takeIf { before.connection == Connection.Offline && editing }
            state = try {
                withContext(Dispatchers.IO) {
                    if (command == null) {
                        if (publication != null) {
                            check(saved.id == before.pairingId && saved.origin == before.origin)
                            ensureActive()
                            refusal = publication.send(api, saved)
                        }
                        ensureActive()
                        val room = api.dashboard(saved)
                        ensureActive()
                        val verified = refusal ?: publication?.verify(room)
                        val order = store.layout(saved, room)
                        var options = if (snapshot.assignment == room.assignment) {
                            snapshot.preferences.retainCameras(room, snapshot.revision)
                        } else DisplayPreferences()
                        var failed = false
                        if (room.management != null) {
                            try {
                                val change = api.reportDisplay(saved, room, options, power)
                                ensureActive()
                                if (change != null) options = store.applyRemote(saved, room, options, change)
                            } catch (e: Exception) {
                                ensureActive()
                                if (e is StudioHttpError && e.code in listOf(401, 403, 409)) throw RoomError(e.code)
                                // Management outages must not take down the room dashboard.
                                failed = true
                            }
                        }
                        blank.copy(connection = Connection.Online, room = room, order = order,
                            layoutId = room.assignment, preferences = options, syncFailed = failed, publication = verified)
                    } else {
                        var room = checkNotNull(before.room)
                        check(room.pairing_id == saved.id)
                        var result = before
                        // Send the reviewed IDs in order. Never rebuild a toggle or continue
                        // after an uncertain outcome. Each POST checks the same revision.
                        for ((index, action) in commands.withIndex()) {
                            ensureActive()
                            val reply = api.adjust(saved, action)
                            room.checkAccess(reply.entity)
                            val rows = room.entities.map {
                                if (it.entity_id != action.entity_id) it else reply.entity.copy(
                                    area_id = it.area_id, area_name = it.area_name, device_name = it.device_name,
                                    device_class = it.device_class, alert_source = it.alert_source)
                            }
                            room = room.copy(entities = rows)
                            val confirmed = action.confirmedBy(reply)
                            if (confirmed) progress = progress?.copy(confirmed = index + 1)
                            result = before.copy(room = room, progress = progress, reportFor = action.entity_id, notice = when {
                                confirmed -> R.string.display_confirmed
                                reply.outcome == "changed" -> R.string.display_changed
                                else -> R.string.display_unconfirmed
                            })
                            if (!confirmed) break
                            val next = commands.getOrNull(index + 1) ?: break
                            withContext(Dispatchers.Main.immediate) {
                                state = result.copy(pending = next.entity_id)
                            }
                        }
                        result
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                when ((e as? RoomError)?.status) {
                    401 -> {
                        revoke(saved.id)
                        return@launch
                    }
                    409 -> {
                        if (command != null) {
                            state = blank
                            operation = null
                            request(interrupted = progress)
                            return@launch
                        }
                        blank.copy(connection = Connection.Waiting, publication = refusal)
                    }
                    403 -> blank.copy(connection = Connection.Waiting, publication = refusal, progress = progress)
                    else -> blank.copy(connection = Connection.Offline, publication = refusal, progress = progress,
                        layoutId = snapshot.assignment, preferences = snapshot.preferences,
                        notice = R.string.display_unconfirmed.takeIf { command != null })
                }
            }
        }
    }

    suspend fun save(room: Dashboard, order: List<String>, preferences: DisplayPreferences): Boolean {
        if (state.room?.assignment != room.assignment || state.room?.revision != room.revision || state.pending != null) return false
        if (room.dashboard != null && order != state.order) return false
        operation?.cancel()
        val ok = withContext(Dispatchers.IO) {
            runCatching { store.layout(checkNotNull(store.pairing()), room, order, preferences) }.isSuccess
        }
        if (!ok || state.room?.assignment != room.assignment || state.room?.revision != room.revision) return false
        state = state.copy(order = order, preferences = preferences)
        if (room.management != null) refresh()
        return true
    }
}
