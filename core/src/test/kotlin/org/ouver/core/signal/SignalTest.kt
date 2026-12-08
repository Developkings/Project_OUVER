package org.ouver.core.signal

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/**
 * FFT, MFCC and DTW against known values. The FFT and MFCC numbers come from numpy
 * (`tests/reference/mfcc_reference.py`); the DTW numbers are worked out by hand in the comments.
 */
class SignalTest {

    @Test
    fun fftMatchesNumpy() {
        val re = doubleArrayOf(1.0, 2.0, 3.0, 4.0, 0.0, -1.0, -2.0, -3.0)
        val im = DoubleArray(8)
        Fft.transform(re, im)
        assertArrayEquals(doubleArrayOf(4.0, -1.8284271247, 0.0, 3.8284271247, 0.0, 3.8284271247, 0.0, -1.8284271247), re, 1e-9)
        assertArrayEquals(doubleArrayOf(0.0, -12.0710678119, 0.0, -2.0710678119, 0.0, 2.0710678119, 0.0, 12.0710678119), im, 1e-9)
    }

    @Test
    fun fftOfImpulseIsFlatAndToneLandsInItsBin() {
        val re = DoubleArray(16).also { it[0] = 1.0 }
        val im = DoubleArray(16)
        Fft.transform(re, im)
        re.forEach { assertEquals(1.0, it, 1e-12) }
        im.forEach { assertEquals(0.0, it, 1e-12) }

        // A cosine at bin 5 of 64 puts all its power in bin 5.
        val tone = DoubleArray(64) { kotlin.math.cos(2 * PI * 5 * it / 64) }
        val power = Fft.powerSpectrum(tone, 64)
        assertEquals(5, power.indices.maxBy { power[it] })
        assertEquals(16.0, power[5], 1e-9) // |32|^2 / 64
    }

    @Test
    fun fftRefusesSizesThatAreNotPowersOfTwo() {
        try {
            Fft.transform(DoubleArray(6), DoubleArray(6))
            fail("size 6 accepted")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("power of two"))
        }
    }

    @Test
    fun melScaleAndFilterEdgesMatchReference() {
        assertEquals(1000.0, Mfcc.hzToMel(1000.0), 0.05)
        assertEquals(440.0, Mfcc.melToHz(Mfcc.hzToMel(440.0)), 1e-9)
        val fb = Mfcc.melFilterBank(26, 512, 16_000, 0.0, 8_000.0)
        val expectedPeaks = intArrayOf(2, 4, 7, 10, 13, 16, 20, 24, 29, 34, 40, 46, 53, 60, 68, 77, 87, 97, 109, 122, 136, 152, 169, 188, 209, 231)
        for (j in fb.indices) {
            assertEquals("peak of filter $j", expectedPeaks[j], fb[j].indices.maxBy { fb[j][it] })
            assertEquals(1.0, fb[j][expectedPeaks[j]], 1e-12)
        }
    }

    @Test
    fun dctOfConstantHasOnlyC0() {
        val c = Mfcc.dct(DoubleArray(26) { 2.0 }, 13)
        assertEquals(2.0 * kotlin.math.sqrt(26.0), c[0], 1e-9)
        for (k in 1 until 13) assertEquals(0.0, c[k], 1e-9)
    }

    @Test
    fun mfccMatchesNumpyReference() {
        val signal = DoubleArray(1200) { n ->
            0.5 * sin(2 * PI * 440 * n / 16_000) + 0.25 * sin(2 * PI * 1800 * n / 16_000)
        }
        val m = Mfcc().compute(signal)
        assertEquals(6, m.size)
        assertArrayEquals(
            doubleArrayOf(
                0.37080375157181583, 10.554176214557744, -22.119400674748828, 2.160225994812917, 12.842900570084593,
                -60.03300881663021, -106.12705087459175, -28.97856599409761, 52.55119516785337, 24.206857164601544,
                -9.505090973881067, 41.1032113219753, 71.03898085409973,
            ),
            m[0], 1e-6,
        )
        assertArrayEquals(
            doubleArrayOf(
                0.3709313967645785, 13.335758458610762, -22.69027863962142, 1.070100616975727, 15.503358398221586,
                -54.388603754516566, -101.9552959562865, -28.790422610120043, 50.83454982710105, 23.839047383085575,
                -7.345536753152473, 43.57465399802754, 71.64056862786529,
            ),
            m[5], 1e-6,
        )
    }

    @Test
    fun mfccFrameCountsAtTheEdges() {
        val mfcc = Mfcc()
        assertEquals(0, mfcc.frameCount(0))
        assertEquals(1, mfcc.frameCount(10))
        assertEquals(1, mfcc.frameCount(400))
        assertEquals(1, mfcc.frameCount(559))
        assertEquals(2, mfcc.frameCount(560))
        assertEquals(0, mfcc.compute(ShortArray(0)).size)
        // Silence stays finite thanks to the log floor.
        mfcc.compute(ShortArray(800)).forEach { f -> f.forEach { assertTrue(it.isFinite()) } }
    }

    @Test
    fun dtwKnownCosts() {
        fun seq(vararg v: Double) = Array(v.size) { doubleArrayOf(v[it]) }
        // A stretched copy warps onto the original at no cost.
        assertEquals(0.0, Dtw.cost(seq(1.0, 2.0, 3.0), seq(1.0, 2.0, 2.0, 3.0)), 1e-12)
        // [0, 0] against [1, 1, 1]: every cell costs 1 and the shortest path has 3 cells, so 3.
        assertEquals(3.0, Dtw.cost(seq(0.0, 0.0), seq(1.0, 1.0, 1.0)), 1e-12)
        // [1, 3, 4] against [1, 2, 4]: diagonal path 0 + 1 + 0 = 1.
        assertEquals(1.0, Dtw.cost(seq(1.0, 3.0, 4.0), seq(1.0, 2.0, 4.0)), 1e-12)
        assertEquals(1.0 / 6, Dtw.distance(seq(1.0, 3.0, 4.0), seq(1.0, 2.0, 4.0)), 1e-12)
        // Symmetric.
        val a = seq(0.0, 5.0, 2.0, 7.0)
        val b = seq(1.0, 1.0, 6.0)
        assertEquals(Dtw.cost(a, b), Dtw.cost(b, a), 1e-12)
        // Two-dimensional frames use Euclidean distance: (0,0) to (3,4) is 5.
        assertEquals(5.0, Dtw.cost(arrayOf(doubleArrayOf(0.0, 0.0)), arrayOf(doubleArrayOf(3.0, 4.0))), 1e-12)
    }

    @Test
    fun plantedWrongTemplateLoses() {
        val matcher = SoundMatcher()
        // Two takes of a falling-pitch "word" at different speeds and loudness, and one of a rising word.
        val takeA1 = sweep(1_200.0, 400.0, 0.50, 0.6)
        val takeA2 = sweep(1_200.0, 400.0, 0.62, 0.3)
        val wrong = sweep(400.0, 1_200.0, 0.55, 0.6)
        val templates = listOf(
            SoundMatcher.Template("wrong", matcher.features(wrong)),
            SoundMatcher.Template("falling", matcher.features(takeA2)),
        )
        val ranked = matcher.rank(matcher.features(takeA1), templates)
        assertEquals(listOf("falling", "wrong"), ranked.map { it.label })
        assertTrue("margin too small: $ranked", ranked[1].distance > ranked[0].distance * 1.2)
    }

    @Test
    fun silenceHasNoFeaturesAndMatchesNothing() {
        val matcher = SoundMatcher()
        assertEquals(0, matcher.features(ShortArray(8_000)).size)
        val one = SoundMatcher.Template("x", matcher.features(sweep(500.0, 900.0, 0.4, 0.5)))
        assertEquals(emptyList<SoundMatcher.Match>(), matcher.rank(matcher.features(ShortArray(8_000)), listOf(one)))
    }

    @Test
    fun featuresHaveTheirMeanRemovedSoLoudnessDropsOut() {
        // Cepstral mean normalisation: every coefficient averages to zero over the take, so a take at
        // 1/16 of the level (every log energy lower by ln 256 = 5.5) lands much nearer its loud copy.
        val matcher = SoundMatcher()
        val loud = matcher.features(sweep(1_200.0, 400.0, 0.5, 0.8))
        for (i in loud[0].indices) assertEquals("coefficient $i", 0.0, loud.sumOf { it[i] } / loud.size, 1e-9)
        val quiet = matcher.features(sweep(1_200.0, 400.0, 0.5, 0.05))
        // Measured: 2.3 with the mean removed, 4.0 without (quantisation noise of the quiet take remains).
        assertTrue(Dtw.distance(loud, quiet) < 3.0)
    }

    @Test
    fun voicedPartIsCutFromSilence() {
        val matcher = SoundMatcher()
        val word = sweep(1_200.0, 400.0, 0.5, 0.6)
        val padded = ShortArray(word.size + 16_000).also { word.copyInto(it, 8_000) }
        val plain = matcher.features(word).size
        val cut = matcher.features(padded).size
        assertTrue("padded $cut frames against $plain", kotlin.math.abs(cut - plain) <= 3)
    }

    /** A tone gliding from [fromHz] to [toHz] over [seconds], with 0.1 s of silence on each side. */
    private fun sweep(fromHz: Double, toHz: Double, seconds: Double, gain: Double): ShortArray {
        val rate = 16_000
        val n = (seconds * rate).toInt()
        val pad = rate / 10
        var phase = 0.0
        val out = ShortArray(n + 2 * pad)
        for (i in 0 until n) {
            val hz = fromHz + (toHz - fromHz) * i / n
            phase += 2 * PI * hz / rate
            val envelope = sin(PI * i / n)
            out[pad + i] = (gain * envelope * sin(phase) * 32_000).toInt().toShort()
        }
        return out
    }
}
