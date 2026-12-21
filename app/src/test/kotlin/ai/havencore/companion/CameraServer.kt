package ai.havencore.companion

import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.kiosk.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

internal val yard = CatalogEntry("camera.yard", "Courtyard", true, listOf("stream"), camera_mode = "stream")
internal val gate = yard.copy(entity_id = "camera.gate", name = "Garden Gate")
internal val still = yard.copy(entity_id = "camera.still", name = "Front step", camera_mode = "snapshot_only", actions = emptyList())
internal val cameraDoc = LayoutDocument(emptyList(), header = "thin").addCamera(yard)!!.addCamera(gate)!!
internal val cameraRoom = Dashboard("display", "15240c40-ac69-4b3c-b801-a821f68f73fd", "hall", "Hall",
    listOf(yard, gate).map { it.metadata().copy(state = "idle", actions = emptyList()) },
    dashboard = cameraDoc, revision = 3)
internal val consent = DisplayPreferences(liveCameras = cameraRoom.cameraIds.toSet())
internal const val displayPath = "/api/companion/pairing/display"
internal const val streamPath = "$displayPath/streams"

/** Synthetic 160x90 AVC. FFmpeg lavfi smptebars and rgbtestsrc at 4 fps,
 * scroll=horizontal=0.02, 6 seconds, baseline, GOP 8, fMP4 HLS, 2-second segments.
 * Only smptebars carries AAC-LC (440 Hz sine, mono 16 kHz, 16 kbps). */
internal class CameraServer : Dispatcher(), AutoCloseable {
    val requests = CopyOnWriteArrayList<RecordedRequest>()
    val opened = ConcurrentHashMap<String, String>()
    val server = MockWebServer()
    val api: PairingApi
    val saved: Pairing
    @Volatile var dashboard = cameraRoom
    @Volatile var override: (RecordedRequest) -> MockResponse? = { null }

    init {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val host = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        server.useHttps(host.sslSocketFactory(), false)
        server.dispatcher = this
        server.start()
        api = PairingApi(OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager))
        saved = Pairing(server.url("/").toString().trimEnd('/'), "display", "Tablet", "synthetic")
    }

    fun stream(id: String = yard.entity_id, options: DisplayPreferences = consent) =
        api.stream(DisplayStore.Snapshot(saved, dashboard.assignment, options, dashboard.revision), dashboard, id)

    override fun dispatch(request: RecordedRequest): MockResponse {
        requests.add(request)
        override(request)?.let { return it }
        val path = request.path!!
        val body = request.body.clone().readUtf8()
        return when {
            path == displayPath && request.method == "GET" -> MockResponse().setBody(Json.encodeToString(dashboard))
            path == "$displayPath/editor" && request.method == "POST" -> MockResponse().setBody("""{"editor":"test","expires_at":"2099-01-01T00:00:00Z"}""")
            path == "$displayPath/catalog" -> {
                val rows = if ("cameras_only" in body) listOf(yard, gate, still, still.copy(
                    entity_id = "camera.back", name = "Back", available = false, camera_mode = "unavailable")) else emptyList()
                MockResponse().setBody(Json.encodeToString(Catalog(mapOf("hall" to "Hall"), rows)))
            }
            path == "$displayPath/cameras/select" -> MockResponse().setBody(body)
            path == "$displayPath/dashboard" -> {
                val publication = Json.decodeFromString<Publication>(body)
                val doc = publication.dashboard
                val rows = doc.tiles.map { tile -> cameraRoom.entities.single { it.entity_id == tile.entity_id } }
                dashboard = dashboard.copy(entities = rows, revision = publication.revision + 1, dashboard = doc)
                MockResponse().setBody(Json.encodeToString(Published(saved.id, dashboard.assignment, dashboard.revision, doc)))
            }
            path == streamPath -> {
                val call = Json.decodeFromString<PlaybackRequest>(body)
                val id = UUID.randomUUID().toString()
                opened[id] = call.entity_id
                MockResponse().setBody("""{"stream_id":"$id","expires_at":"${Instant.now().plusSeconds(295)}"}""")
            }
            request.method == "DELETE" -> MockResponse().setResponseCode(204)
            path.startsWith("$streamPath/") -> media(path)
            else -> MockResponse().setResponseCode(404)
        }
    }

    private fun media(path: String): MockResponse {
        val session = path.removePrefix("$streamPath/").substringBefore('/')
        val source = if (opened.getValue(session) == yard.entity_id) "smptebars" else "rgbtestsrc"
        val codecs = if (source == "smptebars") "avc1.42c01f,mp4a.40.2" else "avc1.42c01f"
        val prefix = session.replace("-", "").take(31)
        fun bytes(name: String) = checkNotNull(javaClass.getResourceAsStream("/streams/$source$name")).use { it.readBytes() }
        val data = when (val name = path.substringAfterLast('/')) {
            "master.m3u8" -> "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=900000,CODECS=\"$codecs\"\n${prefix}0.m3u8\n".toByteArray()
            "${prefix}0.m3u8" -> bytes(".m3u8").decodeToString().substringBefore("#EXT-X-ENDLIST")
                .replace("$source.mp4", "${prefix}0.mp4").replace(source, prefix).toByteArray()
            "${prefix}0.mp4" -> bytes(".mp4")
            "${prefix}0.key" -> ByteArray(16)
            "${prefix}0.m4s", "${prefix}1.m4s", "${prefix}2.m4s" -> bytes(name.removePrefix(prefix))
            else -> return MockResponse().setResponseCode(404)
        }
        return MockResponse().setBody(Buffer().write(data))
    }

    override fun close() = server.shutdown()
}
