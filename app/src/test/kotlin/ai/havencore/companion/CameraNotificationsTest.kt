package ai.havencore.companion

import ai.havencore.companion.pairing.*
import ai.havencore.companion.push.*
import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.os.Looper
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/** Hand-written notifications about two invented cameras, answered by a local stand-in for the
 * paired routes. The picture is the drawn doorway from VisitorsTest. Nothing here comes from a
 * camera, a household or a real server. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class CameraNotificationsTest {
    @get:Rule val folder = TemporaryFolder()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val container get() = app.container
    private val settings get() = container.settings
    private val manager get() = app.getSystemService(NotificationManager::class.java)
    private val server = MockWebServer()
    private val key = KeyGenerator.getInstance("AES").generateKey()
    private val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
    private val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
    private val pairing = "c482f11a-605b-4e11-b5d0-06fc90728569"
    private val root = "/api/companion/pairing"
    private val inboxPath = "$root/camera-notifications"
    private val endpoint = "https://push.example.invalid/upTopicA"
    private val walk = "20261220-101500-porch"
    private val cat = "20261220-094200-yard"
    private val first = "0d6a6a3e-7f0e-4d0b-9a55-3f2d1c9b8e11"
    private val risen = "1e7b7b4f-8a1f-4e1c-8b66-4a3e2d0c9f22"
    private val other = "2f8c8c5a-9b2a-4f2d-9c77-5b4f3e1d0a33"
    private val testId = "3a9d9d6b-ac3b-4a3e-8d88-6c5a4f2e1b44"
    private val sentence = "Someone stood at the door for two minutes."
    private val version = "3f9c2a7e51b04d68"
    private val requests = ConcurrentLinkedQueue<RecordedRequest>()
    private val bodies = ConcurrentLinkedQueue<Pair<String, String>>()
    /** What the stand-in server holds for this phone, newest first, by id. */
    private val held = LinkedHashMap<String, String>()
    private val seenIds = ConcurrentLinkedQueue<String>()
    @Volatile private var status = 0
    @Volatile private var problem = ""
    @Volatile private var failing: (RecordedRequest) -> Boolean = { true }
    @Volatile private var pushAccepted = true
    @Volatile private var pictureStatus = 0
    @Volatile private var garbage = false
    @Volatile private var dropNext = false
    private var later = 0
    private lateinit var url: String

    private fun notice(
        id: String, kind: String = "first", event: String = walk, visit: String = event, level: String = "concern",
        previous: String? = null, more: Int = 0, created: String = "2026-12-20T10:16:00+00:00",
        expires: String = "2099-01-01T00:00:00+00:00", seen: String? = null,
        thumb: String? = "$root/camera-events/$event/thumb.jpg?kind=subject&size=1&v=$version", text: String? = sentence,
    ): String {
        fun q(value: String?) = value?.let { "\"$it\"" } ?: "null"
        val camera = event.drop(16)
        return """{"id":"$id","kind":"$kind","visit":"$visit","event":"$event","camera":"$camera",
            "camera_name":"${camera.replaceFirstChar { it.uppercase() }}","started_at":"2026-12-20T02:15:00-08:00",
            "level":"$level","current_level":"$level","previous_level":${q(previous)},"sentence":${q(text)},
            "more":$more,"thumb":${q(thumb)},"created_at":"$created","expires_at":"$expires","seen_at":${q(seen)}}"""
    }

    private val testNotice = """{"id":"$testId","kind":"test","visit":null,"event":null,"camera":null,"camera_name":null,
        "started_at":null,"level":null,"current_level":null,"previous_level":null,
        "sentence":"This is a test notification from HavenCore. No camera event happened.","more":0,"thumb":null,
        "created_at":"2026-12-20T10:20:00+00:00","expires_at":"2099-01-01T00:00:00+00:00","seen_at":null}"""

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json")
        .setHeader("Cache-Control", "private, no-store").setBody(body)

    private fun refuse(code: Int, detail: String) = MockResponse().setResponseCode(code)
        .setHeader("Content-Type", "application/json").setBody("""{"detail":"$detail"}""")
        .addHeader("Location", "$url/leak")

    private fun store() = PairingStore(folder.root) { key }
    private fun api() = PairingApi(OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager))

    /** A fresh inbox over the same files, as after the process was killed and started again. */
    private fun newInbox(controller: PairingController? = null): CameraNoticeInbox {
        val store = store()
        val api = api()
        return CameraNoticeInbox(store, controller ?: PairingController(store, api), settings, CameraNotifier(app),
            NoticeLedger(folder.root), api, later = { later++ })
    }

    @Before fun start() {
        val host = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val jpeg = syntheticDoorway()
        server.useHttps(host.sslSocketFactory(), false)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                val path = request.path!!
                val body = request.body.readUtf8()
                bodies.add("${request.method} $path" to body)
                if (dropNext) {
                    dropNext = false
                    return MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START)
                }
                if (request.getHeader("Authorization") != "Bearer synthetic") return refuse(401, "Invalid or missing credential")
                if (path.startsWith("$root/camera-events/")) {
                    return if (pictureStatus != 0) refuse(pictureStatus, "not_found")
                    else MockResponse().setHeader("Content-Type", "image/jpeg").setBody(Buffer().write(jpeg))
                }
                if (!path.startsWith(inboxPath)) return MockResponse().setResponseCode(404)
                if (status != 0 && failing(request)) return refuse(status, problem)
                if (garbage) return json("""{"notifications":[{"id":7},"x",{"id":"$first","kind":"first"}],"push":"yes"}""")
                val name = path.removePrefix(inboxPath)
                val unseen = synchronized(held) { held.values.filter { "\"seen_at\":null" in it } }
                return when {
                    request.method == "POST" && name.isEmpty() ->
                        json("""{"notifications":[${unseen.joinToString(",")}],"push":$pushAccepted}""")
                    request.method == "POST" && name == "/seen" -> {
                        Regex("[0-9a-f-]{36}").findAll(body).forEach { seenIds.add(it.value) }
                        json("""{"seen":1}""")
                    }
                    name.startsWith("?") -> json("""{"notifications":[${synchronized(held) { held.values.joinToString(",") }}]}""")
                    else -> synchronized(held) { held[name.drop(1)] }?.let(::json) ?: refuse(404, "not_found")
                }
            }
        }
        server.start()
        url = server.url("/").toString().removeSuffix("/")
        store().save(Pairing(url, pairing, "Phone", "synthetic", true))
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        manager.cancelAll()
        runBlocking {
            settings.setPushEnabled(true)
            settings.setPushEndpoint(endpoint)
            settings.setWallDisplayEnabled(false)
            settings.setCameraNotify(true)
            settings.setCameraNotifyLock(false)
        }
    }

    @After fun close() {
        server.shutdown()
        runBlocking { settings.setPushEnabled(false); settings.setPushEndpoint(null) }
        // Nothing follows a redirect and the credential goes nowhere but the paired routes.
        assertTrue(requests.none { it.path == "/leak" })
        assertTrue(requests.all { it.path!!.startsWith("$root/camera-notifications") || it.path!!.startsWith("$root/camera-events/") })
        assertTrue(requests.all { it.getHeader("Cache-Control") == "no-store" })
    }

    private fun hold(vararg rows: Pair<String, String>) = synchronized(held) { rows.forEach { held[it.first] = it.second } }
    private fun posted(): List<StatusBarNotification> = manager.activeNotifications.filter { it.id == CameraNotifier.ID }
    private fun paths() = requests.map { "${it.method} ${it.path!!.removePrefix(root)}" }
    private fun asked(prefix: String) = paths().count { it.startsWith(prefix) }
    private val Notification.title get() = extras.getString(Notification.EXTRA_TITLE)
    private val Notification.text get() = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
    private val Notification.big get() = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
    private val Notification.silent get() = groupAlertBehavior == Notification.GROUP_ALERT_SUMMARY
    private fun tag(visit: String) = noticeTag(pairing, visit)

    @Test fun hintFetchesTheNotificationAndPostsIt() = runBlocking {
        hold(first to notice(first))
        newInbox().hint(first)
        assertEquals(listOf("GET /camera-notifications/$first",
            "GET /camera-events/$walk/thumb.jpg?kind=subject&size=1&v=$version"), paths())
        assertEquals("Bearer synthetic", requests.first().getHeader("Authorization"))
        val shown = posted().single()
        assertEquals(tag(walk), shown.tag)
        // The tag is a hash. It names neither the camera nor the time.
        assertFalse(shown.tag.contains("porch") || shown.tag.contains("2026"))
        val notification = shown.notification
        assertEquals(CameraChannels.CONCERN, notification.channelId)
        assertEquals("Porch · Concern", notification.title)
        assertEquals(sentence, notification.text)
        assertEquals(sentence, notification.big)
        assertNotNull(notification.getLargeIcon())
        // The event's start, whatever zone the phone is in.
        assertEquals(java.time.OffsetDateTime.parse("2026-12-20T02:15:00-08:00").toInstant().toEpochMilli(), notification.`when`)
        assertFalse(notification.silent)
        assertTrue(notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
        assertTrue(notification.flags and Notification.FLAG_LOCAL_ONLY != 0)
        assertTrue(notification.actions.isNullOrEmpty())
        assertTrue(notification.contentIntent.isImmutable && notification.deleteIntent.isImmutable)
    }

    @Test fun lockScreenHidesTheContentUnlessChosen() = runBlocking {
        hold(first to notice(first), other to notice(other, event = cat, level = "notable"))
        val inbox = newInbox()
        inbox.hint(first)
        val hidden = posted().single().notification
        assertEquals(Notification.VISIBILITY_PRIVATE, hidden.visibility)
        assertEquals("Camera event at home", hidden.publicVersion.title)
        assertNull(hidden.publicVersion.text)
        assertNull(hidden.publicVersion.getLargeIcon())
        assertFalse(hidden.publicVersion.extras.toString().contains("Porch"))
        settings.setCameraNotifyLock(true)
        inbox.hint(other)
        val open = posted().first { it.tag == tag(cat) }.notification
        assertEquals(Notification.VISIBILITY_PUBLIC, open.visibility)
        assertEquals("Yard · Notable", open.title)
    }

    @Test fun duplicateHintDoesNothing() = runBlocking {
        hold(first to notice(first))
        val inbox = newInbox()
        inbox.hint(first)
        val before = requests.size
        repeat(2) { inbox.hint(first) }
        assertEquals(before, requests.size)
        assertEquals(1, posted().size)
        // Also after it was swiped away: the same id is never shown twice.
        manager.cancel(tag(walk), CameraNotifier.ID)
        inbox.hint(first)
        inbox.sync()
        assertTrue(posted().isEmpty())
    }

    @Test fun escalationReplacesTheVisitAndAlertsAgainOnce() = runBlocking {
        hold(first to notice(first, level = "notable"))
        val inbox = newInbox()
        inbox.hint(first)
        val earlier = posted().single().notification
        assertEquals(CameraChannels.NOTABLE, earlier.channelId)
        assertEquals("Porch · Notable", earlier.title)
        assertFalse(earlier.silent)
        // The same visit rose: a later event of it, told at a higher level.
        val next = "20261220-101800-porch"
        hold(risen to notice(risen, "escalation", event = next, visit = walk, previous = "notable", more = 3,
            created = "2026-12-20T10:19:00+00:00"))
        inbox.hint(risen)
        val now = posted().single()
        assertEquals(tag(walk), now.tag)
        assertEquals(CameraChannels.CONCERN, now.notification.channelId)
        assertEquals("Porch · Now a concern (was notable)", now.notification.title)
        assertEquals("$sentence\nand 3 more events since", now.notification.big)
        assertFalse(now.notification.silent)
        // A further notification of the visit at a level it already alerted for makes no sound.
        hold(other to notice(other, "escalation", event = next, visit = walk, previous = "notable", more = 1,
            created = "2026-12-20T10:21:00+00:00"))
        inbox.hint(other)
        val quiet = posted().single().notification
        assertTrue(quiet.silent)
        assertEquals("$sentence\nand 1 more event since", quiet.big)
        // The earlier notification of the visit arriving late replaces nothing.
        val late = "4b0e0e7c-bd4c-4b4f-9e99-7d6b5a3f2c55"
        hold(late to notice(late, level = "notable", created = "2026-12-20T10:15:30+00:00"))
        inbox.hint(late)
        assertEquals("$sentence\nand 1 more event since", posted().single().notification.big)
        // Swiping the one notification marks every notification of the visit it stood for.
        inbox.dismissed(other)
        assertFalse(inbox.retrySeen())
        assertEquals(setOf(first, risen, other, late), seenIds.toSet())
        assertTrue(posted().isEmpty())
    }

    @Test fun unknownAndMalformedHintsAreIgnored() = runBlocking {
        fun route(text: String) = routePush(text.toByteArray())
        assertEquals(PushRoute.Camera(first), route("""{"type":"camera_hint","id":"$first"}"""))
        assertEquals(PushRoute.Reminder, route("""{"type":"reminder_hint"}"""))
        for (bad in listOf("""{"type":"camera_hint"}""", """{"type":"camera_hint","id":"../me"}""",
            """{"type":"camera_hint","id":7}""", """{"type":"camera_hints","id":"$first"}""",
            """{"type":"visit_hint","id":"$first"}""", """{"id":"$first"}""", "camera_hint", "", "[]", "{", "\u0000\u0001")) {
            assertEquals(bad, PushRoute.Ignore, route(bad))
        }
        // A general message still has a title or a body.
        assertTrue(route("""{"type":"ad_hoc","title":"Selene","body":"Dinner is ready"}""") is PushRoute.General)
        hold(first to notice(first))
        val inbox = newInbox()
        for (bad in listOf(null, "", "not-an-id", "$first/../seen", first.uppercase() + "0")) inbox.hint(bad)
        assertTrue(requests.isEmpty() && posted().isEmpty())
        // An id this phone does not have is 404: nothing is shown, and the inbox is asked instead.
        hold()
        inbox.hint(risen)
        assertEquals(listOf("GET /camera-notifications/$risen", "POST /camera-notifications"), paths().take(2))
    }

    @Test fun malformedAnswersNeverCrash() = runBlocking {
        val inbox = newInbox()
        garbage = true
        inbox.sync()
        inbox.hint(first)
        assertTrue(posted().isEmpty())
        garbage = false
        // A row that is not about the event it names, with a picture address from elsewhere.
        hold(first to notice(first, thumb = "https://pictures.example.invalid/a.jpg"),
            risen to notice(risen).replace("\"camera\":\"porch\"", "\"camera\":\"yard\""),
            other to notice(other, event = cat).replace("\"level\":\"concern\"", "\"level\":\"none\""),
            testId to notice(testId, created = "yesterday"))
        inbox.sync()
        val shown = posted().single().notification
        assertEquals("Porch · Concern", shown.title)
        assertNull(shown.getLargeIcon())
        assertEquals(0, asked("GET /camera-events/"))
        // The id asked for and the id answered differ.
        hold(risen to notice(first))
        inbox.hint(risen)
        assertEquals(1, posted().size)
        // A sentence the server left out, and a camera without a name.
        manager.cancelAll()
        hold(other to notice(other, event = cat, text = null).replace("\"camera_name\":\"Yard\"", "\"camera_name\":null"))
        inbox.hint(other)
        val bare = posted().single().notification
        assertEquals("yard · Concern", bare.title)
        assertEquals("Open the event to see what happened.", bare.text)
    }

    @Test fun everyRefusalIsHandled() = runBlocking {
        val inbox = newInbox()
        hold(first to notice(first))
        inbox.hint(first)
        assertEquals(1, posted().size)
        hold(risen to notice(risen, event = cat))
        // 502, 503, 422 and a dropped connection: nothing new, nothing lost, tried again later.
        for ((code, detail) in listOf(502 to "camera_error", 503 to "camera_unavailable", 422 to "x")) {
            status = code; problem = detail
            inbox.hint(risen)
            inbox.sync()
            assertEquals(1, posted().size)
            assertEquals(NoticeAccess.Unknown, inbox.status.value.access)
        }
        status = 0
        dropNext = true
        inbox.sync()
        assertEquals(1, posted().size)
        inbox.sync()
        assertEquals(2, posted().size)
        assertEquals(NoticeStatus(NoticeAccess.Granted, true), inbox.status.value)

        // 403: not allowed. Nothing stays posted and hints stop until the app is opened again.
        status = 403; problem = "notify_access_required"
        hold(other to notice(other, event = "20261220-111500-porch"))
        inbox.hint(other)
        assertTrue(posted().isEmpty())
        assertEquals(NoticeAccess.NotGranted, inbox.status.value.access)
        status = 0
        val quiet = requests.size
        inbox.hint(other)
        inbox.refresh(network = true)
        assertEquals(quiet, requests.size)
        // Opening the app asks again. What was shown before is not shown twice.
        inbox.sync()
        assertEquals(listOf(tag("20261220-111500-porch")), posted().map { it.tag })
        assertEquals(NoticeAccess.Granted, inbox.status.value.access)

        status = 403; problem = "HTTPS required"
        inbox.sync()
        assertTrue(posted().isEmpty())
        assertEquals(NoticeAccess.NotGranted, inbox.status.value.access)

        // 401: the pairing was revoked. Nothing stays posted or on disk.
        status = 0
        val more = "5c1f1f8d-ce5d-4c5a-8f00-8e7c6b4a3d66"
        hold(more to notice(more, event = "20261220-121500-porch"))
        inbox.sync()
        assertEquals(1, posted().size)
        status = 401; problem = "Invalid or missing credential"
        inbox.sync()
        assertTrue(posted().isEmpty())
        assertEquals(NoticeAccess.Revoked, inbox.status.value.access)
        assertFalse(folder.root.resolve("camera-notices.v1").exists())

        // An older server has no such route.
        status = 404; problem = "Not Found"
        inbox.sync()
        assertEquals(NoticeAccess.Unsupported, inbox.status.value.access)
    }

    @Test fun goneEventOrWithdrawnCameraTakesItsNotificationDown() = runBlocking {
        hold(first to notice(first), other to notice(other, event = cat, level = "notable"))
        val inbox = newInbox()
        inbox.sync()
        assertEquals(setOf(tag(walk), tag(cat)), posted().map { it.tag }.toSet())
        // The yard camera was withdrawn: its notification is 404 by id and no longer listed.
        synchronized(held) { held.remove(other) }
        inbox.hint(risen)
        assertEquals(listOf(tag(walk)), posted().map { it.tag })
        // An event that was deleted goes with the next catch-up as well.
        synchronized(held) { held.clear() }
        inbox.sync()
        assertTrue(posted().isEmpty())
    }

    @Test fun catchUpPostsWhatWasMissedOncePerVisitWithOneSound() = runBlocking {
        val later = "20261220-101800-porch"
        hold(
            // Newest first, as the server lists them.
            testId to testNotice,
            risen to notice(risen, "escalation", event = later, visit = walk, previous = "notable",
                created = "2026-12-20T10:19:00+00:00"),
            first to notice(first, level = "notable"),
            other to notice(other, event = cat, level = "notable", created = "2026-12-20T09:43:00+00:00"),
            "6d2a2a9e-df6e-4d6b-9a11-9f8d7c5b4e77" to notice("6d2a2a9e-df6e-4d6b-9a11-9f8d7c5b4e77",
                event = "20261219-230000-porch", seen = "2026-12-20T07:00:00+00:00"),
            "7e3b3b0f-ea7f-4e7c-8b22-0a9e8d6c5f88" to notice("7e3b3b0f-ea7f-4e7c-8b22-0a9e8d6c5f88",
                event = "20261219-120000-yard", expires = "2020-01-01T00:00:00+00:00"),
        )
        // The stand-in lists an expired row too, as a server with another clock might.
        val inbox = newInbox()
        inbox.sync()
        assertEquals("""{"endpoint":"$endpoint"}""", bodies.first { it.first == "POST /api/companion/pairing/camera-notifications" }.second)
        val shown = posted().associateBy { it.tag }
        // One per visit: the risen walk, the cat and the test. Not the seen one, not the expired one.
        assertEquals(setOf(tag(walk), tag(cat), tag(testId)), shown.keys)
        assertEquals("Porch · Now a concern (was notable)", shown.getValue(tag(walk)).notification.title)
        // One sound for the whole batch, for the gravest.
        assertEquals(listOf(tag(walk)), shown.values.filterNot { it.notification.silent }.map { it.tag })
        val test = shown.getValue(tag(testId)).notification
        assertEquals(CameraChannels.NOTABLE, test.channelId)
        assertEquals("Test · Camera notifications", test.title)
        assertEquals("This is a test notification from HavenCore. No camera event happened.", test.text)
        assertEquals("HavenCore test notification", test.publicVersion.title)
        assertNull(test.contentIntent.let { shadowOf(it).savedIntent.getStringExtra(CameraNotifier.EXTRA_EVENT) })
        // Asking again shows nothing twice and makes no sound.
        manager.cancelAll()
        inbox.sync()
        assertTrue(posted().isEmpty())
    }

    @Test fun pushRefusedOrOffStillCatchesUp() = runBlocking {
        hold(first to notice(first))
        pushAccepted = false
        val inbox = newInbox()
        inbox.sync()
        assertEquals(NoticeStatus(NoticeAccess.Granted, false), inbox.status.value)
        assertEquals(1, posted().size)
        // Push turned off on the phone: the server is told to send no hints, and is still asked.
        settings.setPushEnabled(false)
        hold(other to notice(other, event = cat))
        inbox.sync()
        assertEquals("""{"endpoint":null}""", bodies.last { it.first.endsWith("/camera-notifications") }.second)
        assertEquals(2, posted().size)
    }

    @Test fun expiredNotificationsAreNotPosted() = runBlocking {
        hold(first to notice(first, expires = "2020-01-01T00:00:00+00:00"))
        val inbox = newInbox()
        inbox.hint(first)
        inbox.sync()
        assertTrue(posted().isEmpty())
        assertEquals(0, asked("GET /camera-events/"))
        // It is remembered, so it is not fetched again for a repeated hint.
        val before = requests.size
        inbox.hint(first)
        assertEquals(before, requests.size)
    }

    @Test fun channelsFollowTheLevel() {
        CameraChannels.register(app)
        val concern = manager.getNotificationChannel(CameraChannels.CONCERN)
        val notable = manager.getNotificationChannel(CameraChannels.NOTABLE)
        assertEquals("Camera: concern", concern.name)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, concern.importance)
        assertEquals("Camera: notable", notable.name)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, notable.importance)
        assertEquals(CameraChannels.CONCERN, CameraChannels.of("concern"))
        assertEquals(CameraChannels.NOTABLE, CameraChannels.of("notable"))
        assertEquals(CameraChannels.NOTABLE, CameraChannels.of(null))
        // The owner's own choice in Android settings is left alone.
        notable.importance = NotificationManager.IMPORTANCE_LOW
        manager.createNotificationChannel(notable)
        CameraChannels.register(app)
        assertEquals(NotificationManager.IMPORTANCE_LOW, manager.getNotificationChannel(CameraChannels.NOTABLE).importance)
        manager.deleteNotificationChannel(CameraChannels.NOTABLE)
    }

    @Test fun deniedAndroidPermissionPostsNothingAndTriesAgain() = runBlocking {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        hold(first to notice(first))
        val inbox = newInbox()
        inbox.hint(first)
        inbox.sync()
        assertTrue(posted().isEmpty())
        assertEquals(0, asked("GET /camera-events/"))
        assertEquals(NoticeAccess.Granted, inbox.status.value.access)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        inbox.sync()
        assertEquals("Porch · Concern", posted().single().notification.title)
        // A channel the owner blocked in Android settings shows nothing either.
        manager.cancelAll()
        CameraChannels.register(app)
        val blocked = manager.getNotificationChannel(CameraChannels.NOTABLE)
        blocked.importance = NotificationManager.IMPORTANCE_NONE
        manager.createNotificationChannel(blocked)
        hold(other to notice(other, event = cat, level = "notable"))
        inbox.hint(other)
        assertTrue(posted().isEmpty())
        manager.deleteNotificationChannel(CameraChannels.NOTABLE)
    }

    @Test fun seenIsSentWhenOpenedOrSwipedAndRetried() = runBlocking {
        hold(first to notice(first), other to notice(other, event = cat))
        val inbox = newInbox()
        ReflectionHelpers.setField(container, "cameraNotices", inbox)
        inbox.sync()
        val shown = posted().first { it.tag == tag(walk) }.notification
        // The tap carries the two ids and nothing else.
        val tap = shadowOf(shown.contentIntent).savedIntent
        assertEquals(setOf(CameraNotifier.EXTRA_NOTICE, CameraNotifier.EXTRA_EVENT), tap.extras!!.keySet())
        assertEquals(first, tap.getStringExtra(CameraNotifier.EXTRA_NOTICE))
        assertEquals(walk, tap.getStringExtra(CameraNotifier.EXTRA_EVENT))
        assertEquals(MainActivity::class.java.name, tap.component!!.className)
        // Swiped away while offline: the mark is on disk at once and a job is asked for.
        status = 503; problem = "camera_unavailable"
        shown.deleteIntent.send()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, later)
        assertTrue(inbox.retrySeen())
        assertTrue(seenIds.isEmpty())
        // After a restart the mark is still there and goes out with the next try.
        status = 0
        val again = newInbox()
        assertFalse(again.retrySeen())
        assertEquals(listOf(first), seenIds.toList())
        assertEquals("""{"ids":["$first"]}""", bodies.last { it.first.endsWith("/seen") }.second)
        assertFalse(again.retrySeen())
        // The refused try and the one that went through.
        assertEquals(2, asked("POST /camera-notifications/seen"))
        // Opened in the app: the posted notification goes and the mark is sent.
        again.seen(listOf(other, "not-an-id"))
        val deadline = System.currentTimeMillis() + 8000
        while (seenIds.size < 2 && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertEquals(listOf(first, other), seenIds.toList())
        assertTrue(posted().none { it.tag == tag(cat) })
        // A mark the server refuses for good is dropped, not retried for ever.
        status = 403; problem = "notify_access_required"; failing = { it.path!!.endsWith("/seen") }
        again.dismissed(first)
        assertFalse(again.retrySeen())
        status = 0
        assertFalse(again.retrySeen())
        assertEquals(4, asked("POST /camera-notifications/seen"))
    }

    @Test fun seenJobIsPersistedAndNeedsANetwork() {
        scheduleSeen(app)
        scheduleSeen(app)
        val job = app.getSystemService(JobScheduler::class.java).allPendingJobs.single { it.service.className == CameraSeenService::class.java.name }
        assertTrue(job.isPersisted)
        assertNotNull(job.requiredNetwork)
        assertTrue(job.extras.isEmpty)
    }

    @Test fun processDeathBetweenHintAndPickupLosesAndRepeatsNothing() = runBlocking {
        hold(first to notice(first))
        // The hint arrived, and the process died before anything was fetched.
        status = 503; problem = "camera_unavailable"
        newInbox().hint(first)
        assertTrue(posted().isEmpty())
        status = 0
        // The next start asks for what was not seen and posts it once.
        newInbox().sync()
        assertEquals(1, posted().size)
        // Killed again. A late copy of the hint and another start show nothing new, also after
        // the notification was swiped away.
        val before = asked("GET /camera-notifications/")
        val reborn = newInbox()
        reborn.hint(first)
        assertEquals(before, asked("GET /camera-notifications/"))
        manager.cancelAll()
        reborn.sync()
        newInbox().sync()
        assertTrue(posted().isEmpty())
    }

    @Test fun onlyIdsTimesAndHashesReachTheDisk() = runBlocking {
        hold(first to notice(first), testId to testNotice)
        val inbox = newInbox()
        inbox.sync()
        inbox.dismissed(first)
        val kept = folder.root.resolve("camera-notices.v1").readText()
        assertTrue(kept.contains(first) && kept.contains(pairing))
        for (private in listOf("porch", "Porch", walk, "door", "test notification", "synthetic", "thumb", url, endpoint, "concern")) {
            assertFalse(private, kept.contains(private))
        }
        assertEquals(listOf("camera-notices.v1", "pairing.v1"), folder.root.list()!!.sorted())
    }

    @Test fun switchedOffPhoneWallModeAndAnotherPairingDoNothing() = runBlocking {
        hold(first to notice(first))
        val inbox = newInbox()
        settings.setCameraNotify(false)
        inbox.hint(first)
        inbox.sync()
        assertTrue(requests.isEmpty() && posted().isEmpty())
        settings.setCameraNotify(true)
        settings.setWallDisplayEnabled(true)
        inbox.hint(first)
        inbox.sync()
        assertFalse(inbox.retrySeen())
        assertTrue(requests.isEmpty() && posted().isEmpty())
        settings.setWallDisplayEnabled(false)
        inbox.sync()
        assertEquals(1, posted().size)
        // Another pairing starts with an empty book and never sends the old one's marks.
        inbox.dismissed(first)
        val next = "d593a22b-716c-4f22-a6e1-17ad01839670"
        store().save(Pairing(url, next, "Phone", "synthetic", true))
        val fresh = newInbox()
        assertFalse(fresh.retrySeen())
        assertEquals(0, asked("POST /camera-notifications/seen"))
        fresh.sync()
        assertEquals(listOf(noticeTag(next, walk)), posted().map { it.tag })
        // Without a pairing nothing is asked at all.
        store().forget()
        val quiet = requests.size
        newInbox().apply { hint(risen); sync() }
        assertEquals(quiet, requests.size)
    }

    private fun waitFor(what: String, check: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!check()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("Waiting for $what. Requests ${paths()}")
            Thread.sleep(25)
        }
    }

    @Test fun registrationFollowsPushTheSwitchAndThePairing() {
        hold(first to notice(first))
        val store = store()
        val controller = PairingController(store, api())
        val inbox = newInbox(controller)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        fun registrations() = bodies.filter { it.first.endsWith("/camera-notifications") }.map { it.second }
        try {
            inbox.observe(scope)
            // Paired with push ready: the endpoint is registered and the catch-up posts.
            waitFor("the first registration") { registrations().size == 1 && posted().size == 1 }
            assertEquals("""{"endpoint":"$endpoint"}""", registrations().last())
            // The distributor handed out another endpoint.
            runBlocking { settings.setPushEndpoint("https://push.example.invalid/upTopicB") }
            waitFor("the new endpoint") { registrations().size == 2 }
            assertEquals("""{"endpoint":"https://push.example.invalid/upTopicB"}""", registrations().last())
            // Push turned off on the phone.
            runBlocking { settings.setPushEnabled(false) }
            waitFor("the withdrawal for push off") { registrations().size == 3 }
            assertEquals("""{"endpoint":null}""", registrations().last())
            runBlocking { settings.setPushEnabled(true) }
            waitFor("push on again") { registrations().size == 4 }
            // This phone's own switch: hints stop, what is posted goes, nothing more is asked.
            runBlocking { settings.setCameraNotify(false) }
            waitFor("the withdrawal for the switch") { registrations().size == 5 && posted().isEmpty() }
            assertEquals("""{"endpoint":null}""", registrations().last())
            runBlocking { settings.setCameraNotify(true) }
            waitFor("the switch on again") { registrations().size == 6 }
            assertTrue(registrations().last().contains("upTopicB"))
            // Signing out on the phone says goodbye first, then clears everything.
            hold(other to notice(other, event = cat))
            runBlocking { inbox.sync() }
            assertEquals(1, posted().size)
            val before = registrations().size
            controller.forget()
            waitFor("the sign-out") { store.read() == null && posted().isEmpty() && inbox.status.value == NoticeStatus() &&
                !folder.root.resolve("camera-notices.v1").exists() }
            assertEquals("""{"endpoint":null}""", registrations()[before])
            assertEquals(before + 1, registrations().size)
        } finally {
            scope.cancel()
        }
    }

    @Test fun pictureComesOnlyFromThePairedRouteAndIsOptional() = runBlocking {
        hold(first to notice(first))
        pictureStatus = 503
        val inbox = newInbox()
        inbox.hint(first)
        val plain = posted().single().notification
        assertNull(plain.getLargeIcon())
        assertEquals(sentence, plain.text)
        // A server that does not know the small pictures answers 404, and the first picture is used.
        pictureStatus = 404
        hold(other to notice(other, event = cat, level = "notable"))
        inbox.hint(other)
        assertTrue(paths().containsAll(listOf("GET /camera-events/$cat/thumb.jpg?kind=subject&size=1&v=$version",
            "GET /camera-events/$cat/thumb.jpg")))
        assertTrue(requests.all { it.requestUrl!!.host == "localhost" && it.requestUrl!!.port == server.port })
    }
}
