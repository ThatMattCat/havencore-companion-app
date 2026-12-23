package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.DisplayCommand
import ai.havencore.companion.pairing.DisplayReply
import ai.havencore.companion.pairing.Exchange
import ai.havencore.companion.ui.components.RoomIntent
import ai.havencore.companion.ui.components.RoomRequest
import ai.havencore.companion.ui.components.RoomTarget
import ai.havencore.companion.ui.components.requestTarget
import ai.havencore.companion.voice.avatar.AvatarPhase
import ai.havencore.companion.voice.avatar.MouthShape
import android.content.Context
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// A cancelled engine can still be closing its recorder when a tap or recreation arrives.
internal val roomMicrophone = Mutex()

internal data class VoiceAnswer(
    val question: Int?,
    val caption: String,
    val legacy: List<RoomTarget> = emptyList(),
    private val legacyCommands: List<DisplayCommand> = emptyList(),
    val understood: Boolean = true,
    val review: DashboardReview? = null,
) {
    val commands = review?.commands ?: legacyCommands
    val choices = review?.items?.map { it.id } ?: legacy.map { it.id }
    val awaitingChoice = choices.size > 1 || review?.read == false || legacy.isNotEmpty()

    fun command(id: String, current: DisplayState): DisplayCommand? {
        val room = current.room ?: return null
        if (current.pending != null) return null
        if (review != null) {
            if (!review.current(current)) return null
            return commands.singleOrNull { it.entity_id == id }
        }
        val target = legacy.singleOrNull { it.id == id } ?: return null
        return current.favorites.singleOrNull { it.requestTarget(room) == target }
            ?.command(room)?.takeIf { it in commands }
    }
}

/** Compatibility only for agents predating paired conversations. */
internal fun Context.roomAnswer(text: String, state: DisplayState): VoiceAnswer {
    val room = checkNotNull(state.room)
    if (room.dashboard != null) return dashboardAnswer(text, state)
    val phrase = text.trim().trimEnd('!', '.', '?').replaceFirst(Regex("(?i)^hey selene[, ]+"), "")
    val request = RoomRequest.parse(phrase)
        ?: return VoiceAnswer(null, getString(S.selene_prompt), understood = false)
    val matches = request.choices(room.area_id, state.favorites.mapNotNull { it.requestTarget(room) })
    val title = request.intent.title
    if (matches.isEmpty()) return VoiceAnswer(title, getString(S.selene_no_target), understood = false)
    if (request.intent == RoomIntent.Temperature) {
        if (matches.size > 1) return VoiceAnswer(title, getString(S.selene_multiple), matches)
        val reading = checkNotNull(matches.single().temperature)
        val value = reading.substringBefore(' ').toDouble()
        val digits = kotlin.math.abs(value).toBigDecimal().stripTrailingZeros().toPlainString()
        val number = if (value < 0) getString(S.selene_minus, digits) else digits
        val unit = getString(when (reading.substringAfter(' ')) {
            "°C" -> S.selene_celsius
            "°F" -> S.selene_fahrenheit
            "K" -> S.selene_kelvin
            else -> S.selene_degrees
        })
        return VoiceAnswer(title, getString(S.selene_temperature, "$number $unit"))
    }
    val power = checkNotNull(request.intent.power)
    val choices = matches.filter { it.power != power }
    val commands = state.favorites.mapNotNull { it.command(room) }
        .filter { it.power == power && choices.any { target -> target.id == it.entity_id } }
    return VoiceAnswer(title, getString(when {
        choices.isNotEmpty() -> S.selene_choose
        power -> S.selene_already_on
        else -> S.selene_already_off
    }), choices, commands)
}

internal enum class VoiceStep(val title: Int, val phase: AvatarPhase) {
    Listening(S.selene_listening, AvatarPhase.Listening),
    FollowUp(S.selene_following, AvatarPhase.Listening),
    Thinking(S.selene_thinking, AvatarPhase.Thinking),
    Speaking(S.selene_speaking, AvatarPhase.Speaking),
    Answer(S.selene_done, AvatarPhase.Idle),
    Error(S.selene_error, AvatarPhase.Error),
}

internal data class VoiceTurn(
    val step: VoiceStep,
    val answer: VoiceAnswer? = null,
    val error: Int? = null,
    val willFollow: Boolean = false,
) {
    fun face(mouth: MouthShape = MouthShape.Closed): MoonFace {
        val shape = if (step == VoiceStep.Speaking) mouth else MouthShape.Closed
        val expression = when (step) {
            VoiceStep.Error -> MoonExpression.Sad
            VoiceStep.Thinking -> MoonExpression.Thinking
            VoiceStep.Speaking, VoiceStep.Answer ->
                if (answer?.understood == true) MoonExpression.Happy else MoonExpression.Concerned
            else -> MoonExpression.Neutral
        }
        return MoonFace(step.phase, expression, shape)
    }
}

internal interface RoomSpeech {
    fun takeFocus(interrupted: () -> Unit): Boolean
    suspend fun listen(followUp: Boolean, peak: (Int) -> Unit, processing: () -> Unit): String?
    suspend fun speak(text: String, started: () -> Unit, mouth: (MouthShape) -> Unit)
    fun stop()
}

/** Main-thread, ephemeral. One instance per foreground assignment and owner configuration. */
internal class RoomVoice(
    private val context: Context,
    private val scope: CoroutineScope,
    private val current: () -> DisplayState,
    private val converse: suspend (DisplayState, String, List<Exchange>) -> DisplayReply,
    private val createSpeech: () -> RoomSpeech,
) {
    var turn by mutableStateOf<VoiceTurn?>(null)
        private set
    val amplitude = MutableStateFlow(0)
    val mouth = MutableStateFlow(MouthShape.Closed)
    private var task: Job? = null
    private var audio: RoomSpeech? = null
    private var finishAfterSpeech = false
    private var history = emptyList<Exchange>()

    // A ring may accompany the current spoken caption. Never open another
    // microphone or retain a pending choice behind the alert.
    fun interruptForAlert(doorbell: Boolean) {
        if (doorbell && turn?.step == VoiceStep.Speaking && turn?.answer?.awaitingChoice != true) {
            finishAfterSpeech = true
        } else stop()
    }

    fun stop() {
        task?.cancel()
        task = null
        audio?.stop()
        audio = null
        turn = null
        history = emptyList()
        amplitude.value = 0
        mouth.value = MouthShape.Closed
    }

    fun reply() {
        if (turn?.step !in listOf(VoiceStep.Answer, VoiceStep.Error)) return
        val previous = history
        stop()
        start(previous)
    }

    fun start() = start(emptyList())

    private fun start(previous: List<Exchange>) {
        val initial = current()
        val room = initial.room ?: return
        val options = initial.preferences
        if (!options.voice || initial.pending != null || turn != null) return
        fun authorized(): DisplayState {
            val state = current()
            if (state.room?.assignment != room.assignment || state.room.pairing_id != room.pairing_id ||
                state.room.revision != room.revision || state.room.voice_chat != room.voice_chat ||
                state.order != initial.order || state.connection != Connection.Online ||
                !state.preferences.voice || state.preferences.avatar != options.avatar ||
                state.preferences.keepListening != options.keepListening ||
                state.preferences.onlineAnswers != options.onlineAnswers ||
                state.preferences.followUp != options.followUp || state.preferences.handsFree != options.handsFree ||
                state.origin != initial.origin || state.pending != null) {
                throw CancellationException("Display changed")
            }
            return state
        }

        finishAfterSpeech = false
        history = previous
        turn = VoiceTurn(VoiceStep.Listening)
        task = scope.launch {
            var failure = S.selene_busy
            try {
                val speech = createSpeech()
                audio = speech
                try {
                    check(speech.takeFocus(::stop))
                    var follow = false
                    while (true) {
                        authorized()
                        amplitude.value = 0
                        turn = if (follow) VoiceTurn(VoiceStep.FollowUp, turn?.answer.takeIf { room.voice_chat })
                            else VoiceTurn(VoiceStep.Listening)
                        failure = S.selene_capture_failed
                        val text = withTimeout(45_000) {
                            roomMicrophone.withLock {
                                speech.listen(follow, { amplitude.value = it }) {
                                    ensureActive()
                                    authorized()
                                    failure = S.selene_stt_failed
                                    turn = VoiceTurn(VoiceStep.Thinking)
                                }
                            }
                        }
                        ensureActive()
                        if (text.isNullOrBlank()) {
                            if (follow) return@launch
                            turn = VoiceTurn(VoiceStep.Error, error = S.selene_empty)
                            break
                        }
                        val before = authorized()
                        val reply = if (room.voice_chat) {
                            failure = S.selene_chat_failed
                            val result = withTimeout(65_000) { converse(before, text, history) }
                            ensureActive()
                            val state = authorized()
                            failure = S.display_changed
                            val answer = context.conversationAnswer(result, state)
                            history = (history + Exchange(text, answer.caption)).takeLast(6)
                            answer
                        } else context.roomAnswer(text, before)
                        failure = S.selene_tts_failed
                        turn = VoiceTurn(VoiceStep.Thinking, reply)
                        withTimeout(if (room.voice_chat) 80_000L else 35_000L) {
                            speech.speak(reply.caption, {
                                ensureActive()
                                authorized()
                                turn = VoiceTurn(VoiceStep.Speaking, reply)
                            }, { if (isActive) mouth.value = it })
                        }
                        ensureActive()
                        authorized()
                        mouth.value = MouthShape.Closed
                        if (finishAfterSpeech) return@launch
                        val again = options.followUp && !reply.awaitingChoice &&
                            (!follow || room.voice_chat && options.keepListening)
                        turn = VoiceTurn(VoiceStep.Answer, reply, willFollow = again)
                        if (!again) break
                        // Drain the speaker tail before reopening the microphone.
                        follow = true
                        delay(750)
                    }
                } finally {
                    if (audio === speech) {
                        speech.stop()
                        audio = null
                    }
                }
                delay(when {
                    turn?.answer?.awaitingChoice == true -> 20_000L
                    room.voice_chat -> 15_000L
                    else -> 5_000L
                })
            } catch (e: Throwable) {
                ensureActive()
                if (finishAfterSpeech || e is CancellationException && e !is TimeoutCancellationException) return@launch
                if (e !is Exception && e !is LinkageError) throw e
                turn = VoiceTurn(VoiceStep.Error, turn?.answer, failure)
                delay(8_000)
            } finally {
                if (isActive) {
                    history = emptyList()
                    turn = null
                    mouth.value = MouthShape.Closed
                }
            }
        }
    }
}
