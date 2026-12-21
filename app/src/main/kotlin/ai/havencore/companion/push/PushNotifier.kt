package ai.havencore.companion.push

import ai.havencore.companion.MainActivity
import ai.havencore.companion.R
import ai.havencore.companion.pairing.Reminder
import ai.havencore.companion.pairing.ReminderAction
import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.time.Duration
import java.time.Instant

class PushNotifier(private val ctx: Context, private val personal: () -> Boolean = { true }) {

    private val system = ctx.getSystemService(NotificationManager::class.java)

    fun notify(payload: PushPayload): Boolean = post(payload, null, null)

    internal fun notifyReminder(item: Reminder, pairingId: String): Boolean {
        val payload = PushPayload(type = "reminder", title = item.title,
            body = item.body.takeUnless { it == item.title }.orEmpty())
        return post(payload, item, pairingId)
    }

    internal fun reconcile(active: Set<String>) {
        for (posted in system.activeNotifications) {
            if (posted.id == 0 && posted.tag != null && posted.tag !in active &&
                posted.notification.category == Notification.CATEGORY_REMINDER
            ) system.cancel(posted.tag, posted.id)
        }
    }

    internal fun cancel(deliveryId: String) = system.cancel(deliveryId, 0)

    internal fun pending(change: ReminderAction, queued: Boolean) {
        if (!personal()) return
        val current = system.activeNotifications.firstOrNull { it.tag == change.deliveryId } ?: return
        val label = when {
            !queued -> R.string.reminder_retry
            change.action == "done" -> R.string.reminder_done_pending
            else -> R.string.reminder_snooze_pending
        }
        // A recovered platform builder can retain old actions on build().
        // Replace the content with a pending state only after durable enqueue.
        val original = current.notification
        val builder = if (queued) {
            Notification.Builder(ctx, PushChannel.ID)
                .setSmallIcon(R.drawable.ic_push_small)
                .setContentTitle(original.extras.getCharSequence(Notification.EXTRA_TITLE))
                .setSubText(original.extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
                .setContentText(ctx.getString(label))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_SECRET)
                .setLocalOnly(true)
                .setOnlyAlertOnce(true)
                .setTimeoutAfter(original.timeoutAfter)
        } else {
            Notification.Builder.recoverBuilder(ctx, original).setSubText(ctx.getString(label))
        }
        try {
            system.notify(change.deliveryId, 0, builder.build())
        } catch (_: SecurityException) {
            // Permission was revoked. The job is independent of this UI update.
        }
    }

    private fun post(payload: PushPayload, item: Reminder?, pairingId: String?): Boolean {
        if (!personal()) return false
        val deliveryId = item?.id
        val manager = NotificationManagerCompat.from(ctx)
        if (deliveryId != null && (!manager.areNotificationsEnabled() ||
                manager.getNotificationChannel(PushChannel.ID)?.importance == 0)) return false
        if (!hasPostNotificationsPermission()) {
            Log.w("Push:Recv", "POST_NOTIFICATIONS not granted; dropping ${payload.type}")
            return false
        }
        // Lost receipt or duplicated pickup. Preserve pending feedback and retry the receipt.
        if (deliveryId != null && system.activeNotifications.any { it.tag == deliveryId }) return true
        val tap = buildTapIntent(payload.sessionId)
        val (priority, vibration) = mapSeverity(payload.severity)
        val notif = NotificationCompat.Builder(ctx, PushChannel.ID)
            .setSmallIcon(R.drawable.ic_push_small)
            .setContentTitle(payload.title.ifBlank { "Selene" })
            .setContentText(payload.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(payload.body))
            .setPriority(priority)
            .apply {
                if (deliveryId != null) {
                    setCategory(NotificationCompat.CATEGORY_REMINDER)
                    setVisibility(NotificationCompat.VISIBILITY_SECRET)
                    setOnlyAlertOnce(true)
                    setLocalOnly(true)
                    setTimeoutAfter(Duration.between(Instant.now(), Instant.parse(item.expires_at))
                        .toMillis().coerceAtLeast(1))
                    item.task_id?.let { task ->
                        setShowWhen(false)
                        setSubText(ctx.getString(R.string.reminder_ref, task.take(8)))
                        for (action in listOf("done", "snooze")) {
                            addAction(ReminderAction(requireNotNull(pairingId), task, deliveryId, action).button(ctx))
                        }
                    }
                } else setCategory(NotificationCompat.CATEGORY_MESSAGE)
            }
            .setAutoCancel(item?.task_id == null)
            .setContentIntent(tap)
            .also { b -> if (vibration != null) b.setVibrate(vibration) }
            .build()
        try {
            if (deliveryId == null) manager.notify(notificationId(), notif)
            else manager.notify(deliveryId, 0, notif)
            return true
        } catch (_: SecurityException) {
            // The permission can be revoked between the preflight check and notify().
            Log.w("Push:Recv", "Permission revoked before delivery")
            return false
        }
    }

    private fun mapSeverity(s: String): Pair<Int, LongArray?> = when (s) {
        "alert" -> NotificationCompat.PRIORITY_HIGH to longArrayOf(0, 300, 150, 300, 150, 300)
        "warn" -> NotificationCompat.PRIORITY_HIGH to longArrayOf(0, 250, 150, 250)
        else -> NotificationCompat.PRIORITY_DEFAULT to null
    }

    private fun buildTapIntent(sessionId: String?): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            sessionId?.let { putExtra(EXTRA_SESSION_ID, it) }
        }
        val rc = sessionId?.hashCode() ?: 0
        return PendingIntent.getActivity(
            ctx, rc, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun notificationId(): Int =
        (System.currentTimeMillis() and 0x7fffffff).toInt()

    private fun hasPostNotificationsPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            ctx, Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        const val EXTRA_SESSION_ID = "session_id"
    }
}
