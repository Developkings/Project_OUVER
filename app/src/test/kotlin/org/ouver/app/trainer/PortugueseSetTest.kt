package org.ouver.app.trainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.ouver.core.trainer.ExerciseKind
import org.ouver.core.trainer.ExerciseLoader
import org.ouver.core.trainer.TrainerLanguage
import java.io.File

/** M09c: the shipped European Portuguese set loads under the loader's rules, in the approved order. */
class PortugueseSetTest {
    private val set = when (val r = ExerciseLoader.load(File("src/main/assets/trainer/exercises-pt.tsv").readText(), TrainerLanguage.PT)) {
        is ExerciseLoader.Result.Ok -> r.set
        is ExerciseLoader.Result.Failed -> { fail("Portuguese set refused: ${r.errors}"); error("unreachable") }
    }

    @Test
    fun countsMatchThePlan() {
        // 5 vowels on their own, 18 consonants with a, i and u, two words for each of 19 consonants.
        val syllables = set.exercises.filter { it.kind == ExerciseKind.SYLLABLE }
        assertEquals(5, syllables.count { it.consonant == null })
        assertEquals(54, syllables.count { it.consonant != null })
        assertEquals(38, set.exercises.count { it.kind == ExerciseKind.WORD })
    }

    @Test
    fun consonantsFollowTheApprovedOrder() {
        val order = set.exercises.filter { it.kind == ExerciseKind.SYLLABLE && it.consonant != null }.map { it.consonant }.distinct()
        assertEquals(listOf("p", "b", "m", "t", "d", "n", "k", "g", "f", "v", "nh", "rr", "s", "z", "sh", "zh", "l", "lh"), order)
        val words = set.exercises.filter { it.kind == ExerciseKind.WORD }.map { it.consonant }.distinct()
        assertEquals(order + "r", words)
    }

    @Test
    fun theTapHasWordsOnly() {
        assertTrue(set.exercises.none { it.kind == ExerciseKind.SYLLABLE && it.consonant == "r" })
        assertEquals(2, set.exercises.count { it.kind == ExerciseKind.WORD && it.consonant == "r" })
    }

    /** Research §10: which nasal, the liquids and the uvular r are not measurable, so never scored. */
    @Test
    fun onlyMeasurableSoundsAreScored() {
        val unscored = setOf("nh", "lh", "l", "rr", "r")
        for (e in set.exercises) assertEquals(e.id, e.consonant !in unscored, e.scored)
    }
}
