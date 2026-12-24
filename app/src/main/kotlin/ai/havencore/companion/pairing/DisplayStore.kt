package ai.havencore.companion.pairing

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKey

/** One active display pairing per installation. Replacing it always drops the layout. */
internal class DisplayStore(
    directory: File,
    key: () -> SecretKey = { deviceKey("havencore.display.v1") },
    private val now: () -> Long = System::currentTimeMillis,
) {
    @Serializable
    private data class Record(
        val salt: ByteArray,
        val verifier: ByteArray,
        val attempts: Int = 0,
        val retryAt: Long = 0,
        val pairing: Pairing? = null,
        val assignment: String? = null,
        val favorites: List<String>? = null,
        val revision: Long = 0,
        val preferences: DisplayPreferences = DisplayPreferences(),
    ) {
        override fun toString() = "Protected display settings"
    }

    // The directory is the lock marker. Even a missing or unreadable file inside
    // must never restore a personal stack. Only an unlocked exit removes it.
    private val marker = File(directory, "display")
    private val file = ProtectedFile(File(marker, "settings"), key)
    private val locked = MutableStateFlow(marker.exists())
    val active = locked.asStateFlow()

    // Records saved before 2026-12-24 can carry the removed camera alert options.
    private val json = Json { ignoreUnknownKeys = true }
    private fun load() = json.decodeFromString<Record>(checkNotNull(file.read()))
    private fun save(record: Record) = file.write(Json.encodeToString(record))
    private fun verifier(salt: ByteArray, pin: String) =
        MessageDigest.getInstance("SHA-256").digest(salt + pin.encodeToByteArray())

    @Synchronized
    fun create(pin: String) {
        require(pin.matches(Regex("[0-9]{6}")) && !marker.exists())
        val salt = ByteArray(32).also { SecureRandom().nextBytes(it) }
        try {
            save(Record(salt, verifier(salt, pin)))
            load()
        } finally {
            locked.value = marker.exists()
        }
    }

    enum class Access { Granted, Incorrect, Wait }

    @Synchronized
    fun unlock(pin: String): Access {
        val record = load()
        val time = now()
        if (time < record.retryAt) return Access.Wait
        if (MessageDigest.isEqual(record.verifier, verifier(record.salt, pin))) {
            if (record.attempts > 0) save(record.copy(attempts = 0, retryAt = 0))
            return Access.Granted
        }
        val attempts = record.attempts + 1
        val retry = if (attempts >= 5) time + 60_000L else 0
        save(record.copy(attempts = attempts, retryAt = retry))
        return if (retry > 0) Access.Wait else Access.Incorrect
    }

    @Synchronized fun pairing() = load().pairing

    class Snapshot(val pairing: Pairing, val assignment: String?, val preferences: DisplayPreferences, val revision: Long)

    @Synchronized
    fun snapshot(): Snapshot? {
        val record = load()
        return record.pairing?.let { Snapshot(it, record.assignment, record.preferences, record.revision) }
    }

    @Synchronized
    fun replace(expectedId: String?, pairing: Pairing?) {
        val record = load()
        check(record.pairing?.id == expectedId && pairing?.reminders != true)
        save(Record(record.salt, record.verifier, record.attempts, record.retryAt, pairing))
    }

    @Synchronized
    fun layout(
        saved: Pairing, room: Dashboard, order: List<String>? = null, preferences: DisplayPreferences? = null,
    ): List<String> {
        val record = load()
        check(record.pairing?.origin == saved.origin && record.pairing.id == saved.id && room.pairing_id == saved.id)
        val ids = room.entities.map { it.entity_id }
        val sameAssignment = record.assignment == room.assignment
        // A downgraded server or late poll cannot reopen legacy grants.
        if (sameAssignment) check(room.revision >= record.revision)
        if (room.dashboard != null && order != null) check(order == ids)
        val previous = record.favorites.takeIf { sameAssignment }
        if (order != null) check(sameAssignment && ids.containsAll(order))
        if (preferences != null) {
            check(order != null && preferences.valid())
            check(preferences.managementGrant == null || preferences.managementGrant == room.management)
            check(!preferences.alerts || room.alerts)
            check(!preferences.alertCamera || room.alert_camera)
            check(room.cameraIds.containsAll(preferences.liveCameras))
            check(preferences.motion == null || preferences.motion == record.preferences.motion ||
                room.entities.any { it.motionSource && it.entity_id == preferences.motion })
            check(preferences.doorbell == null || preferences.doorbell == record.preferences.doorbell ||
                room.entities.any { it.doorbellSource && it.entity_id == preferences.doorbell })
        }
        val options = if (!sameAssignment) DisplayPreferences() else preferences ?: record.preferences
        val retained = options.retainCameras(room, record.revision)
        if (!sameAssignment || order != null || record.revision != room.revision || retained != options) {
            // A removed camera must not inherit consent if it is later selected again.
            save(record.copy(assignment = room.assignment, revision = room.revision,
                favorites = (order ?: previous).takeIf { room.dashboard == null },
                preferences = retained))
        }
        return if (room.dashboard != null) ids else (order ?: previous ?: ids).filter { it in ids }
    }

    // Compare under the same lock as local saves. A late response cannot
    // change a replacement pairing, a different room or a newer local edit.
    @Synchronized
    fun applyRemote(saved: Pairing, room: Dashboard, expected: DisplayPreferences, change: Appearance): DisplayPreferences {
        val record = load()
        check(record.pairing?.origin == saved.origin && record.pairing.id == saved.id && room.pairing_id == saved.id)
        check(room.assignment == record.assignment && room.revision == record.revision && record.preferences == expected)
        check(room.management != null && expected.managementGrant == room.management)
        val updated = change.applyTo(expected)
        if (updated != expected) save(record.copy(preferences = updated))
        return updated
    }

    @Synchronized
    fun exit() {
        file.forget()
        check(marker.delete())
        locked.value = false
    }
}
