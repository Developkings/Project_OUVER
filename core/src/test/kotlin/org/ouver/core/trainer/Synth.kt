package org.ouver.core.trainer

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Synthetic speech for the trainer tests: a pulse train through formant resonators (Klatt 1980
 * style) for vowels and voicing, filtered noise for releases, aspiration and hiss. Test content
 * only; deterministic from the seed.
 */
class Synth(seed: Int = 7) {
    private val rnd = Random(seed)
    private val rate = 16_000.0

    /** Klatt resonator applied in place. */
    private fun resonate(x: DoubleArray, f: Double, bw: Double): DoubleArray {
        val t = 1 / rate
        val c = -exp(-2 * PI * bw * t)
        val b = 2 * exp(-PI * bw * t) * cos(2 * PI * f * t)
        val a = 1 - b - c
        var y1 = 0.0; var y2 = 0.0
        return DoubleArray(x.size) { i -> val y = a * x[i] + b * y1 + c * y2; y2 = y1; y1 = y; y }
    }

    private fun normalize(x: DoubleArray, rmsTarget: Double): DoubleArray {
        val r = kotlin.math.sqrt(x.sumOf { it * it } / x.size.coerceAtLeast(1))
        return if (r <= 0) x else DoubleArray(x.size) { x[it] * rmsTarget / r }
    }

    private fun ms(v: Double) = (v * rate / 1000).roundToInt()

    /** Glottal source: one pulse per period, softened by a low resonance (spectral tilt). */
    private fun pulses(n: Int, f0: Double): DoubleArray {
        val x = DoubleArray(n)
        var next = 0.0
        while (next < n) { x[next.toInt()] = 1.0; next += rate / f0 }
        return resonate(x, 0.0, 100.0)
    }

    private fun noise(n: Int) = DoubleArray(n) { rnd.nextDouble(-1.0, 1.0) }

    private fun highPassish(x: DoubleArray): DoubleArray = DoubleArray(x.size) { i -> x[i] - if (i > 0) 0.95 * x[i - 1] else 0.0 }

    fun vowel(f1: Double, f2: Double, f0: Double, durMs: Double = 250.0, level: Double = 0.1): DoubleArray {
        val n = ms(durMs)
        var v = resonate(resonate(resonate(pulses(n, f0), f1, 80.0), f2, 100.0), maxOf(2900.0, f2 + 400), 150.0)
        // Radiation at the lips: +6 dB per octave, as in the Klatt model.
        v = normalize(highPassish(v), level)
        val ramp = ms(10.0)
        for (i in 0 until ramp) { v[i] *= i.toDouble() / ramp; v[n - 1 - i] *= i.toDouble() / ramp }
        return v
    }

    /** Voice bar: low, weak voicing as during a voiced closure. */
    private fun voiceBar(n: Int, f0: Double, level: Double) = normalize(resonate(pulses(n, f0), 180.0, 120.0), level)

    private fun hiss(n: Int, peakHz: Double, bw: Double, level: Double) =
        normalize(highPassish(resonate(resonate(noise(n), peakHz, bw), peakHz, bw)), level)

    /**
     * A stop plus vowel: 120 ms closure (with [prevoiceMs] of voice bar at its end), a 5 ms release,
     * aspiration until the voice starts [votMs] after the release, then the vowel.
     */
    fun stopSyllable(votMs: Double, prevoiceMs: Double = 0.0, f1: Double = 750.0, f2: Double = 1300.0, f0: Double = 120.0): ShortArray {
        val vowelLevel = 0.1
        val parts = ArrayList<DoubleArray>()
        parts += DoubleArray(ms(200.0))
        val closure = DoubleArray(ms(120.0))
        if (prevoiceMs > 0) voiceBar(ms(prevoiceMs), f0, vowelLevel * 0.06).copyInto(closure, closure.size - ms(prevoiceMs))
        parts += closure
        val burst = hiss(ms(5.0), 3000.0, 3000.0, vowelLevel * 0.5)
        if (prevoiceMs > 0) {
            val vb = voiceBar(burst.size, f0, vowelLevel * 0.06)
            for (i in burst.indices) burst[i] += vb[i]
        }
        parts += burst
        if (votMs > 5) parts += hiss(ms(votMs - 5), 1800.0, 2500.0, vowelLevel * 0.15)
        parts += vowel(f1, f2, f0, level = vowelLevel)
        parts += DoubleArray(ms(150.0))
        return finish(parts)
    }

    fun fricativeSyllable(peakHz: Double, voiced: Boolean, f1: Double = 750.0, f2: Double = 1300.0, f0: Double = 120.0): ShortArray {
        val parts = ArrayList<DoubleArray>()
        parts += DoubleArray(ms(250.0))
        val fr = hiss(ms(160.0), peakHz, 900.0, 0.04)
        val ramp = ms(20.0)
        for (i in 0 until ramp) fr[i] *= i.toDouble() / ramp
        if (voiced) { val vb = voiceBar(fr.size, f0, 0.03); for (i in fr.indices) fr[i] += vb[i] }
        parts += fr
        parts += vowel(f1, f2, f0)
        parts += DoubleArray(ms(150.0))
        return finish(parts)
    }

    fun nasalSyllable(f1: Double = 750.0, f2: Double = 1300.0, f0: Double = 120.0): ShortArray {
        val parts = ArrayList<DoubleArray>()
        parts += DoubleArray(ms(250.0))
        parts += normalize(resonate(resonate(pulses(ms(90.0), f0), 250.0, 80.0), 1100.0, 300.0), 0.05)
        parts += vowel(f1, f2, f0)
        parts += DoubleArray(ms(150.0))
        return finish(parts)
    }

    fun vowelTake(f1: Double, f2: Double, f0: Double): ShortArray =
        finish(listOf(DoubleArray(ms(200.0)), vowel(f1, f2, f0, 350.0), DoubleArray(ms(200.0))))

    fun silence(durMs: Double) = DoubleArray(ms(durMs))

    /** A take made of the given parts, with the same quiet room as the others. */
    fun join(vararg parts: DoubleArray): ShortArray = finish(parts.toList())

    /** Joins the parts and adds a quiet room (about -70 dBFS). */
    private fun finish(parts: List<DoubleArray>): ShortArray {
        val all = parts.flatMap { it.asIterable() }
        return ShortArray(all.size) { i ->
            val v = all[i] + rnd.nextDouble(-1.0, 1.0) * 0.0005
            (v * 32767).roundToInt().coerceIn(-32768, 32767).toShort()
        }
    }
}
