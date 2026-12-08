package org.ouver.core.trainer

/**
 * Drops the first [ms] of audio after the microphone opens (M09e item 3). On the user's phone the
 * microphone gives about 140 ms of digital silence and then a click about 25 dB louder than speech
 * (38 of 40 recorded takes, 146-166 ms after the start). The silence pulled [TrainerMeter]'s noise
 * floor down to -120 dB, so room noise counted as sound and the attempt began at the click, and the
 * click then became the loudest point that [AttemptAnalyzer] measures the vowel against.
 * The trainer opens the microphone for each attempt, so each attempt gets a new [MicStart].
 */
class MicStart(ms: Int = SETTLE_MS) {
    private var left = ms * Dsp.RATE / 1000

    /** [chunk] without the part still inside the settling time; null while all of it is. */
    fun pass(chunk: ShortArray): ShortArray? {
        if (left <= 0) return chunk
        if (chunk.size <= left) {
            left -= chunk.size
            return null
        }
        val rest = chunk.copyOfRange(left, chunk.size)
        left = 0
        return rest
    }

    companion object {
        /** Longer than the measured click (it ends by 170 ms) with room for slower microphones. */
        const val SETTLE_MS = 300
    }
}
