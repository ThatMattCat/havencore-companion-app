package ai.havencore.companion.ui.settings

import ai.havencore.companion.R
import ai.havencore.companion.pairing.PairingController
import ai.havencore.companion.push.CameraNoticeInbox
import ai.havencore.companion.push.NoticeAccess
import ai.havencore.companion.push.PushUi
import ai.havencore.companion.ui.components.Banner
import ai.havencore.companion.ui.components.BannerSeverity
import ai.havencore.companion.ui.components.HavenOutlinedButton
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

private fun androidAllows(context: Context) = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
    (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || ContextCompat.checkSelfPermission(
        context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

/** Android's own page for this app's notifications, where each channel has its sound and importance. */
internal fun notificationSettings(context: Context) = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

/** Camera notifications on this phone: its own switch, what a locked screen shows, the way to
 * the system's channel settings, and what the server last said. The owner's permission and the
 * levels, cameras and quiet hours are set on the dashboard, not here. */
@Composable
internal fun CameraNotificationsCard(
    vm: SettingsViewModel, pairing: PairingController, notices: CameraNoticeInbox, push: PushUi,
) {
    val context = LocalContext.current
    val on by vm.cameraNotify.collectAsState()
    val lock by vm.cameraNotifyLock.collectAsState()
    val paired by pairing.state.collectAsState()
    val status by notices.status.collectAsState()
    var allowed by remember { mutableStateOf(androidAllows(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        allowed = androidAllows(context)
        // The owner may just have allowed this phone on the dashboard.
        notices.refresh()
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = granted && androidAllows(context)
        if (allowed) notices.refresh()
    }
    SettingsCard(Icons.Rounded.Videocam, stringResource(R.string.note_card_title), stringResource(R.string.note_card_body)) {
        SettingSwitch(stringResource(R.string.note_switch), on, { want ->
            vm.setCameraNotify(want)
            // Asked for here, where it is wanted, and not at the first start of the app.
            if (want && !allowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        })
        if (on && !allowed) Banner(BannerSeverity.Warning, stringResource(R.string.note_permission_denied),
            actionLabel = stringResource(R.string.note_system_settings),
            onAction = { runCatching { context.startActivity(notificationSettings(context)) } })
        SettingSwitch(stringResource(R.string.note_lock), lock, vm::setCameraNotifyLock, on)
        if (!lock) Text(stringResource(R.string.note_lock_off), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(R.string.note_channels_about), style = MaterialTheme.typography.bodyMedium)
        HavenOutlinedButton(onClick = { runCatching { context.startActivity(notificationSettings(context)) } }) {
            Text(stringResource(R.string.note_channels))
        }
        val access = when {
            !on -> R.string.note_status_off
            paired.id == null -> R.string.note_status_unpaired
            else -> when (status.access) {
                NoticeAccess.Granted -> R.string.note_status_granted
                NoticeAccess.NotGranted -> R.string.note_status_denied
                NoticeAccess.Revoked -> R.string.note_status_revoked
                NoticeAccess.Unsupported -> R.string.note_status_unsupported
                NoticeAccess.Unknown -> R.string.note_status_unknown
            }
        }
        Banner(if (on && paired.id != null && status.access == NoticeAccess.Granted) BannerSeverity.Info
            else BannerSeverity.Warning, stringResource(access))
        if (on && paired.id != null && status.access == NoticeAccess.Granted) {
            val ready = push is PushUi.Ready
            val line = when {
                !ready -> R.string.note_push_off
                status.push == false -> R.string.note_push_refused
                else -> R.string.note_push_ready
            }
            Banner(if (line == R.string.note_push_ready) BannerSeverity.Info else BannerSeverity.Warning, stringResource(line))
        }
    }
}
