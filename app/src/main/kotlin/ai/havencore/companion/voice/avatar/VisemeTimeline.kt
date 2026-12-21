package ai.havencore.companion.voice.avatar

import android.util.Base64
import android.util.Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Parsed Rhubarb Lip Sync viseme timeline. The TTS endpoint emits this as a
 * base64-encoded JSON string in the ``X-Visemes`` response header — see
 * ``services/text-to-speech/app/main.py`` for the contract and
 * ``docs/avatar-overlay.md`` for the full pipeline.
 *
 * Cue values use the Preston-Blair 9-shape alphabet: A B C D E F G H X.
 * X is silence (mouth closed). [VisemeScheduler] maps each value to a
 * [MouthShape] — a blend over Mao's five Cubism vowel parameters.
 */
@Serializable
data class VisemeTimeline(
    val metadata: Metadata = Metadata(),
    val mouthCues: List<Cue> = emptyList(),
) {
    @Serializable
    data class Metadata(val duration: Double = 0.0)

    @Serializable
    data class Cue(val start: Double, val end: Double, val value: String)

    fun cueAt(positionSec: Double): Cue? {
        // Most utterances have <50 cues; linear scan is faster than building
        // an index and avoids edge cases at gap boundaries.
        for (cue in mouthCues) {
            if (positionSec >= cue.start && positionSec < cue.end) return cue
        }
        return null
    }

    /**
     * Return a new timeline with [newCues] appended, each shifted by
     * [offsetMs] so its `start`/`end` values are expressed in *cumulative*
     * playback time. The streaming TTS path uses this once per `visemes`
     * event: the server reports chunk-local cues plus the chunk's
     * `offset_ms`, and we shift them into the same time base the player's
     * cumulative position uses.
     *
     * Metadata `duration` is grown to cover the latest cue's end so the
     * field stays a meaningful "end of known speech" marker.
     */
    fun appendCues(newCues: List<Cue>, offsetMs: Long): VisemeTimeline {
        if (newCues.isEmpty()) return this
        val offsetSec = offsetMs / 1000.0
        val shifted = newCues.map { c ->
            c.copy(start = c.start + offsetSec, end = c.end + offsetSec)
        }
        val merged = mouthCues + shifted
        val newEnd = shifted.last().end
        val grownMeta = if (newEnd > metadata.duration) metadata.copy(duration = newEnd) else metadata
        return copy(metadata = grownMeta, mouthCues = merged)
    }

    companion object {
        private const val TAG = "VisemeTimeline"

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        /**
         * Decode a base64 JSON header (the ``X-Visemes`` value) into a
         * [VisemeTimeline]. Returns null on any decode/parse failure — the
         * caller falls back to closed-mouth playback.
         */
        fun fromBase64(encoded: String): VisemeTimeline? {
            return try {
                val raw = Base64.decode(encoded, Base64.DEFAULT)
                json.decodeFromString(serializer(), String(raw, Charsets.UTF_8))
            } catch (t: Throwable) {
                Log.w(TAG, "viseme timeline decode failed: ${t.message}")
                null
            }
        }
    }
}

/**
 * Live2D mouth-parameter target for Mao's vowel-based rig: a weight in
 * 0..1 for each of the five Cubism vowel params — ParamA / ParamI /
 * ParamU / ParamE / ParamO. A Rhubarb cue picks one dominant vowel (the
 * weights are effectively one-hot); [VisemeScheduler] lerps the whole
 * vector between cues so transitions read smoothly. ParamMouthUp /
 * ParamMouthDown (smile / frown) are deliberately NOT part of this — the
 * expression layer owns them. The JS bridge clamps to 0..1, so any
 * out-of-range value here is corrected on the WebView side.
 */
data class MouthShape(
    val a: Float = 0f,
    val i: Float = 0f,
    val u: Float = 0f,
    val e: Float = 0f,
    val o: Float = 0f,
) {
    companion object {
        val Closed = MouthShape()
    }
}
