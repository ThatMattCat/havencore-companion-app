package ai.havencore.companion.pairing

import ai.havencore.companion.HavenCoreApp
import ai.havencore.companion.R
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val CHANGE = "reminder_change"

// This is all that crosses the process boundary. Never persist credentials,
// notification content or a destination URL in a PendingIntent or a job.
@Serializable
internal data class ReminderAction(
    val pairingId: String,
    val taskId: String,
    val deliveryId: String,
    val action: String,
) {
    fun button(context: Context): NotificationCompat.Action {
        val intent = Intent(context, ReminderActionReceiver::class.java).apply {
            identifier = "$deliveryId/${this@ReminderAction.action}"
            putExtra(CHANGE, Json.encodeToString(this@ReminderAction))
        }
        val pending = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        val label = if (action == "done") R.string.reminder_done else R.string.reminder_snooze
        return NotificationCompat.Action.Builder(0, context.getString(label), pending)
            .setAuthenticationRequired(true)
            .setShowsUserInterface(false)
            .build()
    }

    companion object {
        fun from(extras: PersistableBundle): ReminderAction =
            Json.decodeFromString(requireNotNull(extras.getString(CHANGE)))
    }
}

class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if ((context.applicationContext as HavenCoreApp).container.display.active.value) return
        val encoded = intent.getStringExtra(CHANGE) ?: return
        val change = Json.decodeFromString<ReminderAction>(encoded)
        val scheduler = context.getSystemService(JobScheduler::class.java)
        val service = ComponentName(context, ReminderActionService::class.java)
        val jobs = scheduler.allPendingJobs
        if (jobs.any { it.service == service && it.extras.getString(CHANGE) == encoded }) return

        // Receivers run serially on the main thread. Reserve a free id, avoiding
        // hash collisions that could silently replace another pending change.
        val id = (1..jobs.size + 1).first { candidate -> jobs.none { it.id == candidate } }
        val job = JobInfo.Builder(id, service)
            .setPersisted(true)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setExtras(PersistableBundle().apply { putString(CHANGE, encoded) })
            .build()
        val queued = try {
            scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS
        } catch (_: IllegalStateException) {
            false // System job limit. Leave both actions available.
        }
        val notifier = (context.applicationContext as HavenCoreApp).container.pushNotifier
        notifier.pending(change, queued)
    }
}

class ReminderActionService : JobService() {
    private val running = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val inbox = (application as HavenCoreApp).container.reminders
        running[params.jobId] = CoroutineScope(Dispatchers.Main).launch {
            val retry = withContext(Dispatchers.IO) { inbox.submit(ReminderAction.from(params.extras)) }
            running.remove(params.jobId)
            jobFinished(params, retry)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params.jobId)?.cancel()
        return true
    }
}
