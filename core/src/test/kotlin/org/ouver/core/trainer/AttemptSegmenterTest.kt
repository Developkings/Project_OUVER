package org.ouver.core.trainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AttemptSegmenterTest {

    /** Feeds [audio] in 20 ms chunks through a meter and a segmenter, as the practice screen does. */
    private fun attempts(audio: ShortArray): List<ShortArray> {
        val meter = TrainerMeter()
        val seg = AttemptSegmenter()
        val out = ArrayList<ShortArray>()
        for (i in audio.indices step 320) {
            val chunk = audio.copyOfRange(i, minOf(i + 320, audio.size))
            seg.feed(chunk, meter.feed(chunk).sounding)?.let { out += it }
        }
        return out
    }

    /**
     * Each recorded take, said live between stretches of a quiet room, gives exactly one attempt,
     * and that attempt measures as the whole take does: same onset, same decision.
     */
    @Test
    fun eachTakeSaidLiveGivesOneAttemptThatMeasuresTheSame() {
        var same = 0
        val takes = TrainerFixtures.takes.filter { it.role == "stop" || it.role == "hiss" }
        val decider = SoundDecider(SoundInventory.ENGLISH)
        for (t in takes) {
            // The room is the take's own quietest 40 ms, repeated: a quieter room would make the
            // take's lead-in stand out as hiss, which no live room does.
            val take = t.samples
            val x = Dsp.toDoubles(take)
            val quiet = (0..take.size - 640 step 160).minBy { Dsp.rms(x, it, 640) }
            val room = ShortArray(800 * 16) { take[quiet + it % 640] }
            val got = attempts(room + take + room)
            assertEquals(t.file, 1, got.size)
            val m = AttemptAnalyzer.analyze(got[0])
            if (m.onset == t.measures.onset &&
                decider.decide(t.target, "a", m, null).consonant == decider.decide(t.target, "a", t.measures, null).consonant
            ) same++ else println("${t.file}: whole ${t.measures.onset} ${t.measures.votMs}, cut ${m.onset} ${m.votMs}")
        }
        println("$same of ${takes.size} measure the same when cut live")
        assertEquals(takes.size, same)
    }

    @Test
    fun aClickIsNotAnAttemptAndSilenceKeepsNoAudio() {
        val seg = AttemptSegmenter()
        val chunk = ShortArray(320)
        // 40 ms of sound, then quiet: too short for a syllable.
        assertNull(seg.feed(chunk, true))
        assertNull(seg.feed(chunk, true))
        repeat(30) { assertNull(seg.feed(chunk, false)) }
        // A long sound is cut at the longest attempt (3 s plus the pre-roll at most).
        var cut: ShortArray? = null
        repeat(200) { cut = cut ?: seg.feed(chunk, true) }
        assertTrue(cut != null && cut!!.size <= (3_000 + 300 + 20) * 16)
    }

    @Test
    fun leavingMidAttemptDropsIt() {
        val seg = AttemptSegmenter()
        val chunk = ShortArray(320) { 1000 }
        repeat(20) { seg.feed(chunk, true) }
        seg.reset()
        repeat(30) { assertNull(seg.feed(chunk, false)) }
    }
}
