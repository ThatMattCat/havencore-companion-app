package ai.havencore.companion.pairing

import ai.havencore.companion.net.limitedText
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.*
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

@Serializable internal class PlaybackRequest(
    val assignment: String, val revision: Long, val entity_id: String, val local_opt_in: Boolean,
)

@Serializable private class StreamReceipt(val stream_id: String, val expires_at: String)
@Serializable private class StreamProblem(val detail: String)
internal class StreamError(val status: Int, val detail: String? = null) : IOException("Live view unavailable")

// Media3 only knows this virtual directory. No network fallback or credentials in media items.
internal const val StreamRoot = "https://camera.invalid/"
private val resource = Regex("""[a-f0-9]{32}\.(m3u8|mp4|m4s|key)""")
private val reference = Regex("URI=\"([^\"]+)\"")

/** One opening attempt. Closing cancels media transfers before asynchronous server cleanup.
 * Allow an outstanding POST to return its ID so even a late grant can be released. */
internal class CameraStream(private val client: OkHttpClient, private val start: Request) : AutoCloseable {
    private val closed = AtomicBoolean()
    private val loading = ConcurrentHashMap.newKeySet<Call>()
    private var session: HttpUrl? = null
    private lateinit var expiry: Instant
    val remainingMillis get() = Duration.between(Instant.now(), expiry).toMillis()

    fun open() {
        check(!closed.get() && session == null)
        val receipt = client.newCall(start).execute().use { response ->
            if (response.code != 200) throw response.error()
            Json.decodeFromString<StreamReceipt>(response.body!!.limitedText())
        }
        val id = UUID.fromString(receipt.stream_id)
        require(id.toString() == receipt.stream_id)
        val url = start.url.newBuilder().addPathSegment(id.toString()).build()
        synchronized(this) {
            if (closed.get()) {
                release(url)
                throw StreamError(410)
            }
            session = url
        }
        try {
            expiry = Instant.parse(receipt.expires_at)
            require(receipt.expires_at.endsWith("Z") || receipt.expires_at.endsWith("+00:00"))
            require(remainingMillis in 1..300_000)
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    private fun Response.error(): StreamError {
        val detail = if (code == 422) runCatching {
            Json.decodeFromString<StreamProblem>(body!!.limitedText()).detail
        }.getOrNull() else null
        return StreamError(code, detail)
    }

    fun read(uri: String): ByteArray {
        val name = uri.removePrefix(StreamRoot)
        if (uri != StreamRoot + name || (name != "master.m3u8" && !resource.matches(name))) throw StreamError(404)
        val url = checkNotNull(session).newBuilder().addPathSegment(name).build()
        val call = client.newCall(start.newBuilder().get().url(url).build())
        loading.add(call)
        try {
            checkActive()
            return call.execute().use { response ->
                if (response.code != 200) throw response.error()
                val limit = when (name.substringAfterLast('.')) {
                    "m3u8" -> 128 * 1024
                    "mp4" -> 1024 * 1024
                    "key" -> 16
                    else -> 8 * 1024 * 1024
                }
                val source = response.body!!.source()
                if (source.request(limit + 1L)) throw IOException()
                val bytes = source.readByteArray()
                if (bytes.isEmpty() || name.endsWith(".key") && bytes.size != 16) throw IOException()
                if (name.endsWith(".m3u8")) validatePlaylist(bytes.decodeToString())
                checkActive()
                bytes
            }
        } finally {
            loading.remove(call)
        }
    }

    // Reject absolute and traversal references before Media3 normalizes a URI.
    private fun validatePlaylist(text: String) {
        if (!text.startsWith("#EXTM3U")) throw IOException()
        for (line in text.lineSequence()) {
            if (line.isEmpty()) continue
            if (!line.startsWith('#')) {
                if (!resource.matches(line)) throw IOException()
            } else if ("URI=" in line) {
                val match = reference.findAll(line).singleOrNull()
                if (match == null || !resource.matches(match.groupValues[1])) throw IOException()
            }
        }
    }

    private fun checkActive() {
        if (closed.get() || remainingMillis <= 0) throw StreamError(410)
    }

    @Synchronized override fun close() {
        if (!closed.compareAndSet(false, true)) return
        loading.forEach { it.cancel() }
        session?.let(::release)
    }

    private fun release(url: HttpUrl) {
        client.newCall(start.newBuilder().delete().url(url).build()).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = Unit
            override fun onResponse(call: Call, response: Response) = response.close()
        })
    }
}
