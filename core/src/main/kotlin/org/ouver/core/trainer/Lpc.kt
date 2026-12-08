package org.ouver.core.trainer

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln

/**
 * Formants by linear prediction: autocorrelation, Levinson-Durbin, then the roots of the predictor
 * polynomial (Durand-Kerner iteration). Each root close to the unit circle is a resonance; its angle
 * gives the frequency and its distance from the circle the bandwidth.
 *
 * Works on audio decimated to 8 kHz (see [Dsp.decimateByTwo]) with order 10, the usual setting for
 * four or five formants below 4 kHz, which holds F1 and F2 of every vowel the trainer scores.
 */
object Lpc {

    data class Formant(val hz: Double, val bandwidthHz: Double)

    /** Autocorrelation of [x] at lags 0..[order]. */
    fun autocorrelation(x: DoubleArray, order: Int): DoubleArray = DoubleArray(order + 1) { lag ->
        var s = 0.0
        for (i in 0 until x.size - lag) s += x[i] * x[i + lag]
        s
    }

    /**
     * Levinson-Durbin recursion. Returns a[0..order] with a[0] = 1 for A(z) = 1 + a1 z^-1 + ... ,
     * or null for a silent frame or an unstable solution.
     */
    fun levinson(r: DoubleArray, order: Int): DoubleArray? {
        if (r[0] <= 1e-12) return null
        val a = DoubleArray(order + 1)
        a[0] = 1.0
        var err = r[0]
        for (i in 1..order) {
            var acc = r[i]
            for (j in 1 until i) acc += a[j] * r[i - j]
            val k = -acc / err
            if (k <= -1.0 || k >= 1.0) return null
            val prev = a.copyOf()
            for (j in 1 until i) a[j] = prev[j] + k * prev[i - j]
            a[i] = k
            err *= 1 - k * k
            if (err <= 0) return null
        }
        return a
    }

    /**
     * Roots of the monic polynomial z^n + c[1] z^(n-1) + ... + c[n] (c[0] is 1), as (re, im) pairs.
     * Durand-Kerner: every root estimate is moved by p(z) / prod(z - other roots) until it settles.
     */
    fun roots(c: DoubleArray, iterations: Int = 300): List<Pair<Double, Double>> {
        val n = c.size - 1
        if (n < 1) return emptyList()
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        // Standard start: powers of a complex number that is neither real nor on the unit circle.
        var pr = 1.0; var pi = 0.0
        for (k in 0 until n) {
            re[k] = pr; im[k] = pi
            val nr = pr * 0.4 - pi * 0.9
            pi = pr * 0.9 + pi * 0.4
            pr = nr
        }
        repeat(iterations) {
            var moved = 0.0
            for (k in 0 until n) {
                // p(z) by Horner.
                var vr = 1.0; var vi = 0.0
                for (j in 1..n) {
                    val t = vr * re[k] - vi * im[k] + c[j]
                    vi = vr * im[k] + vi * re[k]
                    vr = t
                }
                var dr = 1.0; var di = 0.0
                for (j in 0 until n) if (j != k) {
                    val xr = re[k] - re[j]; val xi = im[k] - im[j]
                    val t = dr * xr - di * xi
                    di = dr * xi + di * xr
                    dr = t
                }
                val den = dr * dr + di * di
                if (den < 1e-300) return@repeat
                val qr = (vr * dr + vi * di) / den
                val qi = (vi * dr - vr * di) / den
                re[k] -= qr; im[k] -= qi
                moved = maxOf(moved, hypot(qr, qi))
            }
            if (moved < 1e-12) return (0 until n).map { re[it] to im[it] }
        }
        return (0 until n).map { re[it] to im[it] }
    }

    /**
     * Formants of one frame sampled at [rate]: pre-emphasis, Hamming window, order-[order] LPC.
     * Resonances below 90 Hz, near the top of the band or wider than 500 Hz are dropped.
     */
    fun formants(frame: DoubleArray, rate: Int, order: Int = 10): List<Formant> {
        if (frame.size <= order + 1) return emptyList()
        val n = frame.size
        val x = DoubleArray(n)
        for (i in 0 until n) {
            val pre = frame[i] - if (i > 0) 0.96 * frame[i - 1] else 0.0
            x[i] = pre * (0.54 - 0.46 * cos(2 * PI * i / (n - 1)))
        }
        val r = autocorrelation(x, order)
        r[0] *= 1.0 + 1e-9 // tiny white-noise correction keeps the recursion stable on clean tones
        val a = levinson(r, order) ?: return emptyList()
        return roots(a)
            .filter { (_, i) -> i > 0 }
            .map { (re, im) ->
                val hz = atan2(im, re) * rate / (2 * PI)
                val bw = -ln(hypot(re, im)) * rate / PI
                Formant(hz, bw)
            }
            .filter { it.hz > 90 && it.hz < rate / 2.0 - 50 && it.bandwidthHz in 0.0..500.0 }
            .sortedBy { it.hz }
    }
}
