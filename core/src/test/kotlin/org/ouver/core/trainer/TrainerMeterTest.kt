package org.ouver.core.trainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainerMeterTest {
    private val synth = Synth()

    /** Feeds [s] in 20 ms chunks, as the microphone does, and returns every reading. */
    private fun readings(meter: TrainerMeter, s: ShortArray) = s.toList().chunked(320).map { meter.feed(it.toShortArray()) }

    @Test
    fun voiceAndHissShowWhileSounding() {
        val meter = TrainerMeter()
        val vowel = readings(meter, synth.vowelTake(750.0, 1250.0, 150.0))
        assertTrue(vowel.any { it.voiceOn && it.pitchHz != null && it.lengthMs > 100 })
        meter.reset()
        val hiss = readings(meter, synth.fricativeSyllable(5000.0, false))
        assertTrue(hiss.any { it.hissKind == HissKind.S_LIKE && !it.voiceOn })
        meter.reset()
        assertTrue(readings(meter, synth.fricativeSyllable(2800.0, false)).any { it.hissKind == HissKind.SH_LIKE })
    }

    @Test
    fun silenceShowsNothing() {
        val r = readings(TrainerMeter(), ShortArray(16000)).last()
        assertFalse(r.sounding)
        assertFalse(r.voiceOn)
        assertEquals(0.0, r.lengthMs, 0.0)
        assertNull(r.vowel)
    }

    @Test
    fun theVowelIsPlacedWhenCalibrated() {
        val cal = VowelCalibration(TrainerLanguage.EN, mapOf(
            "i" to VowelPoint(300.0, 2300.0), "e" to VowelPoint(500.0, 1900.0), "a" to VowelPoint(750.0, 1250.0),
            "o" to VowelPoint(480.0, 880.0), "u" to VowelPoint(320.0, 900.0),
        ))
        val r = readings(TrainerMeter(cal), synth.vowelTake(750.0, 1250.0, 120.0))
        assertTrue(r.any { it.vowelGuess == "a" && it.vowel!!.second > 0.7 })
    }

    @Test
    fun vibrationCuesFollowTheVoiceAndTheResult() {
        val off = MeterReading(false, null, 0.0, HissKind.NONE, -60.0, false, null, null, 0.0)
        val on = off.copy(voiceOn = true)
        assertEquals(Cue.VOICE_ON, VibrationCues.live(off, on))
        assertNull(VibrationCues.live(on, on))
        val matched = Decision("d", "a", "d", "a", true, false, true)
        assertEquals(Cue.REACHED, VibrationCues.result(matched))
        assertEquals(Cue.DISCOVERY, VibrationCues.result(matched.copy(consonant = "t")))
        assertNull(VibrationCues.result(matched.copy(consonant = null)))
    }
}
