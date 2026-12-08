package org.ouver.app.trainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.ouver.core.trainer.ExerciseKind
import org.ouver.core.trainer.ExerciseLoader
import org.ouver.core.trainer.TrainerLanguage
import java.io.File

/** M09d item 3: the practice word files load with the exercise loader, about 80 words each. */
class PracticeWordsTest {
    private fun load(lang: TrainerLanguage) =
        when (val r = ExerciseLoader.load(File("src/main/assets/trainer/practice-${lang.code}.tsv").readText(), lang)) {
            is ExerciseLoader.Result.Ok -> r.set
            is ExerciseLoader.Result.Failed -> throw AssertionError(r.errors.joinToString("\n"))
        }

    @Test
    fun bothListsLoadAndHoldOnlyWords() {
        for (lang in TrainerLanguage.entries) {
            val set = load(lang)
            assertEquals("${lang.code} size", 80, set.exercises.size)
            assertTrue(set.exercises.all { it.kind == ExerciseKind.WORD && it.consonant != null })
            // Some sounds are not measurable: they are there, marked "not scored".
            assertTrue(set.exercises.any { !it.scored })
            assertTrue(set.exercises.count { it.scored } >= 60)
        }
    }
}
