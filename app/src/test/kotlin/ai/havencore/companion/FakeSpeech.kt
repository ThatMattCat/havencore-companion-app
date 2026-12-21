package ai.havencore.companion

import ai.havencore.companion.ui.kiosk.RoomSpeech
import ai.havencore.companion.voice.avatar.MouthShape
import kotlinx.coroutines.channels.Channel

internal class FakeSpeech : RoomSpeech {
    val wake = Channel<Unit>()
    val captured = Channel<Boolean>()
    val transcript = Channel<String>()
    val finished = Channel<Unit>()
    val captures = mutableListOf<Boolean>()
    val replies = mutableListOf<String>()
    var fail = false
    var focus = false
    var detecting = false
    lateinit var lostFocus: () -> Unit

    suspend fun detect() {
        check(!detecting && !focus)
        detecting = true
        try { wake.receive() } finally { detecting = false }
    }

    override fun takeFocus(interrupted: () -> Unit): Boolean {
        check(!focus)
        focus = true
        lostFocus = interrupted
        return true
    }

    override suspend fun listen(followUp: Boolean, peak: (Int) -> Unit, processing: () -> Unit): String? {
        check(!detecting && focus)
        captures.add(followUp)
        peak(4400)
        if (!captured.receive()) return null
        processing()
        return transcript.receive()
    }

    override suspend fun speak(text: String, started: () -> Unit, mouth: (MouthShape) -> Unit) {
        check(!detecting && focus)
        replies.add(text)
        check(!fail)
        started()
        mouth(MouthShape(a = .7f))
        finished.receive()
    }

    override fun stop() {
        focus = false
    }
}
