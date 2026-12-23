package ai.havencore.companion

import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.kiosk.*
import ai.havencore.companion.ui.theme.HavenCoreTheme
import ai.havencore.companion.ui.theme.HavenTokens
import android.content.Intent
import android.os.BatteryManager
import android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.WindowCompat
import java.time.ZonedDateTime
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val clock = ZonedDateTime.parse("2026-12-20T10:42:00Z")
private val forecast = Reading("weather.here", "Weather", "partlycloudy", current = 12.0, unit = "°C")
private val sensor = Reading("binary_sensor.motion", "Motion", "off", kind = "motion",
    triggered = "2026-12-20T10:40:00Z")
private val bell = Reading("automation.chime", "Front door bell", "on", triggered = sensor.triggered)
private val displayRoom = Dashboard("tablet", "assignment", "office", "Office", listOf(forecast, sensor, bell))

class DisplayPreferencesTest {
    @Test fun scheduleBoundariesAndOvernightDay() {
        val regular = DisplayPreferences()
        for (hour in 0..23) {
            val day = hour in 7..21
            assertEquals(if (day) .7f else .2f, regular.brightness(hour, false))
            assertEquals(if (day) .35f else .1f, regular.brightness(hour, true))
            assertEquals(if (day) .2f else .7f, regular.copy(dayStart = 22, nightStart = 7).brightness(hour, false))
        }
        assertFalse(regular.copy(nightStart = 7).valid())
        assertFalse(regular.copy(idleMinutes = -1).valid())
        assertFalse(regular.copy(dayLevel = 0).valid())
        assertFalse(regular.copy(nightLevel = 101).valid())
        assertTrue(regular.copy(idleMinutes = 0).valid())
    }

    @Test fun onlyFreshSelectedEventsInContinuousAuthorizedSnapshotsWake() {
        val now = clock.toInstant()
        val recent = now.minusSeconds(8).toString()
        val prefs = DisplayPreferences(motion = sensor.entity_id, doorbell = bell.entity_id)
        fun wakes(event: Reading, previous: Dashboard? = displayRoom) =
            displayRoom.copy(entities = listOf(event)).shouldWake(previous, prefs, now)
        val motion = sensor.copy(state = "on", triggered = recent)
        val doorbell = bell.copy(triggered = recent)
        for (row in listOf(motion, doorbell)) {
            assertTrue(wakes(row))
            assertFalse(wakes(row, null))
            assertFalse(wakes(row, displayRoom.copy(assignment = "other")))
            assertFalse(wakes(row, displayRoom.copy(pairing_id = "other")))
            assertFalse(wakes(row, displayRoom.copy(entities = emptyList())))
            assertFalse(wakes(row, displayRoom.copy(entities = listOf(row))))
            assertFalse(wakes(row, displayRoom.copy(entities = listOf(row.copy(state = "stale")))))
            assertFalse(wakes(row.copy(triggered = null)))
            assertFalse(wakes(row.copy(triggered = "invalid")))
            assertFalse(wakes(row.copy(triggered = now.minusSeconds(31).toString())))
            assertFalse(wakes(row.copy(triggered = now.plusSeconds(1).toString())))
            assertFalse(wakes(row.copy(state = "unavailable")))
            assertFalse(wakes(row.copy(entity_id = row.entity_id + "_other")))
            assertFalse(displayRoom.copy(entities = listOf(row)).shouldWake(displayRoom, DisplayPreferences(), now))
        }
        assertFalse(wakes(motion.copy(kind = "door")))
        assertFalse(wakes(motion.copy(state = "off")))
        assertFalse(wakes(motion, displayRoom.copy(entities = listOf(sensor.copy(state = "on")))))
        assertTrue(wakes(doorbell, displayRoom.copy(entities = listOf(bell.copy(triggered = null, updated = bell.triggered)))))
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w1120dp-h700dp-land-mdpi")
class ScreensaverTest {
    @get:Rule val snapshots = ComposeSnapshotRule()
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun externalPowerKeepsKioskAwakeEvenWhenChargingPauses() {
        Robolectric.buildActivity(ComponentActivity::class.java).use { host ->
            val activity = host.setup().get()
            val window = activity.window
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            val original = bars.systemBarsBehavior
            window.attributes = window.attributes.apply { screenBrightness = .38f }
            val display = KioskWindow(window)
            fun power(plugged: Int, status: Int, awake: Boolean, charging: Boolean?) {
                activity.sendBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED)
                    .putExtra(BatteryManager.EXTRA_PLUGGED, plugged)
                    .putExtra(BatteryManager.EXTRA_STATUS, status))
                ui.waitForIdle()
                assertEquals(awake, window.attributes.flags and FLAG_KEEP_SCREEN_ON != 0)
                assertEquals(charging, display.reading.charging)
            }
            display.resume()
            assertEquals(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE, bars.systemBarsBehavior)
            power(1, BatteryManager.BATTERY_STATUS_CHARGING, awake = true, charging = true)
            display.applyBrightness(.1f)
            power(1, BatteryManager.BATTERY_STATUS_NOT_CHARGING, awake = true, charging = false)
            power(1, BatteryManager.BATTERY_STATUS_FULL, awake = true, charging = true)
            power(0, BatteryManager.BATTERY_STATUS_FULL, awake = false, charging = false)
            power(2, BatteryManager.BATTERY_STATUS_UNKNOWN, awake = true, charging = null)
            power(2, BatteryManager.BATTERY_STATUS_CHARGING, awake = true, charging = true)
            power(0, BatteryManager.BATTERY_STATUS_DISCHARGING, awake = false, charging = false)
            power(4, BatteryManager.BATTERY_STATUS_CHARGING, awake = true, charging = true)
            assertEquals(.1f, window.attributes.screenBrightness)
            display.pause()
            assertEquals(.38f, window.attributes.screenBrightness)
            assertEquals(original, bars.systemBarsBehavior)
            power(1, BatteryManager.BATTERY_STATUS_CHARGING, awake = false, charging = true)
        }
    }

    private fun preview(name: String, night: Boolean = false, dynamic: Boolean = false) {
        val weather = if (night) forecast.copy(state = "clear-night", current = 7.0) else forecast
        val state = mutableStateOf(DisplayState(Connection.Online, displayRoom.copy(entities = listOf(weather)),
            order = listOf(weather.entity_id), preferences = DisplayPreferences(wakeWord = night)))
        val now = if (night) clock.withHour(22).withMinute(15) else clock
        var taps = 0
        Robolectric.buildActivity(ComponentActivity::class.java).use { host ->
            val activity = host.setup().get()
            activity.setContent {
                HavenCoreTheme(darkTheme = night, dynamicColor = dynamic) {
                    Screensaver(state.value, now, failed = false) { taps++ }
                }
            }
            fun render(suffix: String) {
                ui.waitForIdle()
                ui.runOnIdle { renderScreen(name + suffix, activity, "hc20") }
            }
            val target = HavenTokens.Layout.TouchTarget
            ui.onNodeWithText("Touch to return").assertIsDisplayed().assertHasClickAction()
                .assertWidthIsAtLeast(target).assertHeightIsAtLeast(target)
            render("")
            ui.onNodeWithText("Touch to return").performTouchInput { click(topLeft) }
            assertEquals(1, taps)
            ui.runOnIdle {
                state.value = state.value.copy(order = emptyList(), preferences = DisplayPreferences(hills = false))
            }
            ui.onNodeWithText("°C", substring = true).assertDoesNotExist()
            render("-plain")
            ui.runOnIdle { state.value = DisplayState(Connection.Offline) }
            ui.onNodeWithText("Room offline").assertIsDisplayed()
            ui.onNodeWithText("°C", substring = true).assertDoesNotExist()
            render("-offline")
        }
    }

    @Test fun day() = preview("day")
    @Test fun night() = preview("night", night = true)
    @Test @Config(qualifiers = "en-rUS-w800dp-h1024dp-port-mdpi")
    fun portrait() = preview("portrait")
    @Test @Config(qualifiers = "en-rUS-w480dp-h900dp-port-mdpi")
    fun dynamic() = preview("dynamic", dynamic = true)
    @Test @Config(qualifiers = "en-rUS-w320dp-h680dp-port-night-mdpi", fontScale = 1.3f)
    fun narrow() = preview("narrow", night = true)
}
