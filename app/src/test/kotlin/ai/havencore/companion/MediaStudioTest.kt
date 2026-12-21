package ai.havencore.companion

import ai.havencore.companion.net.*
import ai.havencore.companion.ui.studio.*
import android.Manifest
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.media.MediaPlayer
import android.provider.Settings
import android.widget.VideoView
import androidx.core.view.allViews
import org.robolectric.Robolectric
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import android.app.Activity
import android.content.Intent
import android.graphics.*
import android.net.Uri
import android.os.Looper
import android.provider.MediaStore
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.robolectric.util.ReflectionHelpers
import javax.crypto.KeyGenerator
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.*
import okio.Buffer
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h840dp-mdpi")
class MediaStudioTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    private val app get() = getApplicationContext<HavenCoreApp>()
    private val server = MockWebServer()
    private val url get() = server.url("/").toString().trimEnd('/')
    private val posts = ConcurrentLinkedQueue<RecordedRequest>()
    private val paths = ConcurrentLinkedQueue<String>()
    @Volatile private var stage = "done"
    @Volatile private var offline = false
    @Volatile private var enhanced = false
    @Volatile private var rewrite = "A watercolor landscape with paper hills in the last warm light of day. " +
        "Thin sheets of green paper overlap in the foreground, each edge picked out in gold. " +
        "On the right, the slope curls into a narrow ribbon and casts a shadow on the valley below. " +
        "The sun hangs just above the ridge, with a halo of pale peach fading into the blue sky. " +
        "The visible grain of the paper softens the silhouettes of the distant peaks. " +
        "The contrast between cool shadows and warm highlights gives the simple composition a quiet sense of depth."
    private val imageCapabilities = """{"status":"healthy","job_grants":true,"enhance":true,
        "aspect_ratios":[{"ratio":"1:1","width":1024,"height":1024},
        {"ratio":"4:3","width":1152,"height":864},{"ratio":"3:4","width":864,"height":1152},
        {"ratio":"3:2","width":1248,"height":832},{"ratio":"2:3","width":832,"height":1248},
        {"ratio":"16:9","width":1536,"height":864},{"ratio":"9:16","width":864,"height":1536}]}"""
    @Volatile private var fail = false
    @Volatile private var delayAnswer = false
    private val gate = CountDownLatch(1)
    @Volatile private var brokenOutput = false
    private lateinit var day: ByteArray
    private lateinit var dusk: ByteArray

    private fun scene(night: Boolean): ByteArray {
        val image = Bitmap.createBitmap(640, 540, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val brush = Paint(Paint.ANTI_ALIAS_FLAG)
        val sky = if (night) Color.rgb(39, 46, 88) else Color.rgb(143, 194, 209)
        val sun = if (night) Color.rgb(249, 209, 162) else Color.rgb(255, 247, 203)
        brush.shader = LinearGradient(0f, 0f, 0f, 370f, sky, Color.rgb(251, 169, 119), Shader.TileMode.CLAMP)
        canvas.drawPaint(brush)
        brush.shader = null
        brush.color = sun
        canvas.drawCircle(if (night) 445f else 190f, 190f, 76f, brush)
        for (layer in 0..2) {
            brush.color = Color.rgb(71 - 25 * layer, 103 - layer * 24, 128 - layer * 26)
            val path = Path().apply {
                moveTo(0f, 540f)
                for (i in 0..640) {
                    val hill = 260 + 65 * layer + 54 * kotlin.math.sin(i * .011 + 3 * layer)
                    lineTo(i.toFloat(), hill.toFloat())
                }
                lineTo(640f, 540f)
            }
            canvas.drawPath(path, brush)
        }
        return ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private val token = "a".repeat(43)
    private val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
    private val host = HandshakeCertificates.Builder().heldCertificate(cert).build()

    @Before fun setup() {
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        val client = OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager).build()
        val key = KeyGenerator.getInstance("AES").generateKey()
        ReflectionHelpers.setField(app.container, "http", client)
        ReflectionHelpers.setField(app.container, "imageKey", { key })
        ReflectionHelpers.setField(app.container, "visionApi", VisionApi(client))
        server.useHttps(host.sslSocketFactory(), false)
        day = scene(false)
        dusk = scene(true)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path!!
                paths.add(path)
                if (request.method == "POST") {
                    posts.add(request)
                    if (delayAnswer) gate.await(10, TimeUnit.SECONDS)
                    if (fail) return MockResponse().setResponseCode(503).addHeader("Retry-After", "0")
                }
                if (path.startsWith("/api/comfy/jobs/") && request.getHeader("Authorization") != "Bearer $token")
                    return MockResponse().setResponseCode(401)
                return when (path) {
                    "/api/comfy/health", "/api/vision/health", "/api/stt/health" ->
                        if (offline && path.contains("comfy")) MockResponse().setResponseCode(502)
                        else if (enhanced && path.contains("comfy")) MockResponse().setBody(imageCapabilities)
                        else MockResponse().setBody("""{"status":"healthy","job_grants":true}""")
                    "/api/comfy/enhance" -> MockResponse().setBody("""{"prompt":"$rewrite"}""")
                    "/api/comfy/jobs" -> MockResponse().setBody("""{"job_id":"job-1","status":"pending","access_token":"$token"}""")
                    "/api/comfy/jobs/job-1" -> when (val state = stage) {
                        "denied" -> MockResponse().setResponseCode(401)
                        "unsafe" -> MockResponse().setBody("""{"job_id":"job-1","status":"done",
                            "images":[{"url":"//external.invalid/day.png"}]}""")
                        "missing" -> MockResponse().setResponseCode(404)
                        "down" -> MockResponse().setResponseCode(502)
                        else -> MockResponse().setBody("""{"job_id":"job-1","status":"$state","elapsed_ms":17005,
                            "images":[{"filename":"day.png","url":"/api/comfy/jobs/job-1/outputs/0"},
                            {"filename":"dusk.png","url":"/api/comfy/jobs/job-1/outputs/1"}]}""")
                    }
                    "/api/comfy/jobs/job-1/outputs/0", "/api/comfy/jobs/job-1/outputs/1" -> MockResponse().setHeader("Content-Type", "image/png")
                        .setBody(Buffer().write(when {
                            brokenOutput -> byteArrayOf(1)
                            path.endsWith("0") -> day
                            else -> dusk
                        }))
                    "/api/vision/ask" -> MockResponse().setBody("""{"response":"The sun is behind three hills.",
                        "model":"Example Vision","latency_ms":735,"usage":{"total_tokens":121}}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        runBlocking {
            app.container.settings.update(url, "Phone")
            app.container.settings.setDefaultAssistantPromptSeen(true)
            app.container.settings.setWallDisplayEnabled(false)
            app.container.settings.setDynamicColor(false)
        }
    }

    @After fun close() {
        gate.countDown()
        server.shutdown()
    }
    private fun tap(text: String) = ui.onNodeWithText(text).performClick()
    private fun icon(description: String) = ui.onNodeWithContentDescription(description).performClick()
    private fun await(text: String) = ui.awaitContent(text)
    private fun edit(text: String) = ui.onNode(hasSetTextAction()).performTextReplacement(text)
    private fun ActivityScenario<MainActivity>.render(name: String) {
        ui.waitForIdle()
        onActivity { renderScreen(name, it, "hc11") }
        Snapshot.sendApplyNotifications()
    }

    private fun renderWindow(name: String, node: SemanticsNodeInteraction) {
        val root = node.fetchSemanticsNode().root as androidx.compose.ui.platform.ViewRootForTest
        ui.runOnIdle { renderView(name, root.view, "hc11") }
    }

    private fun open(image: Boolean, block: ActivityScenario<MainActivity>.() -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Create")
            tap("Create")
            val page = app.getString(if (image) R.string.home_image else R.string.home_vision)
            await(page)
            await("Ready")
            it.render("create")
            tap(page)
            if (!image || !offline) await("Ready")
            it.block()
        }
    }

    @Test fun controlsPollingAndSelectedExport() = open(true) {
        ui.onNodeWithText("Enhance").assertDoesNotExist()
        ui.onNodeWithText("Aspect ratio").assertDoesNotExist()
        ui.onNodeWithText("Generate").assertIsNotEnabled()
        edit("Paper hills at sunset, fading into a blue sky.")
        tap("Generation settings")
        await("Seed")
        ui.onNodeWithText("Negative prompt").assertDoesNotExist()
        ui.onNodeWithText("Seed").performTextReplacement("0")
        ui.onNodeWithText("Steps").performTextReplacement("0")
        ui.onNodeWithText("Apply settings").assertIsNotEnabled()
        ui.onNodeWithText("Steps").performTextReplacement("24")
        renderWindow("settings", ui.onNodeWithText("Apply settings"))
        ui.onNodeWithText("Apply settings").performClick()
        await("Custom settings")
        render("editor")
        stage = "pending"
        tap("Generate")
        await("Queued or generating · 0:17")
        render("queued")
        recreate()
        await("Queued or generating · 0:17")
        icon("Back")
        stage = "down"
        tap("Generate image")
        await(app.getString(R.string.image_poll_error))
        render("paused")
        stage = "done"
        tap("Retry")
        await("Save")
        assertEquals(1, posts.size)
        val body = posts.single().body.readUtf8()
        assertFalse(body.contains("negative_prompt"))
        assertEquals(ImageRequest("Paper hills at sunset, fading into a blue sky.", 0, 24),
            HavenJson.decodeFromString<ImageRequest>(body))
        render("result")
        ui.onNodeWithContentDescription("Image 1 of 2").performClick()
        await("Image 1 of 2")
        renderWindow("full", ui.onNodeWithContentDescription("Zoom in"))
        icon("Zoom in")
        icon("Fit to screen")
        icon("Close")
        tap("Compare")
        ui.waitUntil(5000) {
            ui.onAllNodesWithContentDescription("Image 2 of 2").fetchSemanticsNodes().isNotEmpty()
        }
        render("compare")
        icon("Next image")
        await("Image 2 of 2")
        await("Save")
        val output = ByteArrayOutputStream()
        tap("Save")
        onActivity {
            val save = shadowOf(it).nextStartedActivityForResult
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, shadowOf(app).nextStartedActivity.action)
            assertEquals("image/png", save.intent.type)
            val target = Uri.parse("content://test/result")
            shadowOf(app.contentResolver).registerOutputStream(target, output)
            it.activityResultRegistry.dispatchResult(save.requestCode, Activity.RESULT_OK, Intent().setData(target))
        }
        await("Image saved")
        val actual = BitmapFactory.decodeByteArray(output.toByteArray(), 0, output.size())
        assertEquals(BitmapFactory.decodeByteArray(dusk, 0, dusk.size).getPixel(445, 190), actual.getPixel(445, 190))
        attachTestFileProvider(app)
        tap("Share")
        val chooser = shadowOf(app).nextStartedActivity
        val intent = requireNotNull(chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals("image/png", intent.type)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, intent.flags)
        assertEquals(1, intent.clipData!!.itemCount)
        val uri = intent.clipData!!.getItemAt(0).uri
        assertTrue(uri.path!!.startsWith("/art/"))
        assertArrayEquals(output.toByteArray(), File(app.cacheDir, "image-output/${uri.lastPathSegment}").readBytes())
        tap("Edit prompt")
        await("Paper hills at sunset, fading into a blue sky.")
        assertEquals(1, posts.size)
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.3f)
    fun failureAndRecoveryNeverRepeatSubmission() {
        offline = true
        open(true) {
            await(app.getString(R.string.image_offline))
            edit("Sunrise")
            render("offline")
            ui.onNodeWithText("Generate").assertIsNotEnabled()
            offline = false
            tap("Retry")
            await("Ready")
            fail = true
            tap("Generate")
            await(app.getString(R.string.image_submit_error))
            assertEquals("""{"prompt":"Sunrise"}""", posts.single().body.readUtf8())
            fail = false
            stage = "missing"
            await("Ready")
            tap("Generate")
            await(app.getString(R.string.image_expired))
            render("expired")
            assertEquals(2, posts.size)
            stage = "error"
            await("Ready")
            tap("Generate")
            await(app.getString(R.string.image_job_error))
            stage = "done"
            brokenOutput = true
            await("Ready")
            tap("Generate")
            await(app.getString(R.string.image_unavailable))
            ui.onNodeWithText("Save").assertDoesNotExist()
            brokenOutput = false
            tap("Retry")
            await("Save")
            render("narrow")
            assertEquals(4, posts.size)
        }
    }

    private fun ActivityScenario<MainActivity>.pick(data: ByteArray?) {
        tap("Gallery")
        onActivity {
            val picker = shadowOf(it).nextStartedActivityForResult
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.intent.action)
            val uri = Uri.parse("content://gallery/secret-name.png")
            if (data != null) shadowOf(app.contentResolver).registerInputStream(uri, data.inputStream())
            it.activityResultRegistry.dispatchResult(picker.requestCode,
                if (data != null) Activity.RESULT_OK else Activity.RESULT_CANCELED, Intent().setData(uri))
        }
    }

    @Test @Config(qualifiers = "+night")
    fun galleryReviewFailureRetryAndDraft() = open(false) {
        render("empty")
        pick(null)
        pick(byteArrayOf(1))
        await(app.getString(R.string.vision_import_error))
        pick(day)
        await("Question")
        tap("Read text")
        await(app.getString(R.string.vision_read))
        edit("How many hills are there?")
        render("preview")
        recreate()
        await("Ready")
        await("How many hills are there?")
        assertTrue(posts.isEmpty())
        fail = true
        tap("Analyze")
        await(app.getString(R.string.vision_error))
        render("retry")
        assertEquals(1, posts.size)
        val first = posts.single().body.readUtf8()
        assertTrue(first.contains("How many hills are there?"))
        assertTrue(first.contains("image/jpeg"))
        assertFalse(first.contains("secret-name"))
        fail = false
        tap("Analyze")
        await("The sun is behind three hills.")
        await("Example Vision · 735 ms · Tokens 121")
        render("answer")
        edit("Edited description")
        tap("Open chat draft")
        await("Edited description")
        ui.onNodeWithContentDescription(app.getString(R.string.chat_send)).assertExists()
        assertEquals(2, posts.size)
    }

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun cameraDenialCancellationAndReplacementStayLocal() = open(false) {
        tap("Camera")
        onActivity {
            val request = shadowOf(it).lastRequestedPermission
            it.activityResultRegistry.dispatchResult(request.requestCode, Activity.RESULT_CANCELED, null)
        }
        await(app.getString(R.string.vision_denied))
        render("denied")
        attachTestFileProvider(app)
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        for (cancel in listOf(true, false)) {
            tap("Camera")
            onActivity {
                val camera = shadowOf(it).nextStartedActivityForResult
                assertEquals(MediaStore.ACTION_IMAGE_CAPTURE, camera.intent.action)
                val uri = camera.intent.getParcelableExtra(MediaStore.EXTRA_OUTPUT, Uri::class.java)!!
                assertTrue(uri.path!!.startsWith("/capture/"))
                val file = File(app.cacheDir, "vision-camera/${uri.lastPathSegment}")
                file.writeBytes(dusk)
                it.activityResultRegistry.dispatchResult(camera.requestCode,
                    if (cancel) Activity.RESULT_CANCELED else Activity.RESULT_OK, null)
                if (cancel) assertFalse(file.exists())
            }
        }
        await("Question")
        render("camera")
        assertTrue(File(app.cacheDir, "vision-camera").listFiles()!!.isEmpty())
        pick(day)
        await("Analyze")
        ui.waitUntil(5000) { File(app.cacheDir, "vision-input").listFiles()!!.size == 1 }
        icon("Remove media")
        await(app.getString(R.string.vision_title))
        assertTrue(posts.isEmpty())
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1000dp-night-mdpi")
    fun wallAndServerSwitchHideDrafts() {
        runBlocking { app.container.settings.setDynamicColor(true) }
        open(true) {
            edit("Rolling hills")
            tap("Generate")
            await("Save")
            render("tablet")
            runBlocking { app.container.settings.update("$url/other", "Phone") }
            await("History")
            tap("Create")
            tap("Generate image")
            await("Prompt")
            ui.onNodeWithText("Rolling hills").assertDoesNotExist()
            runBlocking { app.container.settings.setWallDisplayEnabled(true) }
            await("Conversations")
            ui.onNodeWithText("Create").assertDoesNotExist()
            assertEquals(1, posts.size)
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-mdpi", fontScale = 1.3f)
    fun largeTextVisionControlsAndCleartextGenerationGate() = open(false) {
        pick(day)
        await("Analyze")
        ui.onNodeWithText("Question").assertIsDisplayed()
        render("vision-narrow")
        ui.onNodeWithContentDescription("Remove media").performScrollTo().assertIsDisplayed()
        render("vision-scrolled")
        icon("Remove media")
        runBlocking { app.container.settings.update(url.replace("https:", "http:"), "Phone") }
        await("History")
        tap("Create")
        tap("Generate image")
        await(app.getString(R.string.image_https))
        edit("Local only")
        ui.onNodeWithText("Generate").assertIsNotEnabled()
        render("https")
        assertTrue(posts.isEmpty())
    }

    @Test fun cancelAnalysisAndReturnWithoutResending() {
        val scale = Settings.Global.ANIMATOR_DURATION_SCALE
        val previous = Settings.Global.getFloat(app.contentResolver, scale, 1f)
        try {
            Settings.Global.putFloat(app.contentResolver, scale, 0f)
            open(false) {
                pick(day)
                await("Analyze")
                edit("Keep this question")
                delayAnswer = true
                tap("Analyze")
                await("Cancel")
                ui.waitUntil(5000) { posts.size == 1 }
                render("analyzing")
                tap("Cancel")
                gate.countDown()
                await("Analyze")
                icon("Back")
                tap("Ask about an image or clip")
                await("Keep this question")
                ui.onNodeWithText("Open chat draft").assertDoesNotExist()
                assertEquals(1, posts.size)
            }
        } finally {
            Settings.Global.putFloat(app.contentResolver, scale, previous)
        }
    }

    class Movies : ContentProvider() {
        override fun onCreate() = true
        override fun getType(uri: Uri) = "video/mp4"
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                           selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }

    @Test fun videoRequiresLocalPreparationAndExplicitTap() = open(false) {
        tap("Gallery")
        onActivity {
            val picker = shadowOf(it).nextStartedActivityForResult
            Robolectric.setupContentProvider(Movies::class.java, "movies")
            val uri = Uri.parse("content://movies/sample.mp4")
            shadowOf(app.contentResolver).registerInputStream(uri, "Movie sample".byteInputStream())
            it.activityResultRegistry.dispatchResult(picker.requestCode, Activity.RESULT_OK, Intent().setData(uri))
        }
        await("Analyze")
        ui.onNodeWithText("Analyze").assertIsNotEnabled()
        onActivity {
            val video = it.window.decorView.allViews.filterIsInstance<VideoView>().single()
            val shadow = shadowOf(video)
            assertEquals(File(app.cacheDir, "vision-input"), File(shadow.videoPath).parentFile)
            val player = object : MediaPlayer() {
                override fun getVideoWidth() = 640
                override fun getDuration() = 4500
            }
            shadow.onPreparedListener.onPrepared(player)
            player.release()
        }
        await("0:04")
        icon("Play clip")
        icon("Pause clip")
        assertTrue(posts.isEmpty())
        tap("Analyze")
        await("Review answer")
        assertTrue(posts.single().body.readUtf8().contains("Movie sample"))
    }

    @Test fun changedGrantAndUntrustedResultCannotLoad() = open(true) {
        edit("A landscape")
        stage = "denied"
        tap("Generate")
        await(app.getString(R.string.image_expired))
        stage = "unsafe"
        await("Ready")
        tap("Generate")
        await(app.getString(R.string.image_no_results))
        await("Ready")
        stage = "pending"
        tap("Generate")
        await("Stop checking")
        tap("Stop checking")
        await(app.getString(R.string.image_stopped))
        ui.onNodeWithText("A landscape").assertExists()
        assertEquals(3, posts.size)
        assertFalse(paths.any { it.contains("/outputs/") })
    }

    @Test fun ratioAndEditableEnhancementSurviveRotation() {
        enhanced = true
        open(true) {
            await("1:1 · 1024 × 1024")
            ui.onNodeWithText("Enhance").assertIsNotEnabled()
            edit("Paper hills")
            tap("Aspect ratio")
            await("4:3 · 1152 × 864")
            renderWindow("ratios", ui.onNodeWithText("4:3 · 1152 × 864"))
            tap("4:3 · 1152 × 864")
            await("Enhance")
            render("enhance-editor")
            tap("Enhance")
            await("Use enhanced prompt")
            val request = posts.single()
            assertEquals("/api/comfy/enhance", request.path)
            assertNull(request.getHeader("Authorization"))
            assertEquals(ImageRequest("Paper hills", aspectRatio = "4:3"),
                HavenJson.decodeFromString<ImageRequest>(request.body.readUtf8()))
            renderWindow("enhance-preview", ui.onNodeWithText("Use enhanced prompt"))
            ui.onNodeWithText("Enhanced prompt").performTextReplacement("Blue paper hills")
            recreate()
            await("Blue paper hills")
            tap("Use enhanced prompt")
            await("Undo")
            tap("Undo")
            await("Paper hills")
            assertEquals(1, posts.size)
            tap("Enhance")
            await("Try again")
            rewrite = "Sunlight catches the folded edges of paper hills."
            ui.onNodeWithText("Try again").assertIsEnabled()
            tap("Try again")
            await(rewrite)
            await("Use enhanced prompt")
            tap("Discard")
            await("Paper hills")
            tap("Enhance")
            await("Use enhanced prompt")
            ui.onNodeWithText("Enhanced prompt").performTextReplacement("Final paper hills")
            tap("Use enhanced prompt")
            await("Undo")
            tap("Generate")
            await("Save")
            val job = posts.single { it.path == "/api/comfy/jobs" }
            assertEquals(ImageRequest("Final paper hills", aspectRatio = "4:3"),
                HavenJson.decodeFromString<ImageRequest>(job.body.readUtf8()))
        }
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.3f)
    fun enhancementFailureAndSupersededAnswer() {
        enhanced = true
        open(true) {
            edit("Paper hills")
            fail = true
            tap("Enhance")
            await(app.getString(R.string.image_enhance_error))
            render("enhance-error")
            ui.onNodeWithText("Generate").assertIsEnabled()
            fail = false
            delayAnswer = true
            tap("Enhance")
            await("Cancel")
            ui.waitUntil(5000) { posts.size == 2 }
            edit("New prompt")
            gate.countDown()
            await("New prompt")
            ui.onNodeWithText("Use enhanced prompt").assertDoesNotExist()
            tap("Enhance")
            await("Use enhanced prompt")
            renderWindow("enhance-narrow", ui.onNodeWithText("Use enhanced prompt"))
            tap("Discard")
            await("New prompt")
            tap("Aspect ratio")
            await("9:16 · 864 × 1536")
            ui.onNodeWithText("9:16 · 864 × 1536").performScrollTo().assertIsDisplayed().performClick()
            await("9:16 · 864 × 1536")
            render("ratio-narrow")
            assertTrue(posts.all { it.path == "/api/comfy/enhance" })
        }
    }

    @Test @Config(qualifiers = "en-rUS-w900dp-h700dp-mdpi")
    fun ratioUnavailableAfterServerDowngrade() {
        enhanced = true
        runBlocking { app.container.settings.setDynamicColor(true) }
        open(true) {
            edit("Folded paper")
            tap("Aspect ratio")
            await("3:4 · 864 × 1152")
            tap("3:4 · 864 × 1152")
            await("Enhance")
            render("enhance-tablet")
            enhanced = false
            icon(app.getString(R.string.today_refresh))
            await("Use square")
            ui.onNodeWithText("Generate").assertIsNotEnabled()
            tap("Use square")
            tap("Generate")
            await("Save")
            assertEquals("""{"prompt":"Folded paper"}""", posts.single().body.readUtf8())
        }
    }

    @Test fun restoredJobDoesNotPost() {
        val state = SavedStateHandle()
        val grant = runBlocking { ImageApi(app.container.http, url, app.container.imageKey).submit(ImageRequest("Example")) }
        assertFalse(grant.sealedToken.contains(token))
        posts.clear()
        paths.clear()
        val data = ImageDraft("Example", ImageOptions(seed = "0"), aspectRatio = "3:4", pending = grant)
        state["editor"] = androidx.core.os.bundleOf("json" to HavenJson.encodeToString(ImageDraft.serializer(), data))
        val vm = ImageViewModel(app.container, url, state)
        val restored = ImageViewModel(app.container, url, SavedStateHandle.createHandle(
            state.savedStateProvider().saveState(), null))
        assertEquals(data, vm.draft)
        runBlocking { restored.follow(requireNotNull(restored.draft.pending)) }
        assertEquals(2, restored.draft.results.size)
        assertTrue(posts.isEmpty())
        assertEquals(listOf("/api/comfy/jobs/job-1"), paths.toList())
    }

    @Test fun outputSecurityAndVideoContract() {
        val api = ImageApi(app.container.http, url, app.container.imageKey)
        val cleartext = ImageApi(app.container.http, url.replace("https:", "http:"), app.container.imageKey)
        assertTrue(runCatching { runBlocking { cleartext.submit(ImageRequest("Test")) } }.isFailure)
        assertTrue(runCatching { runBlocking { cleartext.enhance("Test", "1:1") } }.isFailure)
        assertTrue(paths.isEmpty())
        val grant = runBlocking { api.submit(ImageRequest("Test")) }
        assertTrue(runCatching { runBlocking { api.status(grant.copy(id = "other")) } }.isFailure)
        assertEquals(1, paths.size)
        posts.clear()
        paths.clear()
        MockWebServer().use { other ->
            other.useHttps(host.sslSocketFactory(), false)
            other.start()
            val otherApi = ImageApi(app.container.http, other.url("/").toString(), app.container.imageKey)
            other.enqueue(MockResponse().setBody("""{"job_id":"job-1","status":"pending","access_token":"$token"}"""))
            other.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "$url/outputs/day.png"))
            assertTrue(runCatching { runBlocking { otherApi.status(grant) } }.isFailure)
            assertEquals(0, other.requestCount)
            val own = runBlocking { otherApi.submit(ImageRequest("Example")) }
            assertTrue(runCatching { runBlocking {
                otherApi.download(own, 0, File(app.cacheDir, "test"))
            } }.isFailure)
            assertTrue(paths.isEmpty())
        }
        val clip = File(app.cacheDir, "original.mp4").also { it.writeText("Test clip") }
        val response = runBlocking { app.container.visionApi.analyze(url, clip, "Describe") }
        assertEquals(121, response.usage?.total)
        val body = posts.single().body.readUtf8()
        assertTrue(body.contains("video/mp4") && body.contains("Test clip") && !body.contains("original"))
        java.io.RandomAccessFile(clip, "rw").use { it.setLength(MAX_CLIP_BYTES + 1) }
        assertTrue(runCatching { runBlocking { app.container.visionApi.analyze(url, clip, "Describe") } }.isFailure)
        assertEquals(1, posts.size)
    }
}
