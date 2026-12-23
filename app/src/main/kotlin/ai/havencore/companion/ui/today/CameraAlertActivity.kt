package ai.havencore.companion.ui.today

import ai.havencore.companion.AppContainer
import ai.havencore.companion.HavenCoreApp
import ai.havencore.companion.R.string as S
import ai.havencore.companion.data.ThemeMode
import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.*
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as label
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Non-exported. No visit, bearer, origin, label or media in the pending intent. */
class CameraAlertActivity : ComponentActivity() {
    companion object {
        internal fun intent(context: Context, phone: String, delivery: String) =
            Intent(context, CameraAlertActivity::class.java).apply {
                identifier = uuid(delivery)
                putExtra("phone", uuid(phone))
            }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        val app = (application as HavenCoreApp).container
        val phone = intent.getStringExtra("phone")
        val delivery = intent.identifier
        setContent {
            val state by app.pairing.state.collectAsState()
            val display by app.display.active.collectAsState()
            val wall by app.settings.wallDisplayEnabledFlow.collectAsState(initial = true)
            val origin by remember { app.settings.configFlow }.collectAsState(initial = null)
            val dynamic by app.settings.dynamicColorFlow.collectAsState(initial = false)
            val theme by app.settings.themeModeFlow.collectAsState(initial = ThemeMode.System)
            val host = origin?.baseUrl?.let(::httpsOrigin)
            HavenCoreTheme(resolveDarkTheme(theme), dynamic) {
                if (state.busy || origin == null) return@HavenCoreTheme LoadingState()
                if (phone == null || delivery == null || host == null || display || wall ||
                    state.id != phone || state.origin != host) {
                    CompanionScreen(label(S.camera_alert_title), ::finish) {
                        ErrorState(label(S.camera_alert_title), label(S.camera_alert_missing))
                    }
                    return@HavenCoreTheme
                }
                val session = rememberVisits(app, host, phone, delivery)
                val detail = session.detail
                val error = session.failure
                CompanionScreen(label(session.currentAlert?.title() ?: S.camera_alert_title), ::finish) {
                    when {
                        error != null -> Column(Modifier.verticalScroll(rememberScrollState())) {
                            ErrorState(label(S.visit_title), label(error), session::refresh, retryLabel = label(S.today_refresh))
                        }
                        detail == null -> LoadingState()
                        else -> Box(Modifier.padding(horizontal = HavenTokens.Spacing.lg)) {
                            key(detail.camera, detail.visit_id) { Sequence(session, detail) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun rememberVisits(app: AppContainer, host: String, phone: String, delivery: String? = null): VisitSession {
    val lock = LocalContext.current.getSystemService(KeyguardManager::class.java)
    val scope = rememberCoroutineScope()
    val session = remember(host, phone, delivery) {
        suspend fun <T> paired(read: PairingController.() -> T): T = withContext(Dispatchers.IO) {
            if (app.display.active.value || app.settings.wallDisplayEnabledFlow.first() ||
                httpsOrigin(app.settings.configFlow.first().baseUrl) != host) throw RoomError(401)
            app.pairing.read()
        }
        VisitSession(scope, { !lock.isKeyguardLocked && !lock.isDeviceLocked && !app.display.active.value },
            inbox = { paired { cameraAlerts(host, phone) } }, delivery = delivery) {
            paired { visits(host, phone) }
        }
    }
    LifecycleResumeEffect(session) {
        session.start()
        onPauseOrDispose { session.stop() }
    }
    return session
}
