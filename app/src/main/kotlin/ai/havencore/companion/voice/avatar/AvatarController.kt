package ai.havencore.companion.voice.avatar

import ai.havencore.companion.audio.TtsPlayer
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Single state-flow surface consumed by [AvatarOverlayService]'s WebView
 * bridge. Owns the [AvatarUiState] and merges in mouth-shape updates from
 * the [VisemeScheduler]; phase + caption transitions are pushed in
 * imperatively by [VoiceTurnRunner] and the overlay service.
 *
 * Activity tracking ([lastActivityAtMs]) is bumped on every imperative
 * call and on every viseme tick during Speaking, so the [IdleWatcher]
 * can dismiss the overlay after a quiescent stretch.
 *
 * Expression-source policy: the expression is phase-derived by default
 * ([expressionFor]), but once the agent sends an `avatar_state` cue for
 * the turn, [setExpression] latches the server-chosen affect and it
 * overrides the phase mapping for the rest of this overlay session — so
 * the face the model picked survives the Thinking → Speaking → Idle phase
 * walk. The latched value is from the fixed 7-value enum; the JS bridge
 * maps it onto one of Mao's .exp3.json expressions.
 */
class AvatarController(
    private val visemeScheduler: VisemeScheduler,
    private val ttsPlayer: TtsPlayer,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(AvatarUiState())
    val state: StateFlow<AvatarUiState> = _state.asStateFlow()

    @Volatile
    var lastActivityAtMs: Long = SystemClock.elapsedRealtime()
        private set

    private var visemeCollector: Job? = null
    private var ttsStateCollector: Job? = null

    // Server-driven affect hint. Once the agent emits an `avatar_state`
    // frame for the in-flight turn, the parsed expression is latched here
    // and takes precedence over the phase-derived expression for the rest
    // of this overlay session. Null until the first cue arrives. Cleared
    // by [setError] and [reset] — an error always shows its own face.
    @Volatile
    private var affectExpression: String? = null

    fun start() {
        if (visemeCollector?.isActive != true) {
            visemeCollector = scope.launch {
                visemeScheduler.currentShape.collect { shape ->
                    bumpActivity()
                    _state.update {
                        it.copy(
                            mouthA = shape.a,
                            mouthI = shape.i,
                            mouthU = shape.u,
                            mouthE = shape.e,
                            mouthO = shape.o,
                        )
                    }
                }
            }
        }
        if (ttsStateCollector?.isActive != true) {
            ttsStateCollector = scope.launch {
                ttsPlayer.state.collect { _ -> bumpActivity() }
            }
        }
    }

    fun setPhase(phase: AvatarPhase) {
        bumpActivity()
        _state.update {
            it.copy(phase = phase, expression = affectExpression ?: expressionFor(phase))
        }
    }

    /**
     * Latch a server-driven affect hint (the agent's `avatar_state` cue).
     * Overrides the phase-derived expression until the overlay is torn
     * down. The value is one of the fixed enum keys; the JS bridge clamps
     * an unrecognized one to neutral. Blank input is ignored.
     */
    fun setExpression(expression: String) {
        val value = expression.trim().ifEmpty { return }
        affectExpression = value
        bumpActivity()
        _state.update { it.copy(expression = value) }
    }

    fun setCaption(text: String?) {
        bumpActivity()
        _state.update { it.copy(caption = text) }
    }

    fun setError(message: String) {
        bumpActivity()
        affectExpression = null
        _state.update {
            it.copy(
                phase = AvatarPhase.Error,
                expression = expressionFor(AvatarPhase.Error),
                caption = message,
            )
        }
    }

    fun reset() {
        bumpActivity()
        affectExpression = null
        _state.value = AvatarUiState()
    }

    fun release() {
        visemeCollector?.cancel()
        ttsStateCollector?.cancel()
        scope.cancel()
    }

    private fun bumpActivity() {
        lastActivityAtMs = SystemClock.elapsedRealtime()
    }

    // Phase-derived fallback expression, used until (and unless) the
    // server latches an affect hint via [setExpression]. Values are drawn
    // from the fixed 7-value enum so the agent, this controller, and the
    // JS EXPRESSION_MAP all speak one vocabulary.
    private fun expressionFor(phase: AvatarPhase): String = when (phase) {
        AvatarPhase.Idle -> "neutral"
        AvatarPhase.Listening -> "neutral"
        AvatarPhase.Thinking -> "thinking"
        AvatarPhase.Speaking -> "neutral"
        AvatarPhase.Error -> "sad"
    }
}
