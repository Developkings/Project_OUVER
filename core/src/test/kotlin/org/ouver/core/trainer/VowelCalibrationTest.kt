package org.ouver.core.trainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VowelCalibrationTest {
    private val synth = Synth()
    private val targets = mapOf(
        "i" to (300.0 to 2300.0), "e" to (500.0 to 1900.0), "a" to (750.0 to 1250.0),
        "o" to (480.0 to 880.0), "u" to (320.0 to 900.0),
    )

    private fun measured(v: String, f0: Double) =
        targets.getValue(v).let { (f1, f2) -> AttemptAnalyzer.analyze(synth.vowelTake(f1, f2, f0)).vowel!! }

    /** Done when 3: too few vowels is refused, naming the missing ones. */
    @Test
    fun tooFewVowelsAreRefusedNamingTheMissingOnes() {
        val takes = mapOf("i" to listOf(VowelPoint(300.0, 2300.0)), "e" to listOf(VowelPoint(500.0, 1900.0)),
            "a" to listOf(VowelPoint(750.0, 1250.0)), "o" to emptyList())
        assertEquals(VowelCalibrator.Result.TooFew(listOf("o", "u")), VowelCalibrator.calibrate(TrainerLanguage.EN, takes))
        assertEquals(VowelCalibrator.Result.TooFew(SoundInventory.CALIBRATION_VOWELS), VowelCalibrator.calibrate(TrainerLanguage.PT, emptyMap()))
    }

    @Test
    fun vowelsThatSoundAlikeAreRefused() {
        val takes = targets.mapValues { (_, p) -> listOf(VowelPoint(p.first, p.second)) } + ("e" to listOf(VowelPoint(310.0, 2280.0)))
        assertEquals(VowelCalibrator.Result.TooClose("i", "e"), VowelCalibrator.calibrate(TrainerLanguage.EN, takes))
    }

    /** Done when 1: the five vowels after calibration, at a low and a high voice, in both languages. */
    @Test
    fun syntheticVowelsAreClassifiedAfterCalibration() {
        for (language in TrainerLanguage.entries) {
            for ((calF0, testF0) in listOf(115.0 to 125.0, 200.0 to 215.0)) {
                val takes = targets.keys.associateWith { listOf(measured(it, calF0)) }
                val result = VowelCalibrator.calibrate(language, takes)
                assertTrue("$result", result is VowelCalibrator.Result.Ok)
                val cal = (result as VowelCalibrator.Result.Ok).calibration
                for (v in targets.keys) assertEquals("$language $v at $testF0", v, cal.classify(measured(v, testF0)))
            }
        }
    }

    @Test
    fun theUserVowelSpaceGivesTheLivePosition() {
        val cal = VowelCalibration(TrainerLanguage.EN, targets.mapValues { (_, p) -> VowelPoint(p.first, p.second) })
        val (ix, iy) = cal.position(VowelPoint(300.0, 2300.0))
        assertEquals(0.0, ix, 0.01)
        assertEquals(0.0, iy, 0.05)
        assertEquals(1.0, cal.position(VowelPoint(750.0, 1250.0)).second, 0.01)
        assertEquals(1.0, cal.position(VowelPoint(320.0, 880.0)).first, 0.01)
        // Far from every vowel of this user: not one of their vowels.
        assertNull(cal.classify(VowelPoint(1200.0, 3500.0)))
    }
}
