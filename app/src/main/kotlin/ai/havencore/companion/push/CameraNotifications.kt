package ai.havencore.companion.push

import ai.havencore.companion.R
import ai.havencore.companion.pairing.CameraAlert
import ai.havencore.companion.ui.today.CameraAlertActivity
import ai.havencore.companion.ui.today.title
import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.time.Duration
import java.time.Instant

internal class CameraNotifications(private val context: Context, private val personal: () -> Boolean) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val prefix = "camera/"

    fun reconcile(items: List<CameraAlert>) {
        val active = items.associateBy { prefix + it.id }
        for (entry in manager.activeNotifications) {
            val tag = entry.tag ?: continue
            if (!tag.startsWith(prefix)) continue
            val item = active[tag]
            if (item == null || item.posted && item.delivery_id != entry.notification.extras.getString("delivery")) {
                manager.cancel(tag, entry.id)
            }
        }
    }

    fun post(phone: String, item: CameraAlert): Boolean {
        if (!personal() || !manager.areNotificationsEnabled() ||
            manager.getNotificationChannel(PushChannel.ID)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED) return false
        val tag = prefix + item.id
        if (manager.activeNotifications.any { it.tag == tag && it.notification.extras.getString("delivery") == item.delivery_id }) {
            return true
        }
        val remaining = Duration.between(Instant.now(), item.expiry).toMillis()
        if (remaining <= 0) return false
        val open = PendingIntent.getActivity(context, 0, CameraAlertActivity.intent(context, phone, item.delivery_id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notice = Notification.Builder(context, PushChannel.ID)
            .setSmallIcon(R.drawable.ic_push_small)
            .setContentTitle(context.getString(item.title()))
            .setContentText(context.getString(R.string.camera_alert_open))
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setLocalOnly(true)
            .setTimeoutAfter(remaining)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        notice.extras.putString("delivery", item.delivery_id)
        return try {
            manager.notify(tag, 0, notice)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
