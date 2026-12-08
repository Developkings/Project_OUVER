package org.ouver.core.trainer

/**
 * Cuts one attempt out of live audio for [AttemptAnalyzer]. Feed it 16 kHz chunks together with
 * whether [TrainerMeter] heard a sound in each. An attempt ends after [quietMs] of quiet that
 * follows at least [minSoundMs] of sound, or once it is [maxMs] long. It starts [preRollMs] before
 * the sound, so a stop's closure is part of it: the analyzer finds the release as a rise from that
 * quiet. Between attempts only the pre-roll is kept, so no audio piles up.
 */
class AttemptSegmenter(
    preRollMs: Int = 300,
    quietMs: Int = 350,
    minSoundMs: Int = 120,
    maxMs: Int = 3_000,
) {
    private val preRoll = preRollMs * Dsp.RATE / 1000
    private val quietNeeded = quietMs * Dsp.RATE / 1000
    private val minSound = minSoundMs * Dsp.RATE / 1000
    private val max = maxMs * Dsp.RATE / 1000

    private var buf = ShortArray(preRoll + max + quietNeeded)
    private var size = 0

    /** Where the sound began in [buf], or -1 while waiting for one. */
    private var soundStart = -1
    private var soundSamples = 0
    private var quietSamples = 0

    /** Adds [chunk]; returns a finished attempt, or null while none is complete. */
    fun feed(chunk: ShortArray, sounding: Boolean): ShortArray? {
        append(chunk)
        if (sounding) {
            if (soundStart < 0) soundStart = size - chunk.size
            soundSamples += chunk.size
            quietSamples = 0
        } else if (soundStart >= 0) {
            quietSamples += chunk.size
        } else {
            keepLast(preRoll)
            return null
        }
        val ended = quietSamples >= quietNeeded
        if (!ended && size - soundStart < max) return null
        // A click or a cough shorter than a syllable is not an attempt.
        val attempt = if (soundSamples >= minSound) buf.copyOfRange(maxOf(0, soundStart - preRoll), size) else null
        reset()
        return attempt
    }

    /** Drops everything heard so far, as when the user leaves mid-attempt. */
    fun reset() {
        keepLast(preRoll)
        soundStart = -1
        soundSamples = 0
        quietSamples = 0
    }

    private fun append(chunk: ShortArray) {
        if (size + chunk.size > buf.size) buf = buf.copyOf(size + chunk.size + preRoll)
        chunk.copyInto(buf, size)
        size += chunk.size
    }

    private fun keepLast(n: Int) {
        if (size <= n) return
        buf.copyInto(buf, 0, size - n, size)
        size = n
    }
}
