package org.ouver.core.trainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReachedMapTest {
    private val set = TestSet.set
    private val da = set.byId("da")!!
    private val ta = set.byId("ta")!!
    private val tha = set.byId("tha")!!
    private val en = SoundDecider(SoundInventory.ENGLISH)
    private val empty = TrainerProgress()

    private fun cell(map: SoundMap, unit: String) = map.rows.flatMap { it.syllables + it.words }.first { it.unit == unit }

    /** Done when 2: aiming at "da" and saying "ta" credits "ta" on the map and offers it next. */
    @Test
    fun aimingAtDaAndSayingTaCreditsTaAndOffersItNext() {
        // A real attempt: a long-lag stop (70 ms) while the target is "d".
        val decision = en.decide("d", "a", AttemptAnalyzer.analyze(Synth().stopSyllable(70.0)), null)
        assertEquals("t", decision.consonant)
        assertTrue(decision.isDiscovery)

        val credit = ReachedMap.credit(empty, set, da, decision, nowMs = 1000)
        assertEquals("syl:t+a", credit.unit)
        assertTrue(credit.discovery)
        assertEquals(ta, credit.discoveredExercise)

        assertEquals(NextExercise(ta, NextReason.DISCOVERY), ReachedMap.next(credit.progress, set, da, credit, decision.matched))

        val map = ReachedMap.map(credit.progress, set)
        assertEquals(CellState.DISCOVERED, cell(map, "syl:t+a").state)
        assertEquals(CellState.OPEN, cell(map, "syl:d+a").state)
        assertEquals(1, map.reached)
        assertEquals(Reached(1000, 1, discovered = true), credit.progress.of(TrainerLanguage.EN).reached["syl:t+a"])
    }

    @Test
    fun aMatchIsReachedAndCountedAgain() {
        val first = ReachedMap.credit(empty, set, da, TestSet.decision(da, "d", "a"), 10)
        val second = ReachedMap.credit(first.progress, set, da, TestSet.decision(da, "d", "a"), 20)
        assertEquals(Reached(10, 2, discovered = false), second.progress.of(TrainerLanguage.EN).reached["syl:d+a"])
        assertFalse(second.discovery)
        assertEquals(CellState.REACHED, cell(ReachedMap.map(second.progress, set), "syl:d+a").state)
    }

    @Test
    fun anUnclearAttemptCreditsNothingAndRepeats() {
        val credit = ReachedMap.credit(empty, set, da, TestSet.decision(da, null, "a"), 10)
        assertNull(credit.unit)
        assertEquals(empty, credit.progress)
        assertEquals(NextExercise(da, NextReason.REPEAT), ReachedMap.next(credit.progress, set, da, credit, false))
    }

    @Test
    fun wordsOpenOnceASyllableOfTheirConsonantIsReached() {
        assertEquals(CellState.LOCKED, cell(ReachedMap.map(empty, set), "word:dog").state)
        val credit = ReachedMap.credit(empty, set, da, TestSet.decision(da, "d", "a"), 10)
        val map = ReachedMap.map(credit.progress, set)
        assertEquals(CellState.OPEN, cell(map, "word:dog").state)
        assertEquals(CellState.LOCKED, cell(map, "word:toe").state)
    }

    /** M09b: English ng has words only; with no syllable to open them, they are open from the start. */
    @Test
    fun aWordWhoseConsonantHasNoSyllablesIsOpen() {
        val text = "format\t1\nlanguage\ten\nid\tkind\tconsonant\tvowel\tscored\tdrawing\tstring\n" +
            "pa\tsyllable\tp\ta\tyes\tmouth_p\ttrainer_ex_pa\n" +
            "pen\tword\tp\t-\tyes\tmouth_p\ttrainer_ex_pen\n" +
            "sing\tword\tng\t-\tno\tmouth_ng\ttrainer_ex_sing\n"
        val s = (ExerciseLoader.load(text, TrainerLanguage.EN) as ExerciseLoader.Result.Ok).set
        val map = ReachedMap.map(empty, s)
        assertEquals(CellState.NOT_SCORED, cell(map, "word:sing").state)
        assertEquals(CellState.LOCKED, cell(map, "word:pen").state)
        val pa = s.byId("pa")!!
        // After "pa" is reached, "sing" is offered before the review of anything done.
        val p = ReachedMap.credit(empty, s, pa, TestSet.decision(pa, "p", "a"), 10).progress
        assertEquals(s.byId("pen"), ReachedMap.next(p, s, pa, null, true)?.exercise)
        assertEquals(s.byId("sing"), ReachedMap.next(p, s, s.byId("pen"), null, true)?.exercise)
    }

    @Test
    fun aWordIsNeverCreditedAsADiscovery() {
        val p = ReachedMap.credit(empty, set, da, TestSet.decision(da, "d", "a"), 10).progress
        val dog = set.byId("dog")!!
        val credit = ReachedMap.credit(p, set, dog, TestSet.decision(dog, "t", null), 20)
        assertNull(credit.unit)
    }

    @Test
    fun aSoundThatIsNotScoredIsCountedAsPractised() {
        assertEquals(CellState.LOCKED, cell(ReachedMap.map(empty, set), "word:thin").state)
        assertEquals(CellState.NOT_SCORED, cell(ReachedMap.map(empty, set), "syl:th+a").state)
        val credit = ReachedMap.credit(empty, set, tha, TestSet.decision(tha, "th", "a"), 10)
        assertNull(credit.unit)
        val lp = credit.progress.of(TrainerLanguage.EN)
        assertEquals(1, lp.practised["syl:th+a"])
        val map = ReachedMap.map(credit.progress, set)
        assertEquals(CellState.PRACTISED, cell(map, "syl:th+a").state)
        assertEquals(CellState.NOT_SCORED, cell(map, "word:thin").state)
        // Unscored exercises are never part of the reached count.
        assertEquals(0, map.reached)
        assertEquals(5, map.total)
    }

    @Test
    fun aDiscoveredSyllableOutsideTheSetStillShowsOnTheMap() {
        val credit = ReachedMap.credit(empty, set, da, TestSet.decision(da, "n", "a"), 10)
        assertEquals("syl:n+a", credit.unit)
        assertNull(credit.discoveredExercise)
        val row = ReachedMap.map(credit.progress, set).rows.first { it.consonant == "n" }
        assertEquals(listOf(MapCell("syl:n+a", null, CellState.DISCOVERED)), row.syllables)
    }

    @Test
    fun nextGoesInFileOrderThenReviewsTheLeastPractised() {
        assertEquals(NextExercise(da, NextReason.NEXT), ReachedMap.next(empty, set, null, null, false))
        var p = empty
        for (e in set.exercises.filter { it.kind == ExerciseKind.SYLLABLE }) {
            p = ReachedMap.credit(p, set, e, TestSet.decision(e, e.consonant, e.vowel), 1).progress
        }
        assertEquals(set.byId("dog"), ReachedMap.next(p, set, null, null, true)!!.exercise)
        for (e in set.exercises.filter { it.kind == ExerciseKind.WORD }) {
            p = ReachedMap.credit(p, set, e, TestSet.decision(e, e.consonant, e.vowel), 1).progress
        }
        p = ReachedMap.credit(p, set, da, TestSet.decision(da, "d", "a"), 2).progress
        val review = ReachedMap.next(p, set, null, null, true)!!
        assertEquals(NextReason.REVIEW, review.reason)
        assertEquals(ta, review.exercise)
    }
}
