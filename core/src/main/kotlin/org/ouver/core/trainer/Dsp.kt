package org.ouver.core.trainer

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Small filters and level helpers shared by the trainer's measures. Plain DSP written in-house
 * (the plan allows no signal library); the FFT lives in `signal/Fft.kt` and is reused, not copied.
 */
internal object Dsp {
    const val RATE = 16_000

    fun toDoubles(samples: ShortArray): DoubleArray = DoubleArray(samples.size) { samples[it] / 32768.0 }

    /** Root mean square of [x] over [from] until [from] + [length], clipped to the array. */
    fun rms(x: DoubleArray, from: Int, length: Int): Double {
        val a = from.coerceAtLeast(0)
        val b = (from + length).coerceAtMost(x.size)
        if (b <= a) return 0.0
        var sum = 0.0
        for (i in a until b) sum += x[i] * x[i]
        return sqrt(sum / (b - a))
    }

    /** Level in dB relative to full scale; silence reads as -120 dB rather than minus infinity. */
    fun db(rms: Double): Double = if (rms <= 1e-6) -120.0 else 20 * log10(rms)

    /** Two cascaded second-order Butterworth low-pass sections (RBJ cookbook), so 24 dB per octave. */
    fun lowPass(x: DoubleArray, cutoffHz: Double, rate: Int = RATE): DoubleArray =
        biquad(biquad(x, cutoffHz, rate, low = true), cutoffHz, rate, low = true)

    /** Two cascaded second-order Butterworth high-pass sections. */
    fun highPass(x: DoubleArray, cutoffHz: Double, rate: Int = RATE): DoubleArray =
        biquad(biquad(x, cutoffHz, rate, low = false), cutoffHz, rate, low = false)

    /** Halves the sample rate after a 3.4 kHz low-pass, so formant analysis sees 0 to 4 kHz only. */
    fun decimateByTwo(x: DoubleArray, rate: Int = RATE): DoubleArray {
        val filtered = lowPass(x, 3400.0, rate)
        return DoubleArray(filtered.size / 2) { filtered[it * 2] }
    }

    private fun biquad(x: DoubleArray, cutoffHz: Double, rate: Int, low: Boolean): DoubleArray {
        val w0 = 2 * PI * cutoffHz / rate
        val alpha = sin(w0) / (2 * 0.7071067811865476)
        val c = cos(w0)
        val b0: Double
        val b1: Double
        if (low) {
            b0 = (1 - c) / 2; b1 = 1 - c
        } else {
            b0 = (1 + c) / 2; b1 = -(1 + c)
        }
        val b2 = b0
        val a0 = 1 + alpha
        val a1 = -2 * c
        val a2 = 1 - alpha
        val out = DoubleArray(x.size)
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        for (i in x.indices) {
            val y = (b0 * x[i] + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2) / a0
            x2 = x1; x1 = x[i]; y2 = y1; y1 = y
            out[i] = y
        }
        return out
    }
}
