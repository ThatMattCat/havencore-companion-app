package ai.havencore.companion.wakeword

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Captures one post-wake utterance to a WAV file, ending when Silero VAD
 * reports sustained silence.
 *
 * Owns its own [AudioRecord] — the foreground service must release the
 * wake-word engine (which also holds an AudioRecord) before invoking this.
 * Single-owner mic; no concurrent access.
 *
 * 16 kHz mono PCM-16, [MediaRecorder.AudioSource.MIC] — same source the
 * wake-word engine uses while listening. Galaxy S24 (and likely other
 * Samsung devices) routes AudioRecord(VOICE_COMMUNICATION) through a
 * degraded path when transitioning out of an active MIC-source recording
 * — the resulting WAV is effectively silent. Matching the source avoids
 * the transition entirely; the engine's AudioRecord is released, the
 * capture AudioRecord opens on the same source, and the mic continues to
 * produce normal audio. We lose AEC/AGC/NS vs VOICE_COMMUNICATION, but at
 * close range with a short utterance this is negligible.
 *
 * Even with matched sources, on some devices the new AudioRecord opens
 * before the engine's old one has fully released the audio HAL and the
 * first warm-up frames come back all zero. The capture loop now reads up
 * to [WARMUP_FRAMES_PER_ATTEMPT] frames per attempt and reopens up to
 * [MAX_WARMUP_ATTEMPTS] times if every sample is below
 * [SILENT_PEAK_THRESHOLD], so a slow handoff yields a logged retry rather
 * than a silent WAV. The first attempt that returns non-silent samples
 * keeps those samples in the WAV so we don't clip the user's first word.
 *
 * Endpointing contract:
 *  - Speech latch: only start the silence countdown after Silero has
 *    reported speech for [MIN_SPEECH_FRAMES] frames; protects against
 *    immediate-silence false positives at session start.
 *  - End-of-utterance: after the speech latch, [SILENCE_FRAMES_TO_END]
 *    consecutive sub-threshold frames terminate.
 *  - Hard cap: [MAX_CAPTURE_MS] absolute ceiling.
 *  - VAD short-circuit: if [SileroVad.isDegraded] flips during the run
 *    we abort early so the foreground service can surface a Failed event
 *    instead of waiting out the hard cap on noise.
 */
class WakeCaptureSession(
    private val ctx: Context,
    private val vad: SileroVad,
) {

    data class Result(
        val file: File,
        val durationMs: Long,
        val hadSpeech: Boolean,
        val totalFrames: Int,
        val speechFrames: Int,
    )

    @SuppressLint("MissingPermission")
    suspend fun capture(
        outDir: File,
        speechThreshold: Float = DEFAULT_SPEECH_THRESHOLD,
        waitForSpeechMs: Long = MAX_CAPTURE_MS,
        onPeak: ((Int) -> Unit)? = null,
    ): kotlin.Result<Result> = withContext(Dispatchers.IO) {
        if (!hasRecordAudio()) {
            return@withContext kotlin.Result.failure(
                SecurityException("RECORD_AUDIO not granted"),
            )
        }
        outDir.mkdirs()
        val outFile = File(outDir, "wake-${System.currentTimeMillis()}.wav")
        val writer = PcmWavWriter(outFile, sampleRate = SAMPLE_RATE_HZ, channels = 1)
        val frameShort = ShortArray(FRAME_SAMPLES)

        val opened = openMicWithWarmup(writer, frameShort)
        if (opened == null) {
            writer.close()
            outFile.delete()
            return@withContext kotlin.Result.failure(
                IllegalStateException("silent_audio_after_handoff"),
            )
        }
        val (record, warmupFrames) = opened

        vad.reset()
        val frameFloat = FloatArray(FRAME_SAMPLES)
        val started = android.os.SystemClock.elapsedRealtime()
        var speechSeen = 0
        var silenceRun = 0
        var totalFrames = warmupFrames
        var latched = false

        try {
            while (true) {
                ensureActive()
                val n = record.read(frameShort, 0, FRAME_SAMPLES)
                check(n > 0) { "Microphone read failed" }
                if (onPeak != null) {
                    var peak = 0
                    for (i in 0 until n) peak = maxOf(peak, kotlin.math.abs(frameShort[i].toInt()))
                    onPeak(peak)
                }
                writer.writeFrame(frameShort, n)
                totalFrames++
                for (i in 0 until n) frameFloat[i] = frameShort[i] / 32768f
                if (n < FRAME_SAMPLES) {
                    for (i in n until FRAME_SAMPLES) frameFloat[i] = 0f
                }
                val prob = vad.processFrame(frameFloat)
                if (vad.isDegraded) {
                    return@withContext kotlin.Result.failure(
                        IllegalStateException("vad_degraded"),
                    )
                }
                val elapsed = android.os.SystemClock.elapsedRealtime() - started
                if (elapsed > MAX_CAPTURE_MS || (!latched && elapsed > waitForSpeechMs)) break
                if (prob >= speechThreshold) {
                    speechSeen++
                    silenceRun = 0
                    if (speechSeen >= MIN_SPEECH_FRAMES) latched = true
                } else if (latched) {
                    silenceRun++
                    if (silenceRun >= SILENCE_FRAMES_TO_END) break
                }
            }
            val durationMs = android.os.SystemClock.elapsedRealtime() - started
            Log.i(
                TAG,
                "capture done frames=$totalFrames speech=$speechSeen " +
                    "latched=$latched durMs=$durationMs file=${outFile.name}",
            )
            kotlin.Result.success(
                Result(
                    file = outFile,
                    durationMs = durationMs,
                    hadSpeech = latched,
                    totalFrames = totalFrames,
                    speechFrames = speechSeen,
                ),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.e(TAG, "capture failed", t)
            kotlin.Result.failure(t)
        } finally {
            runCatching { record.stop() }
            runCatching { record.release() }
            writer.close()
        }
    }

    /**
     * Open + start an [AudioRecord] and verify the first frames carry real
     * audio. Returns the running recorder plus the number of warm-up frames
     * already written to [writer], or null if every attempt came back
     * silent. Silent frames are not written; non-silent warm-up frames are
     * preserved so we don't lose the user's first phoneme.
     */
    @SuppressLint("MissingPermission")
    private fun openMicWithWarmup(
        writer: PcmWavWriter,
        scratch: ShortArray,
    ): Pair<AudioRecord, Int>? {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val bufBytes = maxOf(minBuf, FRAME_SAMPLES * 2 * 4)
        var attempt = 0
        while (attempt < MAX_WARMUP_ATTEMPTS) {
            attempt++
            val record = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufBytes,
            )
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                Log.w(TAG, "AudioRecord init failed attempt=$attempt")
                runCatching { record.release() }
                Thread.sleep(WARMUP_RETRY_DELAY_MS)
                continue
            }
            runCatching { record.startRecording() }
                .onFailure {
                    Log.w(TAG, "startRecording failed attempt=$attempt", it)
                    runCatching { record.release() }
                    Thread.sleep(WARMUP_RETRY_DELAY_MS)
                    return@onFailure
                }
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                runCatching { record.release() }
                Thread.sleep(WARMUP_RETRY_DELAY_MS)
                continue
            }
            var nonSilentSeen = false
            val warmupBuffer = ArrayList<ShortArray>(WARMUP_FRAMES_PER_ATTEMPT)
            for (i in 0 until WARMUP_FRAMES_PER_ATTEMPT) {
                val n = record.read(scratch, 0, FRAME_SAMPLES)
                if (n <= 0) break
                var peak = 0
                for (j in 0 until n) {
                    val v = if (scratch[j] >= 0) scratch[j].toInt() else -scratch[j].toInt()
                    if (v > peak) peak = v
                }
                if (peak >= SILENT_PEAK_THRESHOLD) {
                    nonSilentSeen = true
                }
                warmupBuffer += scratch.copyOf(n)
            }
            if (nonSilentSeen) {
                // Persist warm-up audio so the first phoneme isn't clipped.
                for (frame in warmupBuffer) writer.writeFrame(frame, frame.size)
                return record to warmupBuffer.size
            }
            Log.w(
                TAG,
                "warm-up silent attempt=$attempt frames=${warmupBuffer.size}; reopening",
            )
            runCatching { record.stop() }
            runCatching { record.release() }
            Thread.sleep(WARMUP_RETRY_DELAY_MS)
        }
        Log.e(TAG, "all $MAX_WARMUP_ATTEMPTS warm-up attempts returned silence")
        return null
    }

    private fun hasRecordAudio(): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    companion object {
        private const val TAG = "WakeWord:Capture"
        const val SAMPLE_RATE_HZ = SileroVad.SAMPLE_RATE_HZ
        const val FRAME_SAMPLES = SileroVad.FRAME_SAMPLES_16K
        const val FRAME_MS = (FRAME_SAMPLES * 1000) / SAMPLE_RATE_HZ // 32 ms

        // ~700 ms of silence with the speech latch armed = end of utterance.
        const val SILENCE_FRAMES_TO_END = 22
        // ~150 ms of speech before we trust the silence countdown.
        const val MIN_SPEECH_FRAMES = 5
        const val MAX_CAPTURE_MS = 10_000L
        const val DEFAULT_SPEECH_THRESHOLD = 0.5f

        // Below this peak the audio HAL is almost certainly handing us the
        // post-handoff "silent path" rather than real mic samples — even a
        // dead-quiet room registers > 8 on a normal MIC source.
        const val SILENT_PEAK_THRESHOLD = 8
        const val WARMUP_FRAMES_PER_ATTEMPT = 4
        const val MAX_WARMUP_ATTEMPTS = 3
        const val WARMUP_RETRY_DELAY_MS = 75L
    }
}
