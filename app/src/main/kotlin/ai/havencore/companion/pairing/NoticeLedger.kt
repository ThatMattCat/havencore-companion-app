package ai.havencore.companion.pairing

import android.util.AtomicFile
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/** What the phone remembers of one notification it has dealt with: times, a one-way mark of its
 * visit and the number of its level. No camera, sentence, picture or event id. */
@Serializable
internal data class NoticeMark(
    /** Seconds since 1970 at which the server made it and at which it stops alerting. */
    val created: Long, val expires: Long,
    /** The notification tag of its visit, which is a hash. */
    val tag: String,
    /** 0 for a test, 1 for notable, 2 for a concern. */
    val rank: Int,
    /** Whether the phone made a sound or vibrated for it. */
    val alerted: Boolean = false,
)

@Serializable
private data class NoticeBook(
    val pairing: String, val marks: Map<String, NoticeMark> = emptyMap(), val unsent: Set<String> = emptySet(),
)

/** The tag a visit's notification is posted under. The visit's own id names a camera and a time,
 * so only a hash of it, mixed with the pairing, leaves the app or reaches the disk. */
internal fun noticeTag(pairing: String, visit: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest("$pairing\n$visit".encodeToByteArray())
    return "camera:" + digest.take(12).joinToString("") { "%02x".format(it) }
}

/** The small file behind dedupe, one alert per visit and level, and seen marks that still have
 * to reach the server. It holds notification ids, times, visit hashes and level numbers for one
 * pairing, in app-private storage that is left out of backups. A file that cannot be read is
 * treated as empty. */
internal class NoticeLedger(directory: File) {
    private val file = AtomicFile(File(directory, "camera-notices.v1"))
    private var book: NoticeBook? = null

    private fun load(): NoticeBook? = runCatching {
        if (!file.baseFile.exists()) null else Json.decodeFromString<NoticeBook>(file.readFully().decodeToString())
    }.getOrNull()

    private fun save(next: NoticeBook) {
        book = next
        val stream = file.startWrite()
        try {
            stream.write(Json.encodeToString(next).encodeToByteArray())
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
        }
    }

    /** Starts the book of this pairing. What another pairing left is dropped. */
    @Synchronized
    fun open(pairing: String) {
        if (book?.pairing == pairing) return
        book = load()?.takeIf { it.pairing == pairing } ?: NoticeBook(pairing)
    }

    private val current get() = checkNotNull(book)

    @Synchronized fun known(id: String) = id in current.marks

    @Synchronized fun mark(id: String, mark: NoticeMark) = save(current.copy(marks = current.marks + (id to mark)))

    /** The highest level this visit has made a sound for, or -1. */
    @Synchronized
    fun alerted(tag: String) = current.marks.values.filter { it.tag == tag && it.alerted }.maxOfOrNull { it.rank } ?: -1

    /** When the newest notification of this visit that the phone dealt with was made, or null. */
    @Synchronized
    fun newest(tag: String) = current.marks.values.filter { it.tag == tag }.maxOfOrNull { it.created }

    /** This notification and the earlier ones of its visit that the phone dealt with. The one
     * shown stands for all of them, so seeing it is seeing them. */
    @Synchronized
    fun visit(id: String): List<String> {
        val mark = current.marks[id] ?: return listOf(id)
        return current.marks.filterValues { it.tag == mark.tag && it.created <= mark.created }.keys.toList()
    }

    /** A seen mark waits here until the server has it. */
    @Synchronized fun queue(id: String) {
        if (id !in current.unsent) save(current.copy(unsent = current.unsent + id))
    }

    @Synchronized fun unsent() = current.unsent.toList()

    @Synchronized fun sent(ids: Collection<String>) {
        if (ids.any { it in current.unsent }) save(current.copy(unsent = current.unsent - ids.toSet()))
    }

    /** Forgets what the server no longer lists: it keeps a notification for seven days. */
    @Synchronized
    fun prune(now: Long) {
        val kept = current.marks.filterValues { it.expires + 8 * 86_400 > now }
        if (kept.size != current.marks.size) save(current.copy(marks = kept))
    }

    @Synchronized
    fun clear() {
        book = null
        file.delete()
    }
}
