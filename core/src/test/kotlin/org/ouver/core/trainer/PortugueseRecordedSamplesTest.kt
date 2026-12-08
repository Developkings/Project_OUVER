package org.ouver.core.trainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The measures on recorded European Portuguese (M09c): Piper with the pt_PT "tugão" voice, a
 * test-only tool (see [TrainerFixtures]). One synthetic voice; real speakers are checked in T1.
 *
 * The tests assert only results that are correct. What the voice cannot show is printed by
 * [printsTheMeasuredExtent] and explained, with the frame measurements, in the M09c handout:
 * at normal speed its word-initial s is 0-45 ms long and its middle s is part voiced or not a hiss;
 * its o alone ("pô") and some low-pitched a are too irregular for the voice detector; its b d g
 * have no voicing before the release. Review round 2 added slow one-syllable s, o in words and
 * "uma bá" carriers (roles s1, o, carrier). The rules are not tuned to it.
 */
class PortugueseRecordedSamplesTest {
    private val pt = SoundDecider(SoundInventory.PORTUGUESE)
    private val takes = TrainerFixtures.ptTakes
    private val calibrationTakes = setOf("tugao-hiss-sa-medium.wav", "tugao-hiss-chi-medium.wav")

    private fun take(file: String) = takes.first { it.file == file }

    /** Calibrated on "sassá" and "xixi" at medium speed, as the app does with one s and one sh. */
    private val sibilants: SibilantCalibration by lazy {
        val r = SibilantCalibrator.calibrate(
            listOf(take("tugao-hiss-sa-medium.wav").measures.hissPeakHz!!),
            listOf(take("tugao-hiss-chi-medium.wav").measures.hissPeakHz!!),
        )
        (r as SibilantCalibrator.Result.Ok).calibration
    }

    /**
     * Review round 2: the five vowels calibrated on i e a u from the held takes at medium speed and
     * on o from "bolo" said slowly; Piper gives a measurable o only inside a word.
     */
    private val vowels: VowelCalibration by lazy {
        val medium = takes.filter { it.role == "held" && it.file.endsWith("-medium.wav") && it.target != "o" }
        val points = medium.associate { it.target to listOf(it.measures.vowel!!) } + ("o" to listOf(take("tugao-o-bolo-slow.wav").measures.vowel!!))
        (VowelCalibrator.calibrate(TrainerLanguage.PT, points) as VowelCalibrator.Result.Ok).calibration
    }

    private fun heard(t: TrainerFixtures.Take) = pt.decide(t.target, "a", t.measures, null, sibilants).consonant

    /** Medium "chachá" is left out: its final a gives no measurable vowel (see the class comment). */
    @Test
    fun everyHeldOutShWithAVowelIsCredited() {
        val sh = takes.filter { it.role == "hiss" && it.target == "sh" && it.file !in calibrationTakes && it.measures.vowel != null }
        assertEquals(4, sh.size)
        for (t in sh) assertEquals(t.file, "sh", heard(t))
    }

    @Test
    fun sAndShAreNeverHeardAsEachOther() {
        for (t in takes.filter { it.role == "hiss" }) {
            val other = if (t.target == "s") "sh" else "s"
            assertTrue("${t.file} heard as $other", heard(t) != other)
        }
    }

    /** Review round 2: one-syllable s, said slowly ("sá", "si", "su", "ssá", "sssá"), is credited. */
    @Test
    fun oneSyllableSlowSIsCredited() {
        val s = takes.filter { it.role == "s1" }
        assertEquals(10, s.size)
        for (t in s) assertEquals(t.file, "s", heard(t))
    }

    /**
     * Review round 2: after calibration the held-out vowels are classified correctly. Of the seven
     * held-out o takes, the five listed here are; "ovo" (slow) and "avô" (slower) read as u, which
     * [printsTheMeasuredExtent] reports.
     */
    @Test
    fun vowelsAreClassifiedAfterCalibration() {
        for (v in listOf("i", "e", "a", "u")) assertEquals(v, v, vowels.classify(take("tugao-held-$v-fast.wav").measures.vowel!!))
        for (f in listOf("o-alone-slow", "o-alone-slower", "avo-slow", "bolo-slower", "ovo-slower")) {
            assertEquals(f, "o", vowels.classify(take("tugao-o-$f.wav").measures.vowel!!))
        }
    }

    /** Where the voice gives a measurable vowel, it lies where research §10 puts it. */
    @Test
    fun measuredVowelsLieWhereTheResearchPutsThem() {
        val points = takes.filter { it.role == "held" }.groupBy { it.target }.mapValues { (_, ts) -> ts.mapNotNull { it.measures.vowel } }
        val i = points.getValue("i"); val e = points.getValue("e"); val u = points.getValue("u"); val a = points.getValue("a")
        for ((name, p) in listOf("i" to i, "e" to e, "u" to u, "a" to a)) assertEquals(name, 2, p.size)
        assertTrue(i.minOf { it.f2 } > e.maxOf { it.f2 })
        assertTrue(e.minOf { it.f2 } > u.maxOf { it.f2 })
        assertTrue(a.minOf { it.f1 } > (i + e + u).maxOf { it.f1 })
    }

    /** M09c fix: the a of "vá" at medium speed is one vowel, no longer split by a 10 ms voice miss. */
    @Test
    fun theMediumAIsMeasured() {
        val a = take("tugao-held-a-medium.wav").measures.vowel
        assertNotNull(a)
        assertTrue("F1 ${a!!.f1}", a.f1 > 550)
    }

    /** Voiceless targets: where the lag is measured, the stop is heard as itself. */
    @Test
    fun voicelessStopsAreHeardAsThemselves() {
        val measured = takes.filter { it.role == "stop" && it.target in setOf("p", "t", "k") && it.measures.votMs != null }
        assertTrue(measured.isNotEmpty())
        for (t in measured) assertEquals(t.file, t.target, pt.decide(t.target, "a", t.measures, null).consonant)
    }

    /** No assertions: prints what the voice gives, for the handout's measured extent. */
    @Test
    fun printsTheMeasuredExtent() {
        for (t in takes) with(t.measures) {
            val got = when (t.role) {
                "hiss", "s1" -> heard(t)
                "stop", "carrier" -> pt.decide(t.target, "a", this, null).consonant
                else -> "-"
            }
            println("${t.file}: target=${t.target} heard=$got onset=$onset vot=$votMs peak=$hissPeakHz hiss=$hissMs voicedShare=$hissVoicedShare vowel=$vowel")
        }
        val held = takes.filter { it.role == "held" && it.file.endsWith("-medium.wav") }
        println("five-vowel calibration on the held takes: " + VowelCalibrator.calibrate(TrainerLanguage.PT, held.associate { it.target to listOfNotNull(it.measures.vowel) }))
        for (t in takes.filter { it.role == "held" && it.file.endsWith("-fast.wav") || it.role == "o" }) {
            println("vowel ${t.file}: target=${t.target} classified=${t.measures.vowel?.let { vowels.classify(it) }}")
        }
        val s = takes.filter { it.role == "hiss" && it.target == "s" && it.file !in calibrationTakes }
        println("s in two-syllable takes credited: ${s.count { heard(it) == "s" }} of ${s.size}")
        val bdg = takes.filter { it.role == "stop" && it.target in setOf("b", "d", "g") }
        println("b d g heard as: " + bdg.joinToString { "${it.target}->${pt.decide(it.target, "a", it.measures, null).consonant}" })
        val o = takes.filter { it.role == "o" && it.target == "o" && it.file != "tugao-o-bolo-slow.wav" }
        println("held-out o classified as o: ${o.count { t -> t.measures.vowel?.let { vowels.classify(it) } == "o" }} of ${o.size}")
        val carriers = takes.filter { it.role == "carrier" }
        println("\"uma bá/dá/gá\" onsets: " + carriers.joinToString { "${it.file}=${it.measures.onset}" })
    }
}
