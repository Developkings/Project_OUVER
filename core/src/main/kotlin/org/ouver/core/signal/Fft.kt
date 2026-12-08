package org.ouver.core.signal

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Radix-2 fast Fourier transform. Written in-house: the plan allows no signal library. */
object Fft {

    /**
     * Transforms ([re], [im]) in place: X[k] = sum x[n] * e^(-2*pi*i*k*n/N).
     * The size must be a power of two and both arrays the same size.
     */
    fun transform(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        require(im.size == n) { "re and im differ in size" }
        require(n > 0 && n and (n - 1) == 0) { "size must be a power of two, was $n" }
        // Bit-reversal permutation, so the butterflies below can work in place.
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val angle = -2 * PI / len
            val wRe = cos(angle)
            val wIm = sin(angle)
            var start = 0
            while (start < n) {
                var curRe = 1.0
                var curIm = 0.0
                for (k in 0 until len / 2) {
                    val a = start + k
                    val b = a + len / 2
                    val tRe = re[b] * curRe - im[b] * curIm
                    val tIm = re[b] * curIm + im[b] * curRe
                    re[b] = re[a] - tRe
                    im[b] = im[a] - tIm
                    re[a] += tRe
                    im[a] += tIm
                    val nextRe = curRe * wRe - curIm * wIm
                    curIm = curRe * wIm + curIm * wRe
                    curRe = nextRe
                }
                start += len
            }
            len = len shl 1
        }
    }

    /**
     * Power spectrum of a real [frame], zero-padded (or cut) to [size]: |X[k]|^2 / size for k = 0..size/2.
     * The scaling by 1/size matches the common MFCC recipe (python_speech_features `powspec`).
     */
    fun powerSpectrum(frame: DoubleArray, size: Int): DoubleArray {
        val re = DoubleArray(size)
        val im = DoubleArray(size)
        frame.copyInto(re, endIndex = minOf(frame.size, size))
        transform(re, im)
        return DoubleArray(size / 2 + 1) { k -> (re[k] * re[k] + im[k] * im[k]) / size }
    }
}
