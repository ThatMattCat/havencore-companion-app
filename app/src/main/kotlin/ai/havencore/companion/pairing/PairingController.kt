package ai.havencore.companion.pairing

import ai.havencore.companion.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class PairingState(
    val origin: String? = null,
    val id: String? = null,
    val label: String? = null,
    val message: Int? = null,
    val busy: Boolean = false,
    val unreadable: Boolean = false,
    val audio: ReceiverOptions = ReceiverOptions(),
)

// Application lifetime so leaving Settings cannot interrupt a one-use claim
// between receiving the credential and writing it to disk.
internal class PairingController(
    private val store: PairingStore,
    private val api: PairingApi = PairingApi(),
) {
    private val scope = CoroutineScope(Dispatchers.IO)
    /** Called with the pairing just before it is forgotten on this phone, while its credential
     * can still say goodbye. A failure here never keeps the pairing. */
    var leaving: (Pairing) -> Unit = {}
    private val current = MutableStateFlow(PairingState(busy = true))
    val state = current.asStateFlow()

    init {
        scope.launch { current.value = load() }
    }

    private fun load(message: Int? = null): PairingState = try {
        val saved = store.read()
        PairingState(saved?.origin, saved?.id, saved?.label, message, audio = saved?.audio ?: ReceiverOptions())
    } catch (_: Exception) {
        PairingState(message = R.string.pair_storage, unreadable = true)
    }

    fun enroll(origin: String, label: String, invitation: String) {
        runOnce { previous ->
            if (previous.id != null || previous.unreadable) return@runOnce previous
            try {
                store.save(api.enroll(origin, label, invitation))
                load()
            } catch (_: Denied) {
                PairingState(message = R.string.pair_spent)
            } catch (_: InvalidEndpoint) {
                PairingState(message = R.string.pair_endpoint)
            } catch (_: Exception) {
                load(R.string.pair_uncertain)
            }
        }
    }

    private fun activePairing(origin: String, id: String): Pairing {
        val saved = store.read()
        if (saved == null || saved.origin != origin || saved.id != id || current.value.busy) throw RoomError(401)
        return saved
    }

    suspend fun managedDisplays(origin: String, id: String) = api.managedDisplays(activePairing(origin, id))

    suspend fun configureDisplay(origin: String, id: String, display: ManagedDisplay, settings: Appearance) =
        api.configureDisplay(activePairing(origin, id), display, settings)

    fun operations(origin: String, id: String) = api.operations(activePairing(origin, id))

    fun visitors(origin: String, id: String) = api.visitors(activePairing(origin, id))

    fun events(origin: String, id: String) = api.events(activePairing(origin, id))

    fun notices(origin: String, id: String) = api.notices(activePairing(origin, id))

    fun automations(origin: String, id: String) = api.automations(activePairing(origin, id))

    fun memory(origin: String, id: String) = api.memory(activePairing(origin, id))

    fun roomAudio(origin: String, id: String) = api.roomAudio(activePairing(origin, id))

    fun setReceiver(id: String, options: ReceiverOptions) = runOnce {
        val saved = checkNotNull(store.read())
        check(saved.id == id && options.limit in 1..100)
        store.save(Pairing(saved.origin, id, saved.label, saved.credential, saved.reminders, options))
        load()
    }

    fun speakers(origin: String, id: String) = api.speakers(activePairing(origin, id))

    fun rooms(origin: String, id: String) = api.rooms(activePairing(origin, id))

    fun change(origin: String, id: String, command: HomeCommand) =
        api.change(activePairing(origin, id), command)

    fun verify() = runOnce { previous ->
        val saved = store.read() ?: return@runOnce PairingState()
        try {
            api.verify(saved)
            previous.copy(message = R.string.pair_verified)
        } catch (_: Denied) {
            store.forget()
            PairingState(message = R.string.pair_revoked)
        } catch (_: Exception) {
            previous.copy(message = R.string.pair_offline)
        }
    }

    fun forget() = runOnce {
        runCatching { store.read()?.let(leaving) }
        store.forget()
        PairingState(message = R.string.pair_removed)
    }

    private fun runOnce(action: (PairingState) -> PairingState) {
        val previous = current.value
        if (previous.busy || !current.compareAndSet(previous, previous.copy(busy = true, message = null))) return
        scope.launch {
            current.value = try {
                action(previous)
            } catch (_: Exception) {
                load(R.string.pair_storage)
            }
        }
    }
}
