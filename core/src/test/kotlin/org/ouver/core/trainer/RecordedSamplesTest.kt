package org.ouver.core.trainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The measures on recorded speech: Windows speech voices (see [TrainerFixtures]). Speech voices
 * are not people, and several of them say a sound differently from the textbook, so each test
 * states which takes carry the contrast it checks and why the others cannot.
 */
class RecordedSamplesTest {
    private val en = SoundDecider(SoundInventory.ENGLISH)
    private val pt = SoundDecider(SoundInventory.PORTUGUESE)
    private val stops = TrainerFixtures.takes.filter { it.role == "stop" }
    private val voicedIds = setOf("b", "d", "g")

    private fun line(t: TrainerFixtures.Take, d: Decision) = "${t.file}: ${t.measures.onset} vot=${t.measures.votMs} -> ${d.consonant}"

    @Test
    fun englishRulesHearVoicedStopsAsVoiced() {
        val heard = stops.filter { it.target in voicedIds && it.measures.onset == Onset.STOP }
        val report = heard.map { it to en.decide(it.target, "a", it.measures, null) }
        report.forEach { println(line(it.first, it.second)) }
        assertTrue("no voiced stop is heard as voiceless", report.none { (t, d) -> d.consonant != null && d.consonant != t.target })
        assertTrue("at least 18 of the voiced stops are measured", heard.size >= 18)
        assertTrue("at most one in the gap between the bands", report.count { it.second.consonant == null } <= 1)
    }

    /**
     * Only these takes carry a long lag. The OneCore voices say "pah" and "kah" with a short lag
     * (5 to 15 ms measured), George says "tah" with a short lag, and Zira's "pah" has no release
     * that can be measured, so those takes cannot show a voiceless stop.
     */
    @Test
    fun englishRulesHearAspiratedStopsAsVoiceless() {
        val longLag = listOf("zira-stop-tah", "zira-stop-kah", "hazel-stop-tah", "susan-stop-tah")
        val takes = stops.filter { t -> longLag.any { t.file.startsWith(it) } }
        assertEquals(8, takes.size)
        for (t in takes) {
            val d = en.decide(t.target, "a", t.measures, null)
            println(line(t, d))
            assertEquals(t.file, t.target, d.consonant)
            assertEquals(t.file, t.target, pt.decide(t.target, "a", t.measures, null).consonant)
        }
    }

    /** English has no voicing in the closure, so Portuguese rules never hear an English stop as voiced. */
    @Test
    fun portugueseRulesNeverHearEnglishStopsAsVoiced() {
        var measured = 0
        for (t in stops) {
            val d = pt.decide(t.target, "a", t.measures, null)
            if (d.consonant != null) measured++
            assertTrue("${line(t, d)} is voiced for Portuguese", d.consonant !in voicedIds)
        }
        assertTrue("$measured stops measured", measured >= 30)
        // The other direction of the check: English short-lag b d g read as p t k.
        val shortLag = stops.filter { it.target in voicedIds && it.measures.onset == Onset.STOP }
        assertTrue(shortLag.all { pt.decide(it.target, "a", it.measures, null).consonant in setOf("p", "t", "k") })
    }

    /**
     * Zira and George put sh below 3.5 kHz, as in the research. The OneCore female voices put their
     * sh at 4 to 5.4 kHz, above the fixed boundary; see [hissPeakOrderHoldsForEveryVoice].
     */
    @Test
    fun hissPeakTellsSFromShForTheLowerVoices() {
        var right = 0
        for (t in TrainerFixtures.takes.filter { it.role == "hiss" && it.voice in setOf("zira", "george") }) {
            for (d in listOf(en, pt)) {
                val got = d.decide(t.target, "a", t.measures, null).consonant
                println("${t.file}: peak=${t.measures.hissPeakHz} hiss=${t.measures.hissMs} -> $got")
                if (got == t.target) right++
                assertTrue("${t.file} swapped s and sh", got !in setOf("s", "sh") || got == t.target)
            }
        }
        assertTrue("$right of 24 right", right >= 20)
    }

    /** Within one voice and before the same vowel, the sh peak always lies below the s peak. */
    @Test
    fun hissPeakOrderHoldsForEveryVoice() {
        for (voice in TrainerFixtures.VOICES) {
            for ((s, sh) in listOf("sea" to "she", "sue" to "shoe", "sip" to "ship")) {
                val ps = TrainerFixtures.takes.first { it.file == "$voice-hiss-$s.wav" }.measures.hissPeakHz!!
                val psh = TrainerFixtures.takes.first { it.file == "$voice-hiss-$sh.wav" }.measures.hissPeakHz!!
                assertTrue("$voice $sh $psh against $s $ps", psh < ps)
            }
        }
    }

    /** Each voice calibrates on its medium-speed words and is checked on its fast words, held out. */
    @Test
    fun vowelsAreClassifiedAfterCalibration() {
        var unmeasured = 0
        for (language in TrainerLanguage.entries) {
            for (voice in TrainerFixtures.VOICES) {
                val held = TrainerFixtures.of(voice, "held")
                val takes = held.filter { it.file.endsWith("-medium.wav") }
                    .associate { it.target to listOfNotNull(it.measures.vowel) }
                val result = VowelCalibrator.calibrate(language, takes)
                assertTrue("$voice: $result", result is VowelCalibrator.Result.Ok)
                val calibration = (result as VowelCalibrator.Result.Ok).calibration
                for (t in held.filter { it.file.endsWith("-fast.wav") }) {
                    val point = t.measures.vowel
                    if (point == null) { unmeasured++; continue }
                    assertEquals("${t.file} $point", t.target, calibration.classify(point))
                }
            }
        }
        // George's fast "hard" is too short and breathy for a vowel to be measured, in both languages.
        assertTrue("$unmeasured unmeasured", unmeasured <= 2)
    }
}
