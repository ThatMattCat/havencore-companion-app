package ai.havencore.companion.audio

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

internal data class Waveform(val durationMs: Long, val peaks: FloatArray)

private class Peaks(private val samples: Long) {
    private val bins = IntArray(80)
    private var position = 0L

    fun add(buffer: ByteBuffer) {
        val pcm = buffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        while (pcm.hasRemaining()) {
            val index = (position++ * bins.size / samples).toInt().coerceAtMost(bins.lastIndex)
            bins[index] = maxOf(bins[index], abs(pcm.get().toInt()))
        }
    }

    fun normalized(): FloatArray {
        val maximum = bins.max().coerceAtLeast(1).toFloat()
        return FloatArray(bins.size) { bins[it] / maximum }
    }
}

/** HavenCore produces mono PCM16 WAV, including a complete header per streamed sentence. */
internal class SpeechWave(private val bytes: ByteArray) {
    private val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val offset: Int
    val size: Int
    val rate: Int

    init {
        fun tag(index: Int) = String(bytes, index, 4, Charsets.US_ASCII)
        require(tag(0) == "RIFF" && tag(8) == "WAVE")
        var index = 12
        var sampleRate = 0
        while (tag(index) != "data") {
            val length = buffer.getInt(index + 4)
            require(length in 0..bytes.size - index - 8)
            if (tag(index) == "fmt ") {
                require(length >= 16 && buffer.getShort(index + 8).toInt() == 1 &&
                    buffer.getShort(index + 10).toInt() == 1 && buffer.getShort(index + 22).toInt() == 16)
                sampleRate = buffer.getInt(index + 12)
            }
            index += 8 + length + (length and 1)
        }
        offset = index + 8
        size = buffer.getInt(index + 4)
        rate = sampleRate
        require(rate > 0 && size in 2..bytes.size - offset && size % 2 == 0)
    }

    fun waveform(): Waveform {
        val peaks = Peaks(size / 2L)
        peaks.add(ByteBuffer.wrap(bytes, offset, size))
        return Waveform(size * 500L / rate, peaks.normalized())
    }

    fun appendTo(output: RandomAccessFile) {
        if (output.length() == 0L) output.write(bytes, 0, offset)
        output.write(bytes, offset, size)
    }

    fun finish(output: RandomAccessFile) {
        val length = output.length().toInt()
        output.seek(4)
        output.writeInt(Integer.reverseBytes(length - 8))
        output.seek(offset - 4L)
        output.writeInt(Integer.reverseBytes(length - offset))
    }
}

/** Decode compressed previews off the UI thread. Unsupported decoders can still use
 * the player's ordinary time slider. Never estimate amplitudes from encoded bytes. */
internal suspend fun compressedWaveform(file: File): Waveform {
    val input = MediaExtractor()
    try {
        input.setDataSource(file.absolutePath)
        val track = (0 until input.trackCount).first {
            input.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        }
        input.selectTrack(track)
        val format = input.getTrackFormat(track)
        val duration = format.getLong(MediaFormat.KEY_DURATION)
        val samples = duration * format.getInteger(MediaFormat.KEY_SAMPLE_RATE) / 1_000_000 *
            format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        require(samples > 0 && duration in 1..600_000_000L)
        val peaks = Peaks(samples)
        val decoder = MediaCodec.createDecoderByType(requireNotNull(format.getString(MediaFormat.KEY_MIME)))
        try {
            decoder.configure(format, null, null, 0)
            decoder.start()
            val info = MediaCodec.BufferInfo()
            var end = false
            while (true) {
                currentCoroutineContext().ensureActive()
                val slot = if (end) -1 else decoder.dequeueInputBuffer(10_000)
                if (slot >= 0) {
                    val count = input.readSampleData(requireNotNull(decoder.getInputBuffer(slot)), 0)
                    end = count < 0
                    if (end) decoder.queueInputBuffer(slot, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    else {
                        decoder.queueInputBuffer(slot, 0, count, input.sampleTime, 0)
                        input.advance()
                    }
                }
                val out = decoder.dequeueOutputBuffer(info, 10_000)
                if (out >= 0) {
                    if (info.size > 0) peaks.add(requireNotNull(decoder.getOutputBuffer(out)))
                    decoder.releaseOutputBuffer(out, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            return Waveform(duration / 1000, peaks.normalized())
        } finally {
            decoder.release()
        }
    } finally {
        input.release()
    }
}
