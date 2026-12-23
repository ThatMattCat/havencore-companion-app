package ai.havencore.companion.pairing

import kotlinx.serialization.Serializable

// Only the open voice panel holds these pairs. No chat session, saved state or event stream.
@Serializable
internal class Exchange(val question: String, val answer: String)

@Serializable
internal class DisplayQuestion(
    val assignment: String,
    val revision: Long,
    val selection: List<String>,
    val question: String,
    val history: List<Exchange>,
    val online: Boolean,
)

@Serializable
internal class DisplayReply(
    val pairing_id: String,
    val assignment: String,
    val revision: Long,
    val answer: String? = null,
    val commands: List<DisplayCommand> = emptyList(),
    val together: Boolean = false,
)
