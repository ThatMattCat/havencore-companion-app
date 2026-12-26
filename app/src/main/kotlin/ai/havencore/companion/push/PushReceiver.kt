package ai.havencore.companion.push

import ai.havencore.companion.HavenCoreApp
import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.MessagingReceiver
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage

class PushReceiver : MessagingReceiver() {

    override fun onMessage(context: Context, message: PushMessage, instance: String) {
        val app = (context.applicationContext as HavenCoreApp).container
        if (app.display.active.value) return
        when (val route = routePush(message.content)) {
            // Nothing of the payload is logged: a malformed one may hold anything.
            PushRoute.Ignore -> Log.w("Push:Recv", "ignored a push that is not for this app")
            PushRoute.Reminder -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        app.reminders.sync()
                    } finally {
                        pending.finish()
                    }
                }
            }
            is PushRoute.Camera -> {
                val pending = goAsync()
                val work = app.cameraNotices.onHint(route.id)
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        // The broadcast may be held for about ten seconds. The fetch goes on after it.
                        withTimeoutOrNull(9_000) { work.join() }
                    } finally {
                        pending.finish()
                    }
                }
            }
            is PushRoute.General -> app.pushNotifier.notify(route.payload)
        }
    }

    override fun onNewEndpoint(context: Context, endpoint: PushEndpoint, instance: String) {
        Log.i("Push:Reg", "new endpoint for instance=$instance")
        val app = (context.applicationContext as HavenCoreApp).container
        if (app.display.active.value) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.pushManager.onEndpoint(endpoint.url)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onRegistrationFailed(context: Context, reason: FailedReason, instance: String) {
        Log.w("Push:Reg", "registration failed for instance=$instance: $reason")
        val app = (context.applicationContext as HavenCoreApp).container
        if (app.display.active.value) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.pushManager.onRegistrationFailed(reason)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onUnregistered(context: Context, instance: String) {
        Log.i("Push:Reg", "unregistered instance=$instance")
        val app = (context.applicationContext as HavenCoreApp).container
        if (app.display.active.value) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.pushManager.onUnregistered()
            } finally {
                pending.finish()
            }
        }
    }
}
