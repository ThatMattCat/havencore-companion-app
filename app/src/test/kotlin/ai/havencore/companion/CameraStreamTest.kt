package ai.havencore.companion

import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.kiosk.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CameraStreamTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun exactSelectionCannotBeBulkGrantedOrInheritedByFreshEditor() = runBlocking {
        CameraServer().use { host ->
            val api = host.api
            val saved = host.saved
            val base = DisplayState(Connection.Waiting, pairingId = saved.id, origin = saved.origin)
            val draft = OwnerDraft(base)
            val rows = listOf(yard, gate, still)
            val doc = draft.document
            assertSame(doc, doc.select(rows, true))
            assertEquals(cameraDoc, cameraDoc.select(rows, false))
            assertTrue(rows.none { it.selectable || it.controls.isNotEmpty() })
            draft.area = "hall"
            draft.loadCatalog(api, saved, this)
            draft.camera(api, saved, null)
            assertTrue(draft.cameras!!.containsAll(rows))
            for (bad in listOf(still, yard.copy(actions = emptyList()), yard.copy(entity_id = "camera.*"))) {
                assertTrue(runCatching { draft.camera(api, saved, bad) }.isFailure)
            }
            assertEquals(3, host.requests.size)
            draft.camera(api, saved, yard)
            val receipt = host.requests.last()
            assertEquals("$displayPath/cameras/select", receipt.path)
            assertEquals("test", receipt.getHeader("X-Display-Editor"))
            assertEquals(CameraSelection(yard.entity_id, 0), Json.decodeFromString<CameraSelection>(receipt.body.readUtf8()))
            assertEquals(mapOf(yard.entity_id to listOf("stream")), draft.publication(base).body.dashboard.access)
            host.override = { MockResponse().setBody("""{"entity_id":"camera.yard","revision":0}""") }
            assertTrue(runCatching { draft.camera(api, saved, gate) }.isFailure)
            assertFalse(gate.entity_id in draft.document.access)
            host.override = { null }
            draft.loadCatalog(api, saved, this)
            assertFalse(draft.authorized())
            assertTrue(runCatching { draft.publication(base) }.isFailure)
            draft.close()
            assertTrue(host.opened.isEmpty())
        }
    }

    @Test fun resizeRetainsGrantButRemovalPrunesLocalConsentAndReassignmentResetsIt() {
        val saved = Pairing("https://example.test", "display", "Tablet", "test")
        val key = KeyGenerator.getInstance("AES").generateKey()
        val store = DisplayStore(folder.root, { key })
        store.create("123456")
        store.replace(null, saved)
        val order = store.layout(saved, cameraRoom)
        assertTrue(store.snapshot()!!.preferences.liveCameras.isEmpty())
        store.layout(saved, cameraRoom, order, consent)
        val base = DisplayState(Connection.Online, cameraRoom, order, preferences = consent)
        val draft = OwnerDraft(base)
        val cells = cameraDoc.tiles.associate { it.entity_id to it.grids.getValue("4") }
        val target = cells.getValue(yard.entity_id).shift(yard.entity_id, 4, -2, -2, Corner.BottomRight)
        assertEquals(Cell(0, 0, 2, 2), target)
        draft.document = cameraDoc.withGrid(4, cells.place(yard.entity_id, target, 4))
        assertFalse(draft.requiresEditor)
        val resized = draft.publication(base).body.dashboard
        assertEquals(cameraDoc.access, resized.access)
        val next = cameraRoom.copy(revision = 4, dashboard = resized)
        store.layout(saved, next)
        assertEquals(consent, store.snapshot()!!.preferences)
        val removed = next.copy(revision = 5, dashboard = resized.copy(tiles = resized.tiles.drop(1)),
            entities = next.entities.drop(1))
        store.layout(saved, removed)
        assertThrows(IllegalStateException::class.java) { store.layout(saved, removed, order.drop(1), consent) }
        store.layout(saved, next.copy(revision = 6))
        assertEquals(setOf(gate.entity_id), store.snapshot()!!.preferences.liveCameras)
        store.layout(saved, cameraRoom.copy(assignment = "new"))
        assertTrue(store.snapshot()!!.preferences.liveCameras.isEmpty())
    }

    @Test fun skippedPublicationNeedsEvidenceOfContinuousAccessPerCamera() {
        val local = consent.copy(alerts = true, alertCamera = true, voice = true)
        val off = local.copy(liveCameras = emptySet())
        assertEquals(local, local.retainCameras(cameraRoom, 3))
        assertEquals(local, local.retainCameras(cameraRoom, 2))
        assertEquals(off, local.retainCameras(cameraRoom, 1))
        fun feed(since: Long) = cameraRoom.copy(entities = cameraRoom.entities.map {
            it.copy(stream_since_revision = since)
        })
        assertEquals(local, local.retainCameras(feed(1), 1))
        assertEquals(off, local.retainCameras(feed(2), 1))
        assertEquals(off, local.retainCameras(feed(0), 2))
        assertEquals(off, local.retainCameras(feed(4), 3))
        assertEquals(off, off.retainCameras(feed(1), 1))
    }

    @Test fun twoAuthorizedStreamsUseSeparatePlaylistsSegmentsAndKeys() {
        CameraServer().use { host ->
            val room = host.api.dashboard(host.saved)
            assertEquals(cameraRoom, room)
            assertThrows(IllegalArgumentException::class.java) {
                host.stream(options = DisplayPreferences(alerts = true, alertCamera = true))
            }
            assertThrows(IllegalArgumentException::class.java) { host.stream(still.entity_id) }
            val streams = room.cameraIds.map { host.stream(it).apply { open() } }
            val samples = streams.mapIndexed { index, stream ->
                val master = stream.read(StreamRoot + "master.m3u8").decodeToString()
                assertEquals(index == 0, "mp4a.40.2" in master)
                val media = master.trim().substringAfterLast('\n')
                val playlist = stream.read(StreamRoot + media).decodeToString()
                val init = playlist.substringAfter("URI=\"").substringBefore('"')
                val tracks = stream.read(StreamRoot + init).decodeToString()
                assertTrue("vide" in tracks)
                assertEquals(index == 0, "soun" in tracks && "mp4a" in tracks)
                assertEquals(16, stream.read(StreamRoot + init.replace(".mp4", ".key")).size)
                val chunks = playlist.lines().filter { it.endsWith(".m4s") }.map { stream.read(StreamRoot + it) }
                assertEquals(3, chunks.size)
                assertTrue(chunks.all { it.decodeToString().contains("mdat") })
                val fixture = if (index == 0) "smptebars" else "rgbtestsrc"
                chunks.forEachIndexed { i, bytes ->
                    val input = checkNotNull(javaClass.getResourceAsStream("/streams/$fixture$i.m4s"))
                    assertArrayEquals(input.use { it.readBytes() }, bytes)
                }
                chunks.first()
            }
            assertFalse(samples.first().contentEquals(samples.last()))
            val stopped = CountDownLatch(streams.size)
            host.override = { if (it.method == "DELETE") stopped.countDown(); null }
            streams.forEach { it.close(); it.close() }
            assertTrue(stopped.await(5, TimeUnit.SECONDS))
            assertEquals(2, host.requests.count { it.method == "DELETE" })
            assertEquals(2, host.opened.size)
            assertTrue(host.requests.all { it.getHeader("Authorization") == "Bearer synthetic" &&
                it.getHeader("Cache-Control") == "no-store" && it.getHeader("X-Display-Editor") == null })
            for (req in host.requests.filter { it.method == "POST" }) {
                val start = Json.decodeFromString<PlaybackRequest>(req.body.readUtf8())
                assertEquals(room.assignment, start.assignment)
                assertEquals(room.revision, start.revision)
                assertTrue(start.local_opt_in && start.entity_id in room.cameraIds)
            }
        }
    }

    @Test fun refusesRedirectForeignAndNestedUrisLateBytesAndExpiredReceipts() {
        CameraServer().use { host ->
            val stream = host.stream()
            stream.open()
            for (uri in listOf("https://other.test/master.m3u8", StreamRoot + "../master.m3u8",
                StreamRoot + "master.m3u8?secret", "file:///master.m3u8")) {
                assertThrows(IOException::class.java) { stream.read(uri) }
            }
            assertEquals(1, host.requests.size)
            val master = StreamRoot + "master.m3u8"
            for (ref in listOf("https://other.test/video.m3u8", "../outside.m4s", "#EXT-X-KEY:URI=\"file:///key\"")) {
                host.override = { MockResponse().setBody("#EXTM3U\n$ref\n") }
                assertThrows(IOException::class.java) { stream.read(master) }
            }
            host.override = { MockResponse().setResponseCode(302).setHeader("Location", "/outside") }
            assertEquals(302, assertThrows(StreamError::class.java) { stream.read(master) }.status)
            assertEquals(5, host.requests.size)
            val pending = CountDownLatch(1)
            val finish = CountDownLatch(1)
            host.override = {
                if (it.method == "GET") { pending.countDown(); finish.await(5, TimeUnit.SECONDS) }
                null
            }
            runBlocking {
                val result = async(Dispatchers.IO) { runCatching { stream.read(master) } }
                assertTrue(pending.await(5, TimeUnit.SECONDS))
                stream.close()
                finish.countDown()
                assertTrue(result.await().isFailure)
            }
            val id = host.opened.keys.single()
            for ((session, time) in listOf(id to Instant.EPOCH, id to Instant.now().plusSeconds(600),
                "1-1-1-1-1" to Instant.now().plusSeconds(5))) {
                host.override = { MockResponse().setBody("""{"stream_id":"$session","expires_at":"$time"}""") }
                assertThrows(IllegalArgumentException::class.java) { host.stream().open() }
            }
        }
    }
}
