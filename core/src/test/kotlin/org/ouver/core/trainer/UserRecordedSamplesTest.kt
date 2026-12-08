package org.ouver.core.trainer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * M09e item 3: the user's own voice on a real phone (tests/fixtures/audio/trainer-user, recorded
 * with the debug recording mode, 2026-12-06): «ma» «na» «ba» «pa» «ta» «da» and «mala» «nada»,
 * 5 takes each. Each take goes through the trainer's own live path: [MicStart], then [TrainerMeter]
 * and [AttemptSegmenter] in 20 ms steps cut the attempt, then [AttemptAnalyzer] and [SoundDecider].
 *
 * Measured result (user's decision, 2026-12-06): «ma» 3 of 5, «pa» 5, «ta» 3, «ba» 3; «na» 0 of 5
 * stays open for a later milestone, as its hum lasts only 10-25 ms before the vowel.
 */
class UserRecordedSamplesTest {
    private val pt = SoundDecider(SoundInventory.PORTUGUESE)
    private val takes = TrainerFixtures.userTakes

    /** The attempt the trainer would cut from [samples], fed as live audio in 20 ms steps. */
    private fun live(samples: ShortArray, settle: Boolean = true): ShortArray? {
        val meter = TrainerMeter(null, STEP)
        val segmenter = AttemptSegmenter()
        val start = if (settle) MicStart() else MicStart(0)
        var i = 0
        while (i < samples.size) {
            val chunk = start.pass(samples.copyOfRange(i, minOf(i + STEP, samples.size)))
            i += STEP
            if (chunk == null) continue
            segmenter.feed(chunk, meter.feed(chunk).sounding)?.let { return it }
        }
        // The recording ended before the quiet that closes an attempt: feed that quiet as the take's
        // own last 20 ms of room noise, as a live microphone would go on giving. Exact zeros here
        // would pull the analyzer's floors to -120 dB, which no live attempt has.
        val tail = samples.copyOfRange(samples.size - STEP, samples.size)
        repeat(QUIET_STEPS) { segmenter.feed(tail, meter.feed(tail).sounding)?.let { a -> return a } }
        return null
    }

    private fun heard(t: TrainerFixtures.Take, settle: Boolean = true): String {
        val attempt = live(t.samples, settle) ?: return "(no attempt)"
        return pt.decide(t.target, "a", AttemptAnalyzer.analyze(attempt), null).consonant ?: "a"
    }

    private fun right(text: String, settle: Boolean = true): Int =
        takes.filter { it.role == "syllable" && it.text == text }.count { heard(it, settle) == it.target }

    @Test
    fun theNasalMIsHeardInMostTakes() = assertTrue("ma right ${right("ma")} of 5", right("ma") >= 3)

    @Test
    fun theStopsAreHeardAsBeforeOrBetter() {
        // Before M09e these scored ba 3, pa 3, ta 1, da 0 of 5 (the click took the attempt's start).
        assertTrue("ba ${right("ba")}", right("ba") >= 3)
        assertTrue("pa ${right("pa")}", right("pa") >= 4)
        assertTrue("ta ${right("ta")}", right("ta") >= 3)
    }

    /** Planted fault: without [MicStart] the click starts the attempt, and the stops fall back. */
    @Test
    fun theClickSpoilsTheStopsWithoutMicStart() {
        val with = right("pa") + right("ta")
        val without = right("pa", settle = false) + right("ta", settle = false)
        assertTrue("with $with, without $without", without < with)
    }

    @Test
    fun micStartDropsExactlyItsTimeAcrossChunks() {
        val start = MicStart(30) // 480 samples
        assertNull(start.pass(ShortArray(320)))
        val rest = start.pass(ShortArray(320) { it.toShort() })!!
        assertArrayEquals(ShortArray(160) { (it + 160).toShort() }, rest)
        assertEquals(320, start.pass(ShortArray(320))!!.size)
    }

    /** Diagnostic: the measures of each take, for finding a cause (`-i` shows them). */
    @Test
    fun printsTheMeasuredExtent() {
        for (t in takes) {
            val attempt = live(t.samples)
            val m = attempt?.let { AttemptAnalyzer.analyze(it) }
            val d = m?.let { pt.decide(t.target, "a", it, null) }
            println(
                "${t.file}: heard ${d?.consonant ?: "-"} onset ${m?.onset} murmur ${m?.murmurMs} release ${m?.releaseMs} " +
                    "voice ${m?.voicingStartMs} vowel ${m?.vowelStartMs} vot ${m?.votMs} hiss ${m?.hissMs} cut ${attempt?.size?.div(16)} ms of ${t.samples.size / 16}",
            )
        }
    }

    /** Diagnostic: frame dump of one take into core/build/take-dump.txt; set TAKE=user-ma-1.wav. */
    @Test
    fun dumpsFrames() {
        val name = System.getenv("TAKE") ?: return
        val t = takes.first { it.file == name }
        val attempt = live(t.samples) ?: t.samples
        val out = StringBuilder()
        for (f in FrameAnalyzer().analyze(attempt)) {
            out.append("%6.0f db %6.1f low %6.1f high %6.1f v %s ap %.2f hiss %.2f\n".format(f.timeMs, f.db, f.lowDb, f.highDb, if (f.voiced) "Y" else ".", f.aperiodicity, f.hissRatio))
        }
        File("build/take-dump.txt").writeText(out.toString())
    }

    private companion object {
        const val STEP = 320
        const val QUIET_STEPS = 25
    }
}
