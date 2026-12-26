package ai.havencore.companion

import ai.havencore.companion.data.ThemeMode
import ai.havencore.companion.pairing.eventId
import ai.havencore.companion.push.CameraNotifier
import ai.havencore.companion.push.PushNotifier
import ai.havencore.companion.ui.kiosk.KioskScreen
import ai.havencore.companion.ui.components.PersonalAudio
import ai.havencore.companion.ui.nav.HavenNav
import ai.havencore.companion.ui.theme.HavenCoreTheme
import ai.havencore.companion.ui.theme.resolveDarkTheme
import ai.havencore.companion.wakeword.MicrophoneForegroundService
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_DRAFT_ID = "ai.havencore.companion.REVIEWED_DRAFT"
    }

    private val pendingSessionId = MutableStateFlow<String?>(null)
    private val pendingWakeCapture = MutableStateFlow<String?>(null)
    private val kioskActive = MutableStateFlow(false)
    private val reviewedDraft = MutableStateFlow<String?>(null)

    override fun onResume() {
        super.onResume()
        val app = (application as HavenCoreApp).container
        if (!app.display.active.value) {
            app.reminders.refresh()
            app.cameraNotices.refresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // A later notification can replace the wake intent before rotation.
        val app = application as HavenCoreApp
        val display = app.container.display.active.value
        val kiosk = !display && (savedInstanceState?.getBoolean(MicrophoneForegroundService.EXTRA_KIOSK) == true ||
            intent?.getBooleanExtra(MicrophoneForegroundService.EXTRA_KIOSK, false) == true)
        if (kiosk) setTheme(R.style.Theme_HavenCoreCompanion_Kiosk)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch {
            app.container.display.active.first { it != display }
            finish()
        }
        if (display) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            intent = Intent(this, MainActivity::class.java)
        } else {
            applyKioskWindow(kiosk)
            consumeWakeExtras(intent)
            consumeSessionExtra(intent)
            consumeDraft(intent)
            consumeNotice(intent)
        }
        setContent {
            val dynamicColor by app.container.settings.dynamicColorFlow
                .collectAsState(initial = false)
            val themeMode by app.container.settings.themeModeFlow
                .collectAsState(initial = ThemeMode.System)
            val kioskWindow by kioskActive.collectAsState()
            HavenCoreTheme(
                darkTheme = resolveDarkTheme(themeMode),
                dynamicColor = dynamicColor,
            ) {
                if (display) KioskScreen(app.container.dashboard, app.container.settings, window)
                else PersonalAudio(app.container, kioskWindow) {
                    HavenNav(
                        container = app.container,
                        kioskWindow = kioskWindow,
                        reviewedDraft = reviewedDraft,
                        onDraftConsumed = { reviewedDraft.value = null },
                        pendingSessionId = pendingSessionId,
                        onSessionIdConsumed = { pendingSessionId.value = null },
                        pendingWakeCapturePath = pendingWakeCapture,
                        onWakeCaptureConsumed = {
                            // Recreating a kiosk window must not submit the same utterance again.
                            intent?.removeExtra(MicrophoneForegroundService.EXTRA_CAPTURE_PATH)
                            pendingWakeCapture.value = null
                        },
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(MicrophoneForegroundService.EXTRA_KIOSK, kioskActive.value)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if ((application as HavenCoreApp).container.display.active.value) return
        setIntent(intent)
        consumeWakeExtras(intent)
        consumeSessionExtra(intent)
        consumeDraft(intent)
        consumeNotice(intent)
    }

    /** A tapped camera notification. It is marked seen and its event is handed to the Camera
     * events screen, which opens it once the phone is unlocked. A test has no event. */
    private fun consumeNotice(intent: Intent?) {
        val id = intent?.getStringExtra(CameraNotifier.EXTRA_NOTICE) ?: return
        val event = intent.getStringExtra(CameraNotifier.EXTRA_EVENT)
        intent.removeExtra(CameraNotifier.EXTRA_NOTICE)
        intent.removeExtra(CameraNotifier.EXTRA_EVENT)
        if (kioskActive.value) return
        val app = (application as HavenCoreApp).container
        app.cameraNotices.seen(listOf(id))
        app.noticeLink.value = NoticeLink(id, event?.takeIf { runCatching { eventId(it) }.isSuccess })
    }

    private fun consumeDraft(intent: Intent?) {
        val id = intent?.getStringExtra(EXTRA_DRAFT_ID) ?: return
        intent.removeExtra(EXTRA_DRAFT_ID)
        val app = (application as HavenCoreApp).container
        val text = app.reviewedDrafts.take(id) ?: return
        if (!kioskActive.value) reviewedDraft.value = text
    }

    private fun consumeSessionExtra(intent: Intent?) {
        val sid = intent?.getStringExtra(PushNotifier.EXTRA_SESSION_ID)
        intent?.removeExtra(PushNotifier.EXTRA_SESSION_ID)
        if (!kioskActive.value && !sid.isNullOrBlank()) pendingSessionId.value = sid
    }

    private fun consumeWakeExtras(intent: Intent?) {
        val kiosk = intent?.getBooleanExtra(
            MicrophoneForegroundService.EXTRA_KIOSK, false,
        ) == true
        if (kiosk) applyKioskWindow(true)
        val path = intent?.getStringExtra(MicrophoneForegroundService.EXTRA_CAPTURE_PATH)
        if (!path.isNullOrBlank()) pendingWakeCapture.value = path
    }

    // Kiosk mode flips are one-way during the activity's lifetime: once a
    // wake fires we want fullscreen + screen-on + show-when-locked until the
    // user leaves the activity. The launcher path (cold start without
    // EXTRA_KIOSK) stays with the default windowing.
    private fun applyKioskWindow(kiosk: Boolean) {
        if (!kiosk) return
        pendingSessionId.value = null
        reviewedDraft.value = null
        kioskActive.value = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(
            WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars(),
        )
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        setShowWhenLocked(true)
        setTurnScreenOn(true)
    }
}
