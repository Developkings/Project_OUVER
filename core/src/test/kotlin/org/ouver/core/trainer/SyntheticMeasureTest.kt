package org.ouver.core.trainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** The measures and decisions on synthetic speech, where the true values are known. */
class SyntheticMeasureTest {
    private val synth = Synth()
    private val en = SoundDecider(SoundInventory.ENGLISH)
    private val pt = SoundDecider(SoundInventory.PORTUGUESE)

    private fun measure(s: ShortArray) = AttemptAnalyzer.analyze(s).also { println(it) }

    @Test
    fun yinFindsThePitchOfATone() {
        val x = DoubleArray(4000) { sin(2 * PI * 150.0 * it / 16000) }
        val e = Yin().estimate(x, 0, 320)!!
        assertEquals(150.0, e.hz, 1.0)
        assertTrue(e.aperiodicity < 0.05)
        val noise = kotlin.random.Random(1).let { r -> DoubleArray(4000) { r.nextDouble(-1.0, 1.0) } }
        assertTrue(Yin().estimate(noise, 0, 320)!!.aperiodicity > 0.3)
    }

    /**
     * At a low pitch LPC finds the formants closely. At a high pitch F1 is pulled towards a
     * harmonic; vowel scoring copes with that through the user's own calibration (see
     * [VowelCalibrationTest]), so absolute accuracy is only checked here.
     */
    @Test
    fun lpcFindsTheFormantsOfSyntheticVowels() {
        for ((f1, f2) in listOf(313.0 to 2760.0, 781.0 to 1662.0, 335.0 to 862.0, 284.0 to 2161.0)) {
            val s = synth.vowelTake(f1, f2, 120.0)
            val p = measure(s).vowel
            assertNotNull(p)
            assertTrue("F1 $f1 measured ${p!!.f1}", abs(p.f1 - f1) / f1 < 0.15)
            assertTrue("F2 $f2 measured ${p.f2}", abs(p.f2 - f2) / f2 < 0.12)
        }
    }

    /**
     * M09c fix: a short vowel whose voice YIN misses for 10 ms in the middle (as in a low, rough
     * voice) is still one vowel. Before the fix it split into two runs under 60 ms and gave no vowel.
     * A gap longer than the YIN window still splits it.
     */
    @Test
    fun aVowelIsNotSplitByABriefMissOfTheVoice() {
        val x = DoubleArray(3200) + synth.vowel(781.0, 1662.0, 120.0, durMs = 110.0) + DoubleArray(3200)
        val s = ShortArray(x.size) { (x[it] * 32767).toInt().toShort() }
        val frames = FrameAnalyzer().analyze(s)
        val voiced = frames.indices.filter { frames[it].voiced }
        val mid = (voiced.first() + voiced.last()) / 2
        fun missing(gap: Int) = frames.mapIndexed { i, f -> if (i in mid until mid + gap) f.copy(voiced = false, pitchHz = null) else f }
        val bridged = AttemptAnalyzer.analyze(Dsp.toDoubles(s), missing(2)).vowel
        assertNotNull("10 ms miss", bridged)
        assertTrue("F1 ${bridged!!.f1}", abs(bridged.f1 - 781.0) / 781.0 < 0.15)
        assertNull("30 ms miss", AttemptAnalyzer.analyze(Dsp.toDoubles(s), missing(6)).vowel)
    }

    @Test
    fun voiceOnsetTimeIsMeasured() {
        for ((vot, pre) in listOf(60.0 to 0.0, 20.0 to 0.0, 5.0 to 0.0, 0.0 to 90.0)) {
            val m = measure(synth.stopSyllable(vot, pre))
            assertEquals(Onset.STOP, m.onset)
            val expected = if (pre > 0) -pre else vot
            assertTrue("VOT $expected measured ${m.votMs}", abs(m.votMs!! - expected) <= 12)
        }
    }

    @Test
    fun englishRulesTellVoicedFromVoicelessStops() {
        assertEquals("t", en.decide("d", "a", measure(synth.stopSyllable(70.0)), null).consonant)
        assertEquals("d", en.decide("d", "a", measure(synth.stopSyllable(5.0)), null).consonant)
        assertEquals("b", en.decide("p", "a", measure(synth.stopSyllable(0.0, 90.0)), null).consonant)
        assertEquals("p", en.decide("p", "a", measure(synth.stopSyllable(60.0)), null).consonant)
    }

    @Test
    fun portugueseRulesTellVoicedFromVoicelessStops() {
        assertEquals("b", pt.decide("p", "a", measure(synth.stopSyllable(0.0, 110.0)), null).consonant)
        assertEquals("d", pt.decide("d", "a", measure(synth.stopSyllable(0.0, 90.0)), null).consonant)
        assertEquals("p", pt.decide("p", "a", measure(synth.stopSyllable(20.0)), null).consonant)
        assertEquals("k", pt.decide("g", "a", measure(synth.stopSyllable(51.0)), null).consonant)
    }

    @Test
    fun aPortugueseShortLagPIsNotVoicedForEnglish() {
        val m = measure(synth.stopSyllable(20.0))
        val d = en.decide("b", "a", m, null)
        assertTrue("English heard ${d.consonant}", d.consonant != "b")
        assertNull("in the gap between the English bands", d.consonant)
        assertEquals("p", pt.decide("b", "a", m, null).consonant)
    }

    @Test
    fun anEnglishShortLagVoicedStopIsNotVoicedForPortuguese() {
        val m = measure(synth.stopSyllable(8.0))
        assertEquals("b", en.decide("b", "a", m, null).consonant)
        assertEquals("p", pt.decide("b", "a", m, null).consonant)
    }

    @Test
    fun hissPeakTellsSFromSh() {
        for (d in listOf(en, pt)) {
            assertEquals("s", d.decide("s", "a", measure(synth.fricativeSyllable(4500.0, false)), null).consonant)
            assertEquals("sh", d.decide("s", "a", measure(synth.fricativeSyllable(2800.0, false)), null).consonant)
            assertEquals("z", d.decide("s", "a", measure(synth.fricativeSyllable(4500.0, true)), null).consonant)
            assertEquals("zh", d.decide("sh", "a", measure(synth.fricativeSyllable(2800.0, true)), null).consonant)
        }
    }

    @Test
    fun nasalHumIsToldFromAStop() {
        assertEquals("m", en.decide("b", "a", measure(synth.nasalSyllable()), null).consonant)
        assertEquals("b", en.decide("m", "a", measure(synth.stopSyllable(5.0)), null).consonant)
        assertEquals("n", pt.decide("n", "a", measure(synth.nasalSyllable()), null).consonant)
    }

    @Test
    fun silenceIsNotHeard() {
        val m = measure(ShortArray(16000))
        assertTrue(!m.heard)
        assertTrue(!en.decide("b", "a", m, null).matched)
    }
}
