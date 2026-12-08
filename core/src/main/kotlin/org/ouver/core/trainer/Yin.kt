package org.ouver.core.trainer

import kotlin.math.ceil
import kotlin.math.floor

/**
 * YIN pitch estimator (de Cheveigné and Kawahara 2002): difference function, cumulative mean
 * normalised difference, absolute threshold, parabolic interpolation. The value at the chosen lag
 * is the frame's aperiodicity: near 0 for a voice, near 1 for noise or silence. The trainer reads
 * "voice on" from it.
 */
class Yin(
    val rate: Int = Dsp.RATE,
    val minHz: Double = 70.0,
    val maxHz: Double = 500.0,
    val threshold: Double = 0.15,
) {
    init {
        require(minHz in 20.0..<maxHz) { "bad pitch range" }
    }

    val maxLag: Int = ceil(rate / minHz).toInt()
    val minLag: Int = floor(rate / maxHz).toInt().coerceAtLeast(2)

    /** Pitch in Hz and the aperiodicity at that pitch. */
    data class Estimate(val hz: Double, val aperiodicity: Double)

    /** Samples a frame of [window] needs from its start: the window plus the longest lag. */
    fun span(window: Int): Int = window + maxLag + 1

    /**
     * Estimates the pitch of x[start until start + window], comparing it with copies up to [maxLag]
     * later. Returns null when the array is too short for that.
     */
    fun estimate(x: DoubleArray, start: Int, window: Int): Estimate? {
        if (start < 0 || start + span(window) > x.size) return null
        val cmnd = DoubleArray(maxLag + 1)
        cmnd[0] = 1.0
        var running = 0.0
        for (tau in 1..maxLag) {
            var sum = 0.0
            for (j in start until start + window) {
                val d = x[j] - x[j + tau]
                sum += d * d
            }
            running += sum
            cmnd[tau] = if (running <= 1e-12) 1.0 else sum * tau / running
        }
        var tau = -1
        var t = minLag
        while (t <= maxLag) {
            if (cmnd[t] < threshold) {
                while (t + 1 <= maxLag && cmnd[t + 1] < cmnd[t]) t++
                tau = t
                break
            }
            t++
        }
        if (tau < 0) {
            tau = minLag
            for (k in minLag..maxLag) if (cmnd[k] < cmnd[tau]) tau = k
        }
        val refined = if (tau > minLag && tau < maxLag) {
            val a = cmnd[tau - 1]; val b = cmnd[tau]; val c = cmnd[tau + 1]
            val den = a - 2 * b + c
            if (den > 1e-12) tau + 0.5 * (a - c) / den else tau.toDouble()
        } else {
            tau.toDouble()
        }
        return Estimate(rate / refined, cmnd[tau].coerceIn(0.0, 1.0))
    }
}
