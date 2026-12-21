package ai.havencore.companion

import ai.havencore.companion.pairing.*
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import org.robolectric.Shadows.shadowOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PairingTest {
    @get:Rule val folder = TemporaryFolder()
    private val id = "c482f11a-605b-4e11-b5d0-06fc90728569"
    private val fields = """"pairing_id":"$id","label":"Phone","scopes":["identity","reminders"],"paired_at":"2026-12-20T00:00:00Z""""

    private fun PairingController.result() = runBlocking {
        withTimeout(10000) { state.first { !it.busy } }
    }

    @Test fun receiverConsentIsLocalToOneEncryptedPairing() {
        val key = KeyGenerator.getInstance("AES").generateKey()
        val store = PairingStore(folder.root) { key }
        store.save(Pairing("https://example.invalid", id, "Phone", "synthetic", reminders = true))
        val controller = PairingController(store)
        assertFalse(controller.result().audio.enabled)
        val preference = ReceiverOptions(enabled = true, limit = 15)
        controller.setReceiver(id, preference)
        assertEquals(preference, controller.result().audio)
        assertTrue(store.read()!!.reminders)
        assertEquals(preference, PairingController(store).result().audio)
        controller.forget()
        assertFalse(controller.result().audio.enabled)
        assertNull(store.read())
    }

    @Test
    fun enrollmentRecoveryAndRevocation() {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val host = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        val api = PairingApi(OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager))
        val key = KeyGenerator.getInstance("AES").generateKey()
        val store = PairingStore(folder.root) { key }
        MockWebServer().use { server ->
            server.useHttps(host.sslSocketFactory(), false)
            server.start()
            val origin = server.url("/").toString().removeSuffix("/")
            val controller = PairingController(store, api)
            assertNull(controller.result().id)
            for (status in listOf(401, 302, 503)) {
                server.enqueue(MockResponse().setResponseCode(status)
                    .setHeader("Location", "$origin/leak").setHeader("Retry-After", "0"))
                controller.enroll(origin, "Phone", "invite")
                val expected = if (status == 401) R.string.pair_spent else R.string.pair_uncertain
                assertEquals(expected, controller.result().message)
                assertNull(store.read())
                assertEquals("/api/companion/pairing/enroll", server.takeRequest().path)
            }
            fun success() = MockResponse().setResponseCode(201).setBody("""{$fields,"credential":"synthetic-secret"}""")
            server.enqueue(success())
            controller.enroll(origin, "Phone", "invite")
            assertEquals(id, controller.result().id)
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("Bearer invite", request.getHeader("Authorization"))
            assertEquals("""{"label":"Phone","reminders":true}""", request.body.readUtf8())
            assertFalse(folder.root.listFiles()!!.single().readText().contains("synthetic-secret"))

            val app = getApplicationContext<HavenCoreApp>()
            val settings = app.container.settings
            val manager = app.getSystemService(NotificationManager::class.java)
            val inbox = ReminderInbox(store, controller, settings, app.container.pushNotifier, api)
            fun delivery() = MockResponse().setBody(
                """[{"id":"$id","title":"Sample","body":"Details","expires_at":"2099-01-01T00:00:00Z"}]""")
            runBlocking {
                settings.setPushEndpoint("https://ntfy.example/phone")
                settings.setPushEnabled(true)
                settings.setWallDisplayEnabled(true)
                inbox.sync()
                assertEquals(4, server.requestCount)
                settings.setWallDisplayEnabled(false)
                shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
                server.enqueue(delivery())
                inbox.sync()
                assertEquals(5, server.requestCount)
                assertTrue(manager.activeNotifications.isEmpty())
                server.takeRequest()
                shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
                server.enqueue(delivery())
                server.enqueue(MockResponse().setResponseCode(204))
                inbox.sync()
                settings.setPushEnabled(false)
            }
            val posted = manager.activeNotifications.single()
            assertEquals(id, posted.tag)
            assertEquals(Notification.VISIBILITY_SECRET, posted.notification.visibility)
            assertEquals("Details", posted.notification.extras.getString(Notification.EXTRA_TEXT))
            val pickup = server.takeRequest()
            assertEquals("/api/companion/pairing/reminders?snapshot=true", pickup.path)
            assertEquals("Bearer synthetic-secret", pickup.getHeader("Authorization"))
            assertEquals("""{"endpoint":"https://ntfy.example/phone"}""", pickup.body.readUtf8())
            val ack = server.takeRequest()
            assertEquals("DELETE", ack.method)
            assertEquals("/api/companion/pairing/reminders/$id", ack.path)

            val restored = PairingController(store, api)
            assertEquals(origin, restored.result().origin)
            server.enqueue(MockResponse().setResponseCode(503))
            restored.verify()
            assertEquals(R.string.pair_offline, restored.result().message)
            val check = server.takeRequest()
            assertEquals("GET", check.method)
            assertEquals("/api/companion/pairing/me", check.path)
            assertEquals("Bearer synthetic-secret", check.getHeader("Authorization"))
            val grants = fields.replace("\"reminders\"", "\"reminders\",\"camera_read\",\"people_read\",\"people_review\",\"operations_read\",\"memory_read\",\"memory_manage\",\"automation_read\",\"automation_manage\",\"automation_decide\",\"automation_admin\",\"speakers\",\"home_read\",\"home_control\"")
            server.enqueue(MockResponse().setBody("{$grants}"))
            restored.verify()
            assertEquals(R.string.pair_verified, restored.result().message)
            server.enqueue(MockResponse().setResponseCode(401))
            restored.verify()
            assertEquals(R.string.pair_revoked, restored.result().message)
            assertNull(store.read())
            server.enqueue(success())
            restored.enroll(origin, "Phone", "fresh")
            assertEquals(id, restored.result().id)
            restored.forget()
            assertEquals(R.string.pair_removed, restored.result().message)
            assertNull(store.read())
            assertEquals(11, server.requestCount)
        }
    }

    @Test
    fun onlyHttpsOrigins() {
        for (bad in listOf("http://host", "https://user@host", "https://host/a", "https://host?q", "https://host#x")) {
            assertNull(httpsOrigin(bad))
        }
        assertEquals("https://host:8443", httpsOrigin("https://host:8443/"))
    }
}
