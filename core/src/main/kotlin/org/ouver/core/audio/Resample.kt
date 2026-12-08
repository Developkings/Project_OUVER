package org.ouver.core.audio

import org.ouver.core.speech.AudioSource
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A PCM WAV of any rate, as a text-to-speech engine writes it (M09d model voice): 16-bit samples,
 * channels mixed to mono. [WavReader] stays strict for the speech format; this reader exists only to
 * bring another voice's file to 16 kHz with [Resample].
 */
class PcmWav(val rateHz: Int, val samples: ShortArray) {
    companion object {
        /** Reads [bytes]; throws [WavFormatException] for anything but 16-bit PCM. */
        fun read(bytes: ByteArray, maxSamples: Int = 60 * 48_000): PcmWav {
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            fun tag(): String = String(ByteArray(4).also { b.get(it) }, Charsets.US_ASCII)
            if (bytes.size < 12 || tag() != "RIFF") throw WavFormatException("Not a RIFF file")
            b.int
            if (tag() != "WAVE") throw WavFormatException("Not a WAVE file")
            var rate = 0
            var channels = 0
            while (b.remaining() >= 8) {
                val id = tag()
                val size = b.int.toLong() and 0xFFFFFFFFL
                when (id) {
                    "fmt " -> {
                        if (size < 16 || b.remaining() < size) throw WavFormatException("Format chunk too short")
                        val start = b.position()
                        val format = b.short.toInt()
                        channels = b.short.toInt()
                        rate = b.int
                        b.int
                        b.short
                        val bits = b.short.toInt()
                        if (format != 1 || bits != 16) throw WavFormatException("Not 16-bit PCM")
                        if (channels < 1 || rate !in 8_000..96_000) throw WavFormatException("Bad format")
                        b.position(start + size.toInt() + (size and 1).toInt())
                    }
                    "data" -> {
                        if (rate == 0) throw WavFormatException("Data before format")
                        // Some engines write the data size as 0 or too large while streaming: read what is there.
                        val bytesThere = minOf(size, b.remaining().toLong()).toInt()
                        val frames = minOf(bytesThere / (2 * channels), maxSamples)
                        val out = ShortArray(frames) {
                            var sum = 0
                            repeat(channels) { sum += b.short }
                            (sum / channels).toShort()
                        }
                        return PcmWav(rate, out)
                    }
                    else -> {
                        val skip = size + (size and 1)
                        if (skip > b.remaining()) throw WavFormatException("No data chunk")
                        b.position(b.position() + skip.toInt())
                    }
                }
            }
            throw WavFormatException("No data chunk")
        }
    }
}

/** Sample-rate conversion to the speech rate, with a low-pass so nothing above 8 kHz folds back. */
object Resample {
    /** Taps on each side of the windowed-sinc kernel: enough for speech, cheap for a few seconds. */
    private const val HALF_TAPS = 16

    fun to16k(samples: ShortArray, fromHz: Int): ShortArray = to(samples, fromHz, AudioSource.SAMPLE_RATE_HZ)

    fun to(samples: ShortArray, fromHz: Int, toHz: Int): ShortArray {
        require(fromHz > 0 && toHz > 0) { "bad rate" }
        if (fromHz == toHz || samples.isEmpty()) return samples.copyOf()
        val ratio = fromHz.toDouble() / toHz
        // The cutoff sits a little under the lower Nyquist frequency, as a share of the input rate.
        val cutoff = 0.95 * minOf(1.0, 1.0 / ratio) * 0.5
        val outSize = floor(samples.size / ratio).toInt()
        return ShortArray(outSize) { n ->
            val t = n * ratio
            val centre = floor(t).toInt()
            var sum = 0.0
            var norm = 0.0
            val reach = (HALF_TAPS * maxOf(1.0, ratio)).toInt()
            for (k in centre - reach + 1..centre + reach) {
                if (k < 0 || k >= samples.size) continue
                val x = t - k
                val w = kernel(x, cutoff, reach)
                sum += samples[k] * w
                norm += w
            }
            (if (norm == 0.0) 0.0 else sum / norm).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    /** A sinc low-pass at [cutoff] (cycles per input sample) under a Hann window [reach] samples wide. */
    private fun kernel(x: Double, cutoff: Double, reach: Int): Double {
        if (kotlin.math.abs(x) >= reach) return 0.0
        val sinc = if (x == 0.0) 2 * cutoff else sin(2 * PI * cutoff * x) / (PI * x)
        val window = 0.5 + 0.5 * cos(PI * x / reach)
        return sinc * window
    }
}
