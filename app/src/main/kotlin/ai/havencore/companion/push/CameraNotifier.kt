package ai.havencore.companion.push

import ai.havencore.companion.MainActivity
import ai.havencore.companion.R
import ai.havencore.companion.pairing.CameraNotice
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.time.Duration
import java.time.Instant

/** One channel per level, so the owner of the phone sets sound and importance for each in
 * Android's own settings. Tests go to the notable channel. */
internal object CameraChannels {
    const val CONCERN = "havencore_camera_concern"
    const val NOTABLE = "havencore_camera_notable"

    fun of(level: String?) = if (level == "concern") CONCERN else NOTABLE

    fun register(ctx: Context) {
        val manager = ctx.getSystemService(NotificationManager::class.java) ?: return
        fun add(id: String, name: Int, about: Int, importance: Int) {
            if (manager.getNotificationChannel(id) != null) return
            manager.createNotificationChannel(NotificationChannel(id, ctx.getString(name), importance).apply {
                description = ctx.getString(about)
                enableVibration(true)
                setShowBadge(true)
            })
        }
        add(CONCERN, R.string.note_channel_concern, R.string.note_channel_concern_about, NotificationManager.IMPORTANCE_HIGH)
        add(NOTABLE, R.string.note_channel_notable, R.string.note_channel_notable_about, NotificationManager.IMPORTANCE_DEFAULT)
    }
}

/** A camera notification as Android holds it: the tag of its visit and the id it shows. */
internal class PostedNotice(val tag: String, val id: String?)

/** Posts one Android notification per visit. The sentence and the picture exist only in the
 * posted notification. Its intents carry the notification id and the event id, never a
 * credential, an address or the sentence. */
internal class CameraNotifier(private val ctx: Context, private val personal: () -> Boolean = { true }) {
    private val system = ctx.getSystemService(NotificationManager::class.java)

    /** Whether Android would show a notification of this level at all. */
    fun ready(level: String?): Boolean {
        val manager = NotificationManagerCompat.from(ctx)
        if (!personal() || !manager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && ContextCompat.checkSelfPermission(
                ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        CameraChannels.register(ctx)
        return manager.getNotificationChannel(CameraChannels.of(level))?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun title(notice: CameraNotice): String {
        if (notice.test) return ctx.getString(R.string.note_test_title)
        fun level(value: String?) = ctx.getString(
            if (value == "concern") R.string.note_level_concern else R.string.note_level_notable)
        val rose = notice.previousLevel?.takeIf { notice.kind == "escalation" && it != notice.level }
        val what = when {
            rose == null -> level(notice.level)
            notice.level == "concern" && rose == "notable" -> ctx.getString(R.string.note_rose_concern)
            else -> ctx.getString(R.string.note_rose, level(notice.level).lowercase(), level(rose).lowercase())
        }
        val where = notice.cameraName ?: notice.camera?.replace('_', ' ') ?: ctx.getString(R.string.note_camera)
        return ctx.getString(R.string.note_title, where, what)
    }

    fun text(notice: CameraNotice): String {
        val sentence = notice.sentence
            ?: ctx.getString(if (notice.test) R.string.note_test_body else R.string.note_no_sentence)
        if (notice.more <= 0) return sentence
        return sentence + "\n" + ctx.resources.getQuantityString(R.plurals.note_more, notice.more, notice.more)
    }

    private fun tap(notice: CameraNotice, tag: String): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            identifier = tag
            putExtra(EXTRA_NOTICE, notice.id)
            notice.event?.let { putExtra(EXTRA_EVENT, it) }
        }
        return PendingIntent.getActivity(ctx, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun swipe(notice: CameraNotice): PendingIntent {
        val intent = Intent(ctx, CameraNoticeReceiver::class.java).apply {
            identifier = notice.id
            putExtra(EXTRA_NOTICE, notice.id)
        }
        return PendingIntent.getBroadcast(ctx, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    /** Posts or replaces the notification of the visit behind [tag]. With [alert] false it makes
     * no sound, also when it replaces nothing. Returns whether Android took it. */
    fun post(notice: CameraNotice, tag: String, picture: Bitmap?, alert: Boolean, lockContent: Boolean): Boolean {
        if (!ready(notice.level)) return false
        val channel = CameraChannels.of(notice.level)
        val words = text(notice)
        val public = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_push_small)
            .setContentTitle(ctx.getString(if (notice.test) R.string.note_test_public else R.string.note_public))
            .setShowWhen(notice.startedAt != null)
            .also { b -> notice.startedAt?.let { b.setWhen(it.toInstant().toEpochMilli()) } }
            .build()
        val built = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_push_small)
            .setContentTitle(title(notice))
            .setContentText(words.substringBefore('\n'))
            .setStyle(NotificationCompat.BigTextStyle().bigText(words))
            .setLargeIcon(picture)
            .setPriority(if (notice.level == "concern") NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setShowWhen(notice.startedAt != null)
            .also { b -> notice.startedAt?.let { b.setWhen(it.toInstant().toEpochMilli()) } }
            .setVisibility(if (lockContent) NotificationCompat.VISIBILITY_PUBLIC else NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setLocalOnly(true)
            .setAutoCancel(true)
            .setSilent(!alert)
            .setTimeoutAfter(Duration.between(Instant.now(), notice.expiresAt).toMillis().coerceAtLeast(1))
            .setContentIntent(tap(notice, tag))
            .setDeleteIntent(swipe(notice))
            .addExtras(android.os.Bundle().apply { putString(EXTRA_NOTICE, notice.id) })
            .build()
        return try {
            // A visit that rose changes channel. Replacing in place could keep the old one's sound.
            if (system.activeNotifications.any { it.id == ID && it.tag == tag && it.notification.channelId != channel }) {
                system.cancel(tag, ID)
            }
            NotificationManagerCompat.from(ctx).notify(tag, ID, built)
            true
        } catch (_: SecurityException) {
            // The permission can be withdrawn between the check and the post.
            false
        }
    }

    fun posted(): List<PostedNotice> = system.activeNotifications
        .filter { it.id == ID && it.tag?.startsWith("camera:") == true }
        .map { PostedNotice(it.tag, it.notification.extras.getString(EXTRA_NOTICE)) }

    fun cancel(tag: String) = system.cancel(tag, ID)

    /** Removes the posted notification that shows this id, if it is still the one shown. */
    fun cancelNotice(id: String) = posted().filter { it.id == id }.forEach { cancel(it.tag) }

    fun cancelAll() = posted().forEach { cancel(it.tag) }

    companion object {
        /** Every camera notification has this number and the tag of its visit. */
        const val ID = 41
        const val EXTRA_NOTICE = "ai.havencore.companion.CAMERA_NOTICE"
        const val EXTRA_EVENT = "ai.havencore.companion.CAMERA_EVENT"
    }
}
