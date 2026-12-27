package ai.havencore.companion

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Spoken requests keep their own conversation, apart from the text chat. */
@RunWith(RobolectricTestRunner::class)
class VoiceSessionSettingsTest {
    private val settings
        get() = ApplicationProvider.getApplicationContext<HavenCoreApp>().container.settings

    @Test
    fun voiceAndChatSessionsAreStoredApart() = runBlocking {
        settings.setLastSessionId("chat")
        assertNull(settings.voiceSessionId())

        settings.setVoiceSessionId("voice")
        assertEquals("chat", settings.lastSessionId())
        assertEquals("voice", settings.voiceSessionId())

        settings.setLastSessionId(null)
        assertEquals("voice", settings.voiceSessionId())
        settings.setVoiceSessionId(null)
        assertNull(settings.voiceSessionId())
    }
}
