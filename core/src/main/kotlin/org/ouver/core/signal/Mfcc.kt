package org.ouver.core.signal

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Mel-frequency cepstral coefficients, the standard recipe (as in python_speech_features):
 * pre-emphasis, 25 ms Hamming frames every 10 ms, power spectrum, triangular mel filters,
 * log, DCT-II (orthonormal), sinusoidal lifter, and c0 replaced by the log frame energy.
 *
 * The reference values in the tests come from an independent numpy version of the same recipe
 * (`tests/reference/mfcc_reference.py`).
 */
class Mfcc(
    val sampleRate: Int = 16_000,
    val frameLength: Int = 400,
    val frameStep: Int = 160,
    val fftSize: Int = 512,
    val filterCount: Int = 26,
    val coefficientCount: Int = 13,
    val lowHz: Double = 0.0,
    val highHz: Double = sampleRate / 2.0,
    val preEmphasis: Double = 0.97,
    val lifter: Int = 22,
) {
    init {
        require(frameLength in 1..fftSize) { "frameLength must be 1..fftSize" }
        require(frameStep > 0) { "frameStep must be positive" }
        require(coefficientCount in 1..filterCount) { "coefficientCount must be 1..filterCount" }
        require(highHz <= sampleRate / 2.0 && lowHz in 0.0..<highHz) { "bad frequency range" }
    }

    private val window = DoubleArray(frameLength) { n ->
        if (frameLength == 1) 1.0 else 0.54 - 0.46 * cos(2 * PI * n / (frameLength - 1))
    }
    private val filters: Array<DoubleArray> = melFilterBank(filterCount, fftSize, sampleRate, lowHz, highHz)
    private val lifts = DoubleArray(coefficientCount) { n ->
        if (lifter > 0) 1 + lifter / 2.0 * sin(PI * n / lifter) else 1.0
    }

    /**
     * Number of frames for [sampleCount] samples: frames start every [frameStep] samples while a whole
     * frame fits; a signal shorter than one frame gives one zero-padded frame; an empty one gives none.
     */
    fun frameCount(sampleCount: Int): Int = when {
        sampleCount <= 0 -> 0
        sampleCount <= frameLength -> 1
        else -> 1 + (sampleCount - frameLength) / frameStep
    }

    /** MFCCs of 16-bit PCM [samples], one array of [coefficientCount] values per frame. */
    fun compute(samples: ShortArray): Array<DoubleArray> =
        compute(DoubleArray(samples.size) { samples[it] / 32768.0 })

    /** MFCCs of [signal] scaled to -1..1, one array of [coefficientCount] values per frame. */
    fun compute(signal: DoubleArray): Array<DoubleArray> {
        val count = frameCount(signal.size)
        if (count == 0) return emptyArray()
        val emphasised = DoubleArray(signal.size) { i ->
            if (i == 0) signal[0] else signal[i] - preEmphasis * signal[i - 1]
        }
        val frame = DoubleArray(frameLength)
        val energies = DoubleArray(filterCount)
        return Array(count) { f ->
            val start = f * frameStep
            for (n in 0 until frameLength) {
                val i = start + n
                frame[n] = if (i < emphasised.size) emphasised[i] * window[n] else 0.0
            }
            val power = Fft.powerSpectrum(frame, fftSize)
            val frameEnergy = power.sum()
            for (m in 0 until filterCount) {
                var e = 0.0
                val w = filters[m]
                for (k in power.indices) e += w[k] * power[k]
                energies[m] = ln(max(e, FLOOR))
            }
            val c = dct(energies, coefficientCount)
            for (n in c.indices) c[n] *= lifts[n]
            c[0] = ln(max(frameEnergy, FLOOR))
            c
        }
    }

    companion object {
        /** Floor before the log, so silence gives a finite value. */
        const val FLOOR = 1e-10

        fun hzToMel(hz: Double): Double = 2595 * log10(1 + hz / 700)
        fun melToHz(mel: Double): Double = 700 * (10.0.pow(mel / 2595) - 1)

        /**
         * Triangular filters spaced evenly on the mel scale, over the bins of an [fftSize]-point spectrum.
         * Bin edges are floor((fftSize + 1) * hz / sampleRate), as in python_speech_features.
         */
        fun melFilterBank(count: Int, fftSize: Int, sampleRate: Int, lowHz: Double, highHz: Double): Array<DoubleArray> {
            val lowMel = hzToMel(lowHz)
            val highMel = hzToMel(highHz)
            val bins = IntArray(count + 2) { i ->
                val mel = lowMel + (highMel - lowMel) * i / (count + 1)
                floor((fftSize + 1) * melToHz(mel) / sampleRate).toInt()
            }
            return Array(count) { j ->
                val row = DoubleArray(fftSize / 2 + 1)
                for (k in bins[j] until bins[j + 1]) row[k] = (k - bins[j]).toDouble() / (bins[j + 1] - bins[j])
                for (k in bins[j + 1] until bins[j + 2]) row[k] = (bins[j + 2] - k).toDouble() / (bins[j + 2] - bins[j + 1])
                row
            }
        }

        /** The first [count] coefficients of the orthonormal DCT-II of [x]. */
        fun dct(x: DoubleArray, count: Int): DoubleArray {
            val n = x.size
            return DoubleArray(count) { k ->
                var sum = 0.0
                for (i in 0 until n) sum += x[i] * cos(PI * k * (2 * i + 1) / (2.0 * n))
                sum * if (k == 0) sqrt(1.0 / n) else sqrt(2.0 / n)
            }
        }
    }
}
