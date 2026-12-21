package ai.havencore.companion.voice.avatar

import ai.havencore.companion.audio.TtsPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Schedules Live2D mouth shapes against the active [TtsPlayer]'s playback
 * position, using a Rhubarb [VisemeTimeline] as the source of truth.
 *
 * Lifecycle:
 * - Construct once per AppContainer, keep around.
 * - Call [setTimeline] when a new TTS clip begins playing (or with null
 *   when no timeline is available — e.g. server lacks Rhubarb).
 * - Observers collect [currentShape] from a coroutine; the scheduler
 *   internally subscribes to [TtsPlayer.currentPositionMs] and computes
 *   the appropriate shape per tick.
 *
 * Output emits [MouthShape.Closed] whenever no timeline is active or the
 * player is not in [TtsPlayer.State.Playing].
 */
class VisemeScheduler(private val ttsPlayer: TtsPlayer) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _currentShape = MutableStateFlow(MouthShape.Closed)
    val currentShape: StateFlow<MouthShape> = _currentShape.asStateFlow()

    private var timeline: VisemeTimeline? = null
    private var pollJob: Job? = null

    // Lerp state — interpolate from [fromShape] toward [toShape] over
    // [LERP_DURATION_MS] starting at [lerpStartedAt]. Without this the
    // mouth snaps between cues every ~80 ms which reads as "fake".
    private var fromShape = MouthShape.Closed
    private var toShape = MouthShape.Closed
    private var lerpStartedAt = 0L
    private var lastCueValue: String? = null

    @Synchronized
    fun setTimeline(t: VisemeTimeline?) {
        timeline = t
        lastCueValue = null
        fromShape = MouthShape.Closed
        toShape = MouthShape.Closed
        lerpStartedAt = System.nanoTime() / 1_000_000L
        android.util.Log.i(
            "VisemeSched",
            "setTimeline: ${if (t == null) "null (mouth held closed)" else "${t.mouthCues.size} cues, duration=${t.metadata.duration}s"}",
        )
        if (t == null) {
            pollJob?.cancel()
            pollJob = null
            _currentShape.value = MouthShape.Closed
            return
        }
        ensurePolling()
    }

    /**
     * Append a batch of cues to the active streaming timeline, shifted by
     * [offsetMs] so they share the cumulative time base the player's
     * position uses. Used by the streaming TTS path — server emits one
     * `visemes` event per synthesized sentence, each with chunk-local
     * cues + the chunk's cumulative offset.
     *
     * Does NOT reset lerp state — the mouth stays mid-transition across
     * chunk boundaries instead of snapping back to closed every time a
     * new batch lands. No-op if no streaming timeline is active.
     */
    @Synchronized
    fun appendCues(cues: List<VisemeTimeline.Cue>, offsetMs: Long) {
        val current = timeline ?: return
        timeline = current.appendCues(cues, offsetMs)
    }

    fun release() {
        pollJob?.cancel()
        pollJob = null
        scope.cancel()
    }

    private fun ensurePolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            ttsPlayer.currentPositionMs.collect { posMs -> tick(posMs) }
        }
    }

    @Synchronized
    private fun tick(posMs: Long) {
        val tl = timeline
        val isPlaying = ttsPlayer.state.value is TtsPlayer.State.Playing
        if (tl == null || !isPlaying) {
            _currentShape.value = MouthShape.Closed
            return
        }

        val cue = tl.cueAt(posMs / 1000.0)
        val targetValue = cue?.value ?: "X"
        val target = SHAPES[targetValue] ?: MouthShape.Closed

        val now = System.nanoTime() / 1_000_000L
        if (lastCueValue != targetValue) {
            // Start a new lerp from where we currently are toward the
            // newly-active cue's target shape.
            fromShape = _currentShape.value
            toShape = target
            lerpStartedAt = now
            lastCueValue = targetValue
        }

        val t = ((now - lerpStartedAt).toFloat() / LERP_DURATION_MS).coerceIn(0f, 1f)
        _currentShape.value = MouthShape(
            a = lerp(fromShape.a, toShape.a, t),
            i = lerp(fromShape.i, toShape.i, t),
            u = lerp(fromShape.u, toShape.u, t),
            e = lerp(fromShape.e, toShape.e, t),
            o = lerp(fromShape.o, toShape.o, t),
        )
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private companion object {
        const val LERP_DURATION_MS = 40f

        // Preston-Blair viseme → Mao vowel weights (ParamA/I/U/E/O). Each
        // cue is near one-hot — the phoneme hint per row picks the dominant
        // vowel — and the magnitude doubles as openness (A/D part the mouth
        // wide, G barely opens it). Starting points; tune against the rig.
        val SHAPES: Map<String, MouthShape> = mapOf(
            "X" to MouthShape(),                        // silence
            "A" to MouthShape(a = 0.90f),               // ah
            "B" to MouthShape(i = 0.75f),               // ee/i
            "C" to MouthShape(e = 0.60f, a = 0.15f),    // eh/I/EI
            "D" to MouthShape(a = 0.70f, e = 0.15f),    // aa/AY
            "E" to MouthShape(o = 0.80f),               // oh/O
            "F" to MouthShape(u = 0.85f),               // oo/U
            "G" to MouthShape(i = 0.20f),               // f/v
            "H" to MouthShape(a = 0.35f, e = 0.15f),    // l
        )
    }
}
