package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.pairing.PowerReading
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.view.Window
import android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.time.ZonedDateTime

/** Only the resumed shared activity owns these overrides. Never wake or dismiss the keyguard. */
internal class KioskWindow(private val window: Window) : BroadcastReceiver() {
    var now by mutableStateOf(ZonedDateTime.now())
        private set
    var resumed by mutableStateOf(false)
        private set
    var reading = PowerReading()
        private set
    private var brightness = -1f
    private var keepScreenOn = false
    private val bars = WindowCompat.getInsetsController(window, window.decorView)
    private var behavior = bars.systemBarsBehavior

    fun resume() {
        brightness = window.attributes.screenBrightness
        keepScreenOn = window.attributes.flags and FLAG_KEEP_SCREEN_ON != 0
        behavior = bars.systemBarsBehavior
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        now = ZonedDateTime.now()
        resumed = true
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        val battery = ContextCompat.registerReceiver(window.context, this, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        power(battery)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (!resumed) return
        if (intent.action == Intent.ACTION_BATTERY_CHANGED) power(intent)
        else now = ZonedDateTime.now()
    }

    private fun power(battery: Intent?) {
        val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, 0)
        val powered = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val charging = powered && (status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL)
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        reading = PowerReading(
            if (scale > 0 && level in 0..scale) (100L * level / scale).toInt() else null,
            charging.takeIf { status != null && status > BatteryManager.BATTERY_STATUS_UNKNOWN },
        )
        // Battery protection can pause charging while the wall display is still plugged in.
        keepAwake(powered)
    }

    private fun keepAwake(on: Boolean) {
        if (on) window.addFlags(FLAG_KEEP_SCREEN_ON) else window.clearFlags(FLAG_KEEP_SCREEN_ON)
    }

    fun applyBrightness(value: Float?) {
        if (!resumed) return
        val level = value ?: brightness
        if (window.attributes.screenBrightness != level) {
            window.attributes = window.attributes.apply { screenBrightness = level }
        }
    }

    fun pause() {
        window.context.unregisterReceiver(this)
        keepAwake(keepScreenOn)
        applyBrightness(null)
        resumed = false
        bars.systemBarsBehavior = behavior
        bars.show(WindowInsetsCompat.Type.systemBars())
    }
}
