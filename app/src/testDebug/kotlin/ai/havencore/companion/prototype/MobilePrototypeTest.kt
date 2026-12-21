package ai.havencore.companion.prototype

import ai.havencore.companion.ui.theme.HavenCoreTheme
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35], qualifiers = "en-rUS-w390dp-h840dp-mdpi")
class MobilePrototypeTest {
    @get:Rule val ui = createEmptyComposeRule()

    private lateinit var content: View

    private fun preview(
        feed: Feed = Feed.Ready,
        denied: Boolean = false,
        dynamic: Boolean = false,
        walk: () -> Unit,
    ) {
        Robolectric.buildActivity(ComponentActivity::class.java).use { controller ->
            val activity = controller.setup().get()
            content = activity.findViewById(android.R.id.content)
            activity.setContent {
                HavenCoreTheme(dynamicColor = dynamic) { MobilePrototype(feed, denied) }
            }
            ui.waitForIdle()
            walk()
        }
    }

    private fun render(name: String) {
        ui.waitForIdle()
        ui.runOnIdle {
            val image = Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888)
            content.draw(Canvas(image))
            val folder = File("build/reports/hc06").apply { mkdirs() }
            File(folder, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            image.recycle()
        }
    }

    private fun tap(text: String) = ui.onNodeWithText(text).performClick()
    private fun icon(text: String) = ui.onNodeWithContentDescription(text).performClick()

    private fun evening(theme: String) = preview {
        ui.onNodeWithText("Review run").assertIsDisplayed()
        render("$theme-home")
        tap("Review run")
        ui.onNodeWithText("Review only.", substring = true).assertIsDisplayed()
        render("$theme-run")
        icon("Back")
        val recent = ui.onNodeWithText("Evening plans").performScrollTo()
        val position = recent.fetchSemanticsNode().boundsInRoot
        ui.onNodeWithText("Review run").performClick()
        icon("Back")
        assertEquals(position, recent.fetchSemanticsNode().boundsInRoot)
        recent.performClick()
        ui.onNodeWithText("Checked 2 routines").assertIsDisplayed()
        render("$theme-chat")
        tap("Checked 2 routines")
        ui.onNodeWithText("Bring in the herbs").assertExists()
        ui.onNodeWithText("Try in speech studio").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Play sample").assertIsDisplayed()
        render("$theme-studio")
        icon("Unpin speech studio from Home")
        tap("Home")
        ui.onNodeWithText("Evening plans").assertIsDisplayed()
        ui.onNodeWithText("Pinned").assertDoesNotExist()
        tap("Create")
        icon("Pin speech studio to Home")
        tap("Sky")
        ui.onNodeWithContentDescription("Play sample").assertDoesNotExist()
        ui.onNode(hasSetTextAction()).performTextReplacement("Bring in the herbs")
        tap("Chat")
        ui.onNode(hasSetTextAction()).performTextReplacement("A draft")
        tap("Create")
        ui.onNodeWithText("Bring in the herbs").assert(hasSetTextAction())
        tap("Generate preview")
        ui.onNodeWithText("Generating preview").assertExists()
        tap("Cancel")
        ui.mainClock.advanceTimeBy(1800)
        ui.onNodeWithContentDescription("Play sample").assertDoesNotExist()
        tap("Generate preview")
        ui.mainClock.advanceTimeBy(1800)
        icon("Play sample")
        icon("Pause sample")
        tap("Chat")
        ui.onNodeWithText("A draft").assert(hasSetTextAction())
    }

    @Test fun scrubPausedSample() = preview {
        tap("Create")
        ui.onNodeWithContentDescription("Sample position in seconds")
            .performTouchInput { swipe(percentOffset(.33f, .5f), percentOffset(.75f, .5f), 350) }
        ui.onNodeWithText("0:04").assertIsDisplayed()
        ui.onNodeWithContentDescription("Play sample").assertIsDisplayed()
    }

    @Test fun lightPhone() = evening("light")

    @Test
    @Config(qualifiers = "+night")
    fun darkPhone() = evening("dark")

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h680dp-night-mdpi", fontScale = 1.3f)
    fun narrowOfflineAndDenied() = preview(Feed.Stale, denied = true) {
        ui.onNodeWithText("8 min left").assertDoesNotExist()
        render("narrow-offline")
        tap("Retry")
        ui.onNodeWithText("8 min left").assertExists()
        render("narrow-home")
        listOf("Home", "Chat", "Create", "Devices", "More").forEach {
            ui.onNodeWithText(it).assertIsDisplayed()
        }
        icon("Try voice input")
        ui.onNodeWithText("Microphone unavailable.", substring = true).assertIsDisplayed()
        render("narrow-denied")
        tap("Dismiss")
        ui.onNode(hasSetTextAction()).performTextReplacement("Still works")
        icon("Send sample message")
        ui.onNodeWithText("Still works").assertExists()
        tap("Create")
        render("narrow-studio")
        ui.onNodeWithContentDescription("Play sample").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-rUS-w800dp-h1024dp-mdpi")
    fun tabletQuietAndVoice() = preview(Feed.Empty) {
        ui.onNodeWithText("Nothing else scheduled today").assertIsDisplayed()
        render("tablet-empty")
        tap("Resume chat")
        icon("Try voice input")
        render("tablet-listening")
        tap("Cancel")
        icon("Try voice input")
        tap("Use sample")
        ui.onNode(hasSetTextAction()).assertTextContains("What’s coming up tonight?")
    }

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun largePhonePartialAndSearch() = preview(Feed.Partial, dynamic = true) {
        ui.onNodeWithText("Schedule unavailable").assertIsDisplayed()
        render("large-partial")
        tap("Retry")
        ui.onNodeWithText("Bring in the herbs").assertIsDisplayed()
        tap("Devices")
        ui.onNodeWithText("2 lights on in the studio").assertIsDisplayed()
        tap("More")
        ui.onNode(hasSetTextAction()).performTextReplacement("speech")
        ui.onNodeWithText("Cameras").assertDoesNotExist()
        tap("Speech studio")
        ui.onNodeWithContentDescription("Play sample").assertIsDisplayed()
        render("large-studio")
    }

    class RestoreActivity : ComponentActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent { HavenCoreTheme { MobilePrototype() } }
        }
    }

    @Test fun activityRecreationKeepsBothDrafts() {
        val saved = Bundle()
        Robolectric.buildActivity(RestoreActivity::class.java).use { controller ->
            controller.setup()
            tap("Chat")
            ui.onNode(hasSetTextAction()).performTextReplacement("Save my place")
            tap("Create")
            ui.onNode(hasSetTextAction()).performTextReplacement("A longer recording for the studio speakers")
            ui.waitForIdle()
            controller.pause().saveInstanceState(saved)
        }
        Robolectric.buildActivity(RestoreActivity::class.java).use { controller ->
            controller.setup(saved)
            ui.onNode(hasSetTextAction()).assertTextContains("A longer recording for the studio speakers")
            ui.onNodeWithContentDescription("Play sample").assertDoesNotExist()
            tap("Chat")
            ui.onNode(hasSetTextAction()).assertTextContains("Save my place")
        }
    }

    @Test fun loadingIsDistinctFromEmpty() = preview(Feed.Loading) {
        ui.onNodeWithText("Checking your schedule", substring = true).assertIsDisplayed()
        ui.onNodeWithText("All caught up").assertDoesNotExist()
        render("loading")
    }

    @Test fun firstLoadFails() = preview(Feed.Failed) {
        ui.onNodeWithText("Couldn’t load Home").assertIsDisplayed()
        render("failed")
        tap("Retry")
        ui.onNodeWithText("Review run").assertIsDisplayed()
    }
}
