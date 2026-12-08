package org.ouver.app.trainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.ouver.core.trainer.ExerciseKind
import org.ouver.core.trainer.ExerciseLoader
import org.ouver.core.trainer.TrainerLanguage
import java.io.File

/** M09b: the shipped English set loads under the loader's rules, in the approved order. */
class EnglishSetTest {
    private val set = when (val r = ExerciseLoader.load(File("src/main/assets/trainer/exercises-en.tsv").readText(), TrainerLanguage.EN)) {
        is ExerciseLoader.Result.Ok -> r.set
        is ExerciseLoader.Result.Failed -> { fail("English set refused: ${r.errors}"); error("unreachable") }
    }

    @Test
    fun countsMatchThePlan() {
        // 5 vowels on their own plus 23 consonants with a, i and u.
        val syllables = set.exercises.filter { it.kind == ExerciseKind.SYLLABLE }
        val words = set.exercises.filter { it.kind == ExerciseKind.WORD }
        assertEquals(74, syllables.size)
        assertEquals(48, words.size)
    }

    @Test
    fun consonantsFollowTheApprovedOrder() {
        val order = set.exercises.filter { it.kind == ExerciseKind.SYLLABLE && it.consonant != null }.map { it.consonant }.distinct()
        assertEquals(listOf("p", "b", "m", "d", "n", "h", "t", "k", "g", "w", "f", "y", "l", "j", "ch", "s", "v", "sh", "z", "r", "zh", "dh", "th"), order)
    }

    @Test
    fun ngHasWordsOnly() {
        assertTrue(set.exercises.none { it.kind == ExerciseKind.SYLLABLE && it.consonant == "ng" })
        assertEquals(2, set.exercises.count { it.kind == ExerciseKind.WORD && it.consonant == "ng" })
    }
}
