package org.ouver.recording

import kotlin.math.sqrt

/** Pure helpers behind the recording screen, kept here so they are tested on the JVM. */
object TakeLevels {

    /**
     * Loudness of [samples] in [count] equal slices, as shares of the loudest slice (0..1).
     * Used for the waveform bars of the last take; silence gives all zeros.
     */
    fun bars(samples: ShortArray, count: Int): FloatArray {
        require(count > 0) { "count must be positive" }
        val out = FloatArray(count)
        if (samples.isEmpty()) return out
        for (i in 0 until count) {
            val from = (i.toLong() * samples.size / count).toInt()
            val to = maxOf(from + 1, ((i + 1).toLong() * samples.size / count).toInt()).coerceAtMost(samples.size)
            var sum = 0.0
            for (j in from until to) sum += samples[j].toDouble() * samples[j]
            out[i] = sqrt(sum / (to - from)).toFloat()
        }
        val peak = out.max()
        if (peak > 0f) for (i in out.indices) out[i] /= peak
        return out
    }

    /** Milliseconds of [sampleCount] samples at 16 kHz. */
    fun durationMs(sampleCount: Int): Int = (sampleCount.toLong() * 1000 / 16_000).toInt()

    /**
     * How much of the full prompt type size a word of [length] characters gets, so long words and
     * phrases ("autocarro", "thank you") stay on one line. Words up to [fits] characters keep the full size.
     */
    fun promptShare(length: Int, fits: Int = PROMPT_FITS): Float =
        if (length <= fits) 1f else maxOf(MIN_PROMPT_SHARE, fits.toFloat() / length)

    const val PROMPT_FITS = 7
    const val MIN_PROMPT_SHARE = 0.4f
}
