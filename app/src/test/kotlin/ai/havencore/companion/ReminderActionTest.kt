package ai.havencore.companion

import ai.havencore.companion.pairing.*
import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.net.NetworkCapabilities
import android.os.Looper
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReminderActionTest {
    @get:Rule val folder = TemporaryFolder()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val container get() = app.container
    private val manager get() = app.getSystemService(NotificationManager::class.java)
    private val scheduler get() = app.getSystemService(JobScheduler::class.java)
    private val server = MockWebServer()
    private val key = KeyGenerator.getInstance("AES").generateKey()
    private val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
    private val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
    private val pairing = "aa560a6c-d99e-44fe-8605-f1b4ca24df29"
    private val task = "252cb006-8332-4521-9f94-6cb26c6c096e"
    private val delivery = "56dc5732-03ee-4018-b752-aab13dc701e4"
    private val next = "2044c232-7c16-4b98-8e41-8a9f5855f6ae"
    private val path = "/api/companion/pairing/reminders"

    private fun store() = PairingStore(folder.root) { key }

    private fun newInbox(): ReminderInbox {
        val store = store()
        val api = PairingApi(OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager))
        return ReminderInbox(store, PairingController(store, api), container.settings, container.pushNotifier, api)
    }

    @Before fun start() {
        val host = HandshakeCertificates.Builder().heldCertificate(cert).build()
        server.useHttps(host.sslSocketFactory(), false)
        server.start()
        store().save(Pairing(server.url("/").toString().removeSuffix("/"), pairing, "Phone", "secret", true))
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        runBlocking {
            container.settings.setPushEnabled(true)
            container.settings.setWallDisplayEnabled(false)
        }
    }

    @After fun close() {
        server.shutdown()
    }

    private suspend fun deliver(inbox: ReminderInbox, id: String = delivery, posted: Boolean = false) {
        server.enqueue(MockResponse().setBody("""[{"id":"$id","task_id":"$task","posted":$posted,
            "title":"Collect parcel","body":"Pickup desk closes at five","expires_at":"2099-01-01T00:00:00Z"}]"""))
        if (!posted) server.enqueue(MockResponse().setResponseCode(204))
        inbox.sync()
        assertEquals("$path?snapshot=true", server.takeRequest().path)
        if (!posted) assertEquals("$path/$id", server.takeRequest().path)
    }

    @Test fun repeatedTapPersistsAndRetriesAfterRestart() = runBlocking {
        val inbox = newInbox()
        deliver(inbox)
        val notification = manager.activeNotifications.single().notification
        assertEquals("#252cb006", notification.extras.getString(Notification.EXTRA_SUB_TEXT))
        assertEquals(listOf("Done", "Snooze 10 min"), notification.actions.map { it.title })
        val (done, snooze) = notification.actions
        assertTrue(notification.actions.all { it.isAuthenticationRequired && it.actionIntent.isImmutable })
        assertNotEquals(done.actionIntent, snooze.actionIntent)
        repeat(2) { snooze.actionIntent.send() }
        shadowOf(Looper.getMainLooper()).idle()
        val job = scheduler.allPendingJobs.single()
        assertTrue(job.isPersisted)
        assertTrue(job.requiredNetwork!!.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
        assertFalse(job.extras.toString().contains("secret"))
        assertEquals(ReminderAction(pairing, task, delivery, "snooze"), ReminderAction.from(job.extras))
        deliver(inbox) // Duplicate receipt must not restore the buttons or re-alert.
        val pending = manager.activeNotifications.single().notification
        assertTrue(pending.actions.isNullOrEmpty())
        assertEquals("Snooze pending sync", pending.extras.getString(Notification.EXTRA_TEXT))

        server.enqueue(MockResponse().setResponseCode(503))
        assertTrue(inbox.submit(ReminderAction.from(job.extras)))
        assertEquals(1, manager.activeNotifications.size)
        // Reconstruct solely from the job's durable extras and the encrypted file.
        server.enqueue(MockResponse().setBody("""{"state":"snoozed","task_id":"$task","delivery_id":"$delivery"}"""))
        assertFalse(newInbox().submit(ReminderAction.from(job.extras)))
        repeat(2) {
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("$path/$task", request.path)
            assertEquals("Bearer secret", request.getHeader("Authorization"))
            assertEquals("""{"action":"snooze","delivery_id":"$delivery"}""", request.body.readUtf8())
        }
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test fun dashboardWithdrawsPostedNotificationAndRetryCannotHideNewDelivery() = runBlocking {
        val inbox = newInbox()
        deliver(inbox)
        deliver(inbox, posted = true)
        assertEquals(delivery, manager.activeNotifications.single().tag)
        server.enqueue(MockResponse().setBody("[]"))
        inbox.sync()
        server.takeRequest()
        assertTrue(manager.activeNotifications.isEmpty())
        deliver(inbox, next)
        server.enqueue(MockResponse().setBody("""{"state":"posted","task_id":"$task","delivery_id":"$next"}"""))
        assertFalse(inbox.submit(ReminderAction(pairing, task, delivery, "snooze")))
        assertEquals(next, manager.activeNotifications.single().tag)
        server.enqueue(MockResponse().setBody("""{"state":"done","task_id":"$task","delivery_id":"$next"}"""))
        assertFalse(inbox.submit(ReminderAction(pairing, task, delivery, "done")))
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test fun doneRetriesUnconfirmedResponseAndStopsOnExpiry() = runBlocking {
        val inbox = newInbox()
        deliver(inbox)
        manager.activeNotifications.single().notification.actions.first().actionIntent.send()
        shadowOf(Looper.getMainLooper()).idle()
        val change = ReminderAction.from(scheduler.allPendingJobs.single().extras)
        assertEquals(ReminderAction(pairing, task, delivery, "done"), change)
        server.enqueue(MockResponse().setBody("{}"))
        assertTrue(inbox.submit(change))
        val pending = manager.activeNotifications.single().notification
        assertEquals("Completion pending sync", pending.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(Notification.VISIBILITY_SECRET, pending.visibility)
        server.enqueue(MockResponse().setResponseCode(404))
        assertFalse(inbox.submit(change))
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test fun neverReplayToAnotherPairingOrWallDisplay() = runBlocking {
        val inbox = newInbox()
        val change = ReminderAction(pairing, task, delivery, "done")
        container.settings.setWallDisplayEnabled(true)
        assertFalse(inbox.submit(change))
        container.settings.setWallDisplayEnabled(false)
        assertFalse(inbox.submit(change.copy(pairingId = next)))
        assertEquals(0, server.requestCount)
        deliver(inbox)
        server.enqueue(MockResponse().setResponseCode(401))
        assertFalse(inbox.submit(change))
        assertTrue(manager.activeNotifications.isEmpty())
        store().forget()
        assertFalse(newInbox().submit(change))
        assertEquals(3, server.requestCount)
    }
}
