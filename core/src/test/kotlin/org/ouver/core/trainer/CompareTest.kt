package org.ouver.core.trainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** M09d Done when 1 and 2: comparison strips are pitch-independent, aligned, and mark the right stretch. */
class CompareTest {
    private val frames = FrameAnalyzer()

    private fun strip(s: ShortArray): TakeStrip {
        val f = frames.analyze(s)
        return Strips.of(f, AttemptAnalyzer.analyze(Dsp.toDoubles(s), f))
    }

    private fun semitones(f0: Double, n: Int) = f0 * 2.0.pow(n / 12.0)

    /** Ms of the recording covered by the mark, in take b's own strip. */
    private fun markedMsOfB(c: Comparison, b: TakeStrip): ClosedFloatingPointRange<Double> =
        b.timeMs(c.indexB[c.mark.first])..b.timeMs(c.indexB[c.mark.last])

    private fun overlapMs(x: ClosedFloatingPointRange<Double>, y: ClosedFloatingPointRange<Double>) =
        (minOf(x.endInclusive, y.endInclusive) - maxOf(x.start, y.start)).coerceAtLeast(0.0)

    @Test
    fun aPitchShiftedCopyGivesNearlyTheSameStrip() {
        val base = strip(Synth(3).stopSyllable(votMs = 10.0, f0 = 120.0))
        val other = strip(Synth(3).stopSyllable(votMs = 70.0, f0 = 120.0))
        val voicedVsVoiceless = TakeComparer.compare(base, other)!!.distance
        for (n in listOf(-4, 4)) {
            val shifted = strip(Synth(3).stopSyllable(votMs = 10.0, f0 = semitones(120.0, n)))
            val d = TakeComparer.compare(base, shifted)!!.distance
            println("pitch $n semitones: $d, voiced against voiceless: $voicedVsVoiceless")
            assertTrue("pitch $n st distance $d over the bound", d < PITCH_BOUND)
            assertTrue("pitch $n st ($d) not well under voiced/voiceless ($voicedVsVoiceless)", d * 4 < voicedVsVoiceless)
        }
    }

    @Test
    fun aVoicedAgainstAVoicelessTakeIsMarkedAtThePuff() {
        val da = strip(Synth(5).stopSyllable(votMs = 10.0))
        val taSamples = Synth(5).stopSyllable(votMs = 80.0)
        val ta = strip(taSamples)
        val m = AttemptAnalyzer.analyze(taSamples)
        val puff = m.releaseMs!!..m.voicingStartMs!!
        val c = TakeComparer.compare(da, ta)!!
        val marked = markedMsOfB(c, ta)
        println("puff $puff, marked $marked, lane ${c.lane}, more ${c.more}")
        assertTrue("mark $marked misses the puff $puff", overlapMs(marked, puff) >= 0.5 * (puff.endInclusive - puff.start))
        // The voiced try has the voice where the other has only the puff.
        assertTrue(c.lane == Lane.VOICE && c.more || c.lane == Lane.HISS && !c.more)
    }

    @Test
    fun takesAtDifferentSpeedsLineUpAndTheGapIsMarked() {
        val s = Synth(9)
        val normal = strip(s.join(s.silence(200.0), s.vowel(750.0, 1300.0, 120.0, 200.0), s.vowel(750.0, 1300.0, 120.0, 200.0), s.silence(200.0)))
        // The same vowel half as fast again, with a planted 60 ms break of the voice in the middle.
        val slowSamples = s.join(s.silence(200.0), s.vowel(750.0, 1300.0, 120.0, 300.0), s.silence(60.0), s.vowel(750.0, 1300.0, 120.0, 300.0), s.silence(200.0))
        val slow = strip(slowSamples)
        val c = TakeComparer.compare(normal, slow)!!
        // Lined up: the alignment runs end to end and both sides only move forward.
        assertEquals(0, c.indexA.first()); assertEquals(0, c.indexB.first())
        assertEquals(normal.points.size - 1, c.indexA.last()); assertEquals(slow.points.size - 1, c.indexB.last())
        for (k in 1 until c.length) assertTrue(c.indexA[k] >= c.indexA[k - 1] && c.indexB[k] >= c.indexB[k - 1])
        val gap = 500.0..560.0
        val marked = markedMsOfB(c, slow)
        println("gap $gap, marked $marked, lane ${c.lane}")
        assertTrue("mark $marked misses the gap $gap", overlapMs(marked, gap) >= 40.0)
        assertTrue(c.lane == Lane.VOICE || c.lane == Lane.LOUD)
        // The vowel itself lines up: the middle of the normal vowel's first half meets the slow one's.
        val k = c.indexA.indexOfFirst { normal.timeMs(it) >= 300.0 }
        assertTrue("first-half vowel met ${slow.timeMs(c.indexB[k])} ms", slow.timeMs(c.indexB[k]) in 250.0..500.0)
    }

    @Test
    fun aSilentTakeHasNoStripAndNoComparison() {
        val silent = strip(Synth(1).join(Synth(1).silence(600.0)))
        assertTrue(silent.isEmpty)
        assertNull(TakeComparer.compare(silent, strip(Synth(1).stopSyllable(10.0))))
    }

    /** A model voice's "a" lands on the user's "a", though the model's vowels are much higher. */
    @Test
    fun aModelVowelIsCarriedIntoTheUsersSpace() {
        val user = VowelCalibration(TrainerLanguage.EN, mapOf("i" to VowelPoint(300.0, 2300.0), "e" to VowelPoint(500.0, 1900.0),
            "a" to VowelPoint(750.0, 1250.0), "o" to VowelPoint(480.0, 880.0), "u" to VowelPoint(320.0, 900.0)))
        val model = VowelCalibration(TrainerLanguage.EN, user.points.mapValues { VowelPoint(it.value.f1 * 1.25, it.value.f2 * 1.2) })
        for (v in SoundInventory.CALIBRATION_VOWELS) {
            val mapped = user.mapFrom(model, model.points.getValue(v))
            assertEquals(v, user.classify(mapped))
            assertTrue("$v lands ${mapped.distance(user.points.getValue(v))} Bark away", mapped.distance(user.points.getValue(v)) < 0.3)
        }
        assertEquals(1000.0, VowelPoint.hz(VowelPoint.bark(1000.0)), 1e-6)
    }

    @Test
    fun theGoalFollowsTheSoundsOwnRules() {
        fun goal(lang: SoundInventory, c: String?, scored: Boolean = true) =
            Goal.of(Exercise("x", ExerciseKind.SYLLABLE, c, "a", scored, "m", "trainer_x"), lang)
        assertEquals(Goal(VoiceGoal.WITH_POP, HissGoal.SHORT_POP, "a"), goal(SoundInventory.ENGLISH, "d"))
        assertEquals(Goal(VoiceGoal.AFTER_PUFF, HissGoal.PUFF, "a"), goal(SoundInventory.ENGLISH, "t"))
        assertEquals(Goal(VoiceGoal.BEFORE_POP, HissGoal.SHORT_POP, "a"), goal(SoundInventory.of(TrainerLanguage.PT), "d"))
        assertEquals(Goal(VoiceGoal.AFTER_SHORT_POP, HissGoal.SHORT_POP, "a"), goal(SoundInventory.of(TrainerLanguage.PT), "t"))
        assertEquals(Goal(VoiceGoal.AFTER_HISS, HissGoal.LONG, "a"), goal(SoundInventory.ENGLISH, "s"))
        assertEquals(Goal(VoiceGoal.HUM, HissGoal.NONE, "a"), goal(SoundInventory.ENGLISH, "m"))
        assertEquals(Goal(VoiceGoal.ON, HissGoal.NONE, "a"), goal(SoundInventory.ENGLISH, null))
        assertNull(goal(SoundInventory.ENGLISH, "l", scored = false))
        val puff = Goal(VoiceGoal.AFTER_PUFF, HissGoal.PUFF, "a")
        assertEquals(28 until 40, puff.hissZone(40, 100))
        assertEquals(40 until 90, puff.voiceZone(40, 100))
        assertEquals(0 until 5, Goal(VoiceGoal.AFTER_HISS, HissGoal.LONG, null).hissZone(5, 100))
    }

    private companion object {
        const val PITCH_BOUND = 0.01
    }
}
