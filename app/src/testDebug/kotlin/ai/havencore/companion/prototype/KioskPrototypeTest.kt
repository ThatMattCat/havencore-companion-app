package ai.havencore.companion.prototype

import ai.havencore.companion.pairing.Denied
import ai.havencore.companion.pairing.PairingApi
import ai.havencore.companion.renderScreen
import ai.havencore.companion.ui.theme.HavenCoreTheme
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ComposeSnapshotRule
import android.animation.ValueAnimator
import android.app.Application
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35], qualifiers = "en-rUS-w1120dp-h700dp-land-mdpi")
class KioskPrototypeTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()
    private lateinit var activity: ComponentActivity
    private val access = mutableStateOf(DisplayAccess.Active)
    private var invitations = 0

    private fun preview(
        mode: DeviceMode = DeviceMode.Kiosk,
        dynamic: Boolean = false,
        walk: () -> Unit,
    ) {
        Robolectric.buildActivity(ComponentActivity::class.java).use { controller ->
            activity = controller.setup().get()
            activity.setContent {
                HavenCoreTheme(dynamicColor = dynamic) {
                    KioskPrototype(mode, access.value,
                        retry = { access.value = DisplayAccess.Checking }, pair = { invitations++ })
                }
            }
            walk()
        }
    }

    private fun render(name: String) {
        ui.waitForIdle()
        ui.runOnIdle { renderScreen(name, activity, "hc18") }
    }

    private fun tap(text: String) = ui.onNodeWithText(text).performClick()
    private fun scrollTap(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()
    private fun icon(text: String) = ui.onNodeWithContentDescription(text).performClick()
    private fun back() = ui.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
    private fun pin(value: String = "284619") {
        ui.onNode(hasSetTextAction()).performTextReplacement(value)
        scrollTap("Continue")
    }

    private fun privateContentAbsent() {
        for (text in listOf("History", "Memory", "Bring in the herbs", "Evening plans", "Review run", "Chat")) {
            ui.onNodeWithText(text).assertDoesNotExist()
        }
    }

    @Test fun day() = tour("day")
    @Test @Config(qualifiers = "+night") fun night() = tour("night")

    private fun tour(theme: String) = preview {
        ui.onNodeWithText("Ask Selene").assertIsDisplayed()
        val target = HavenTokens.Layout.TouchTarget
        for (node in listOf(ui.onNodeWithContentDescription("Screensaver"),
            ui.onNodeWithContentDescription("Owner settings"), ui.onNodeWithText("Ask Selene"),
            ui.onNodeWithText("Dining table"), ui.onNodeWithText("Counter lights"))) {
            node.assertHeightIsAtLeast(target).assertWidthIsAtLeast(target)
        }
        privateContentAbsent()
        render("$theme-dashboard")
        ui.onNodeWithText("Dining table").assertIsOff().performClick().assertIsOn()
        icon("Screensaver")
        ui.onNodeWithText("Dining table").assertDoesNotExist()
        render("$theme-idle")
        tap("Touch to return")
        ui.onNodeWithText("Dining table").assertIsOn()
        tap("Ask Selene")
        render("$theme-listen")
        tap("Cancel")
        tap("Ask Selene")
        tap("Use sample question")
        ui.onNodeWithText("Thinking").assertIsDisplayed()
        render("$theme-think")
        ui.mainClock.advanceTimeBy(1600)
        ui.onNodeWithText("Speaking").assertIsDisplayed()
        render("$theme-reply")
        tap("Stop")
        ui.onNodeWithText("Speaking").assertDoesNotExist()
        ui.onNodeWithText("Dining table").assertIsOn()
        privateContentAbsent()
    }

    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-port-mdpi")
    fun rolesRequireOwnerAndNeverRestoreAPersonalTab() = preview(DeviceMode.Setup) {
        render("setup")
        tap("Companion")
        tap("Chat")
        ui.onNodeWithText("Try in speech studio").assertExists()
        tap("Change mode")
        pin("000000")
        ui.onNodeWithText("Incorrect PIN. Try again.").assertIsDisplayed()
        render("wrong-pin")
        pin()
        render("pair")
        tap("Garden room")
        for (text in listOf("Microphone", "Tablet camera", "Room audio")) ui.onNodeWithText(text).assertIsOff()
        tap("Room audio")
        tap("Tablet camera")
        scrollTap("Pair with sample invitation")
        ui.onNodeWithText("Microphone off").assertIsNotEnabled()
        ui.onNodeWithText("Incoming audio ready").assertExists()
        ui.onNodeWithText("Garden room").assertExists()
        privateContentAbsent()
        render("portrait")
        back()
        pin("999999")
        ui.onNodeWithText("Switch to Companion").assertDoesNotExist()
        back()
        icon("Owner settings")
        pin()
        ui.onNodeWithText("Tablet camera").assertIsOn()
        tap("Microphone")
        scrollTap("Cancel")
        ui.onNodeWithText("Microphone off").assertIsNotEnabled()
        icon("Owner settings")
        pin()
        tap("Microphone")
        scrollTap("Save and lock")
        ui.onNodeWithText("Ask Selene").assertIsEnabled()
        back()
        pin()
        scrollTap("Switch to Companion")
        privateContentAbsent()
        tap("Switch to Companion")
        ui.onNodeWithText("Review run").assertExists()
        ui.onNodeWithText("Try in speech studio").assertDoesNotExist()
        assertEquals(1, invitations)
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-port-night-mdpi", fontScale = 1.3f)
    fun existingWallNeedsReviewAndNoVoiceOptionIsInherited() = preview(DeviceMode.LegacyWall) {
        privateContentAbsent()
        render("wall")
        back()
        tap("Cancel")
        tap("Review setup")
        pin()
        ui.onNodeWithText("Microphone").assertIsOff()
        render("narrow-setup")
        scrollTap("Pair with sample invitation")
        ui.onNodeWithText("Microphone off").performScrollTo().assertIsNotEnabled()
        render("narrow")
        privateContentAbsent()
    }

    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-port-mdpi")
    fun accessFailureDropsTheTurnAndRetryDoesNotReplay() = preview(dynamic = true) {
        render("dynamic")
        scrollTap("Ask Selene")
        tap("Use sample question")
        ui.runOnIdle { access.value = DisplayAccess.Offline }
        ui.onNodeWithText("How warm is it in here?").assertDoesNotExist()
        render("offline")
        tap("Retry")
        ui.onNodeWithText("Checking display access…").assertExists()
        ui.runOnIdle { access.value = DisplayAccess.Active }
        ui.mainClock.advanceTimeBy(1900)
        ui.onNodeWithText("Speaking").assertDoesNotExist()
        ui.onNodeWithText("Kitchen").assertExists()
        assertEquals(0, invitations)
    }

    @Test fun revokedDisplayCannotFallBackToPersonalOrContinueSpeaking() = preview {
        tap("Ask Selene")
        tap("Use sample question")
        ui.mainClock.advanceTimeBy(1750)
        ui.onNodeWithText("Speaking").assertIsDisplayed()
        ui.runOnIdle { access.value = DisplayAccess.Revoked }
        ui.onNodeWithText("It is 21 degrees in here.").assertDoesNotExist()
        ui.onNodeWithText("Counter lights").assertDoesNotExist()
        render("revoked")
        ui.runOnIdle { access.value = DisplayAccess.Active } // Late response from the old pairing.
        ui.onNodeWithText("Access removed").assertExists()
        ui.mainClock.advanceTimeBy(6000)
        tap("Owner settings")
        pin("000000")
        back()
        ui.onNodeWithText("Access removed").assertExists()
        privateContentAbsent()
        tap("Owner settings")
        pin()
        ui.onNodeWithText("Microphone").assertIsOff()
        scrollTap("Pair with sample invitation")
        assertEquals(1, invitations)
        ui.runOnIdle { access.value = DisplayAccess.Active }
        ui.onNodeWithText("Microphone off").assertIsNotEnabled()
    }

    @Test fun identityAloneCannotOpenTheDashboard() {
        access.value = DisplayAccess.WaitingForRoom
        preview(DeviceMode.Setup) {
            tap("Kiosk")
            pin()
            scrollTap("Pair with sample invitation")
            ui.onNodeWithText("Waiting for room access").assertExists()
            render("waiting")
            tap("Retry")
            ui.onNodeWithText("Checking display access…").assertExists()
            ui.onNodeWithText("Kitchen").assertDoesNotExist()
            privateContentAbsent()
            ui.runOnIdle { access.value = DisplayAccess.Active }
            ui.onNodeWithText("Kitchen").assertExists()
            ui.onNodeWithText("Microphone off").assertIsNotEnabled()
            assertEquals(1, invitations)
        }
    }

    class RestoreDisplay : ComponentActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent { HavenCoreTheme { KioskPrototype() } }
        }
    }

    @Test fun recreationKeepsOnlyTheCommittedRoomAndOptions() {
        Robolectric.buildActivity(RestoreDisplay::class.java).use { controller ->
            controller.setup()
            tap("Kiosk")
            pin()
            tap("Garden room")
            scrollTap("Microphone")
            scrollTap("Pair with sample invitation")
            icon("Owner settings")
            pin()
            scrollTap("Microphone")
            controller.recreate()
            ui.onNodeWithText("Garden room").assertExists()
            ui.onNodeWithText("Ask Selene").assertIsEnabled()
            ui.onNodeWithText("Switch to Companion").assertDoesNotExist()
            privateContentAbsent()
            icon("Owner settings")
            ui.onNodeWithText("Continue").assertIsNotEnabled()
        }
    }

    @Test fun reducedMotionKeepsPhaseAndStopVisible() = preview {
        val resolver = activity.contentResolver
        val key = Settings.Global.ANIMATOR_DURATION_SCALE
        val previous = Settings.Global.getFloat(resolver, key, 1f)
        try {
            Settings.Global.putFloat(resolver, key, 0f)
            assertFalse(ValueAnimator.areAnimatorsEnabled())
            tap("Ask Selene")
            tap("Use sample question")
            ui.mainClock.advanceTimeBy(1800)
            ui.onNodeWithText("Speaking").assertIsDisplayed()
            ui.onNodeWithText("Stop").assertIsDisplayed()
            render("static")
            ui.mainClock.advanceTimeBy(5000)
            ui.onNodeWithText("Ask Selene").assertIsDisplayed()
        } finally {
            Settings.Global.putFloat(resolver, key, previous)
        }
    }

    @Test fun backgroundDropsOwnerAccess() {
        Robolectric.buildActivity(ComponentActivity::class.java).use { controller ->
            activity = controller.setup().get()
            activity.setContent { HavenCoreTheme { KioskPrototype(DeviceMode.Kiosk) } }
            icon("Owner settings")
            pin()
            ui.onNodeWithText("Save and lock").assertExists()
            controller.pause().resume()
            ui.onNodeWithText("Save and lock").assertDoesNotExist()
            icon("Owner settings")
            ui.onNode(hasSetTextAction()).performTextReplacement("284")
            controller.pause().resume()
            icon("Owner settings")
            ui.onNodeWithText("Continue").assertIsNotEnabled()
        }
    }

    @Test fun displayOnlyOnTheWireAndFailClosedOnExcessGrants() {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val host = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        val api = PairingApi(OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager))
        MockWebServer().use { server ->
            server.useHttps(host.sslSocketFactory(), false)
            server.start()
            val origin = server.url("/").toString().removeSuffix("/")
            val identity = """"pairing_id":"90bd8143-aab7-4c1f-aac1-42107a70d5fb","label":"Display",
                "scopes":["identity","display"],"paired_at":"2026-12-20T00:00:00Z""""
            server.enqueue(MockResponse().setResponseCode(201).setBody("""{$identity,"credential":"fixture"}"""))
            val saved = api.enrollDisplay(origin, "Display", "sample")
            assertFalse(saved.reminders)
            val claim = server.takeRequest()
            assertEquals("/api/companion/pairing/enroll", claim.path)
            assertEquals("""{"label":"Display","reminders":false,"display":true}""", claim.body.readUtf8())
            server.enqueue(MockResponse().setBody("{$identity}"))
            api.verify(saved, displayOnly = true)
            assertEquals("/api/companion/pairing/me", server.takeRequest().path)
            for (scope in listOf("memory_read", "reminders", "automation_decide", "home_read")) {
                val excess = identity.replace("\"identity\"", "\"identity\",\"$scope\"")
                server.enqueue(MockResponse().setBody("{$excess}"))
                assertThrows(Denied::class.java) { api.verify(saved, displayOnly = true) }
            }
            server.enqueue(MockResponse().setResponseCode(401))
            assertThrows(Denied::class.java) { api.verify(saved, displayOnly = true) }
            assertThrows(IllegalArgumentException::class.java) { api.pickup(saved, null) }
            assertEquals(7, server.requestCount)
        }
    }
}
