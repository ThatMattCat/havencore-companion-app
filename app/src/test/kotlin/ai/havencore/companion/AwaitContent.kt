package ai.havencore.companion

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.snapshots.ObserverHandle
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import org.junit.rules.ExternalResource
import org.robolectric.Shadows.shadowOf

// Deliver externally produced DataStore and MockWebServer updates before
// asking Compose to settle navigation and loading indicators.
internal fun ComposeTestRule.awaitContent(text: String) {
    waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        Snapshot.sendApplyNotifications()
        onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }
}

// Robolectric replaces the main looper between tests while the global Compose
// snapshot manager can outlive it. Route pending writes to this test's looper,
// including changes that arrive while a network request or View.draw is active.
class ComposeSnapshotRule : ExternalResource() {
    private lateinit var observer: ObserverHandle

    override fun before() {
        val main = Handler(Looper.getMainLooper())
        observer = Snapshot.registerGlobalWriteObserver {
            main.post { Snapshot.sendApplyNotifications() }
        }
    }

    override fun after() {
        observer.dispose()
        shadowOf(Looper.getMainLooper()).idle()
        Snapshot.sendApplyNotifications()
    }
}
