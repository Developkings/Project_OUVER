package org.ouver.core.trainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SibilantCalibrationTest {

    @Test
    fun theSplitSitsBetweenTheUsersOwnSAndSh() {
        val r = SibilantCalibrator.calibrate(listOf(6400.0, 6000.0, 6200.0), listOf(4400.0))
        val cal = (r as SibilantCalibrator.Result.Ok).calibration
        assertEquals(6200.0, cal.sPeakHz, 1e-9)
        assertEquals(4400.0, cal.shPeakHz, 1e-9)
        assertTrue(cal.boundaryHz in 4400.0..6200.0)
    }

    /** Done when 3: calibration with a missing sound is refused and names it. */
    @Test
    fun aMissingSoundIsRefusedByName() {
        assertEquals(SibilantCalibrator.Result.Missing(listOf("sh")), SibilantCalibrator.calibrate(listOf(6000.0), emptyList()))
        assertEquals(SibilantCalibrator.Result.Missing(listOf("s", "sh")), SibilantCalibrator.calibrate(emptyList(), emptyList()))
    }

    @Test
    fun soundsTooAlikeOrSwappedAreRefused() {
        assertEquals(SibilantCalibrator.Result.TooClose, SibilantCalibrator.calibrate(listOf(5000.0), listOf(4800.0)))
        assertEquals(SibilantCalibrator.Result.TooClose, SibilantCalibrator.calibrate(listOf(3000.0), listOf(5000.0)))
    }

    /**
     * The fixed 3.5 kHz boundary fails for Hazel and Susan, whose sh peaks at 4 to 5.4 kHz. With
     * each voice's own split, calibrated on "sea" and "she" only, every other take (sue, shoe, sip,
     * ship, held out) is checked, for every voice and in both languages, against the fixed boundary.
     *
     * Measured limits: rounded lips lower an s, and Hazel's "sue" (5.7 kHz) falls below her own
     * split (6.3 kHz, from "sea" 7.4 and "she" 5.4); George's "ship" has a burst before the hiss and
     * reads as a stop onset, whatever the split. Every other held-out take is right.
     */
    @Test
    fun eachVoicesOwnSplitTellsHeldOutTakesApart() {
        for (t in TrainerFixtures.takes.filter { it.role == "hiss" }) println("${t.file}: peak=${t.measures.hissPeakHz} onset=${t.measures.onset}")
        var right = 0
        var rightFixed = 0
        val swapped = mutableSetOf<String>()
        for (voice in TrainerFixtures.VOICES) {
            val peak = { word: String -> TrainerFixtures.takes.first { it.file == "$voice-hiss-$word.wav" }.measures.hissPeakHz!! }
            val r = SibilantCalibrator.calibrate(listOf(peak("sea")), listOf(peak("she")))
            assertTrue("$voice: $r", r is SibilantCalibrator.Result.Ok)
            val cal = (r as SibilantCalibrator.Result.Ok).calibration
            for (inventory in listOf(SoundInventory.ENGLISH, SoundInventory.PORTUGUESE)) {
                val decider = SoundDecider(inventory)
                for (t in TrainerFixtures.of(voice, "hiss").filter { it.text !in setOf("sea", "she") }) {
                    val got = decider.decide(t.target, "a", t.measures, null, cal).consonant
                    println("$voice ${inventory.language} ${t.text}: peak=${t.measures.hissPeakHz} split=${cal.boundaryHz} -> $got")
                    if (got in setOf("s", "sh") && got != t.target) swapped += "$voice ${t.text}"
                    if (got == t.target) right++
                    if (decider.decide(t.target, "a", t.measures, null).consonant == t.target) rightFixed++
                }
            }
        }
        println("own split $right of 32, fixed boundary $rightFixed of 32, swapped $swapped")
        assertEquals(setOf("hazel sue"), swapped)
        assertTrue("$right of 32 right", right >= 28)
        assertTrue("better than the fixed boundary ($rightFixed)", right > rightFixed)
    }

    @Test
    fun theLiveMeterUsesTheUsersSplit() {
        // A hiss with its peak between 3.5 kHz and a high voice's split reads sh only when calibrated.
        val take = Synth().fricativeSyllable(4500.0, voiced = false)
        fun kinds(meter: TrainerMeter) = (take.indices step 320)
            .map { meter.feed(take.copyOfRange(it, minOf(it + 320, take.size))).hissKind }.toSet() - HissKind.NONE
        assertEquals(setOf(HissKind.S_LIKE), kinds(TrainerMeter()))
        assertEquals(setOf(HissKind.SH_LIKE), kinds(TrainerMeter(sibilants = SibilantCalibration(6500.0, 4200.0))))
    }
}
