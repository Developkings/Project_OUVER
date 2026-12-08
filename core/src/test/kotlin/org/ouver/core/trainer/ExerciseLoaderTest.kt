package org.ouver.core.trainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExerciseLoaderTest {
    private val head = "format\t1\nlanguage\ten\nid\tkind\tconsonant\tvowel\tscored\tdrawing\tstring\n"

    private fun errors(body: String, lang: TrainerLanguage = TrainerLanguage.EN): List<String> =
        (ExerciseLoader.load(head + body, lang) as ExerciseLoader.Result.Failed).errors

    @Test
    fun theTestSetLoadsInOrder() {
        val set = TestSet.set
        assertEquals(listOf("da", "ta", "sa", "tha", "dog", "toe", "thin"), set.exercises.map { it.id })
        assertEquals(Exercise("dog", ExerciseKind.WORD, "d", null, true, "mouth_d", "trainer_test_dog"), set.byId("dog"))
        assertEquals("syl:th+a", set.byId("tha")!!.unitKey)
        assertEquals(set.byId("ta"), set.syllable("t", "a"))
    }

    @Test
    fun aSoundThatIsNotMeasurableCannotBeScored() {
        val e = errors("tha\tsyllable\tth\ta\tyes\tmouth_th\ttrainer_x\n")
        assertEquals(listOf("Line 4: 'th' is not measurable, so it cannot be scored"), e)
    }

    @Test
    fun theWholeFileIsRefusedWithEveryErrorByLine() {
        val e = errors(
            "da\tsyllable\td\ta\tyes\tmouth_d\ttrainer_da\n" +
                "dog\tword\td\t-\tyes\tmouth_d\ttrainer_dog\n" +
                "ta\tsyllable\tt\ta\tyes\tmouth_t\ttrainer_ta\n" +
                "da\tsyllable\tq\t-\tmaybe\tMouth\tlabel_da\n" +
                "x\tword\td\n",
        )
        assertEquals(
            listOf(
                "Line 6: syllables come before words",
                "Line 7: id 'da' used twice",
                "Line 7: syllables come before words",
                "Line 7: unknown consonant 'q'",
                "Line 7: a syllable needs a vowel",
                "Line 7: scored must be yes or no",
                "Line 7: bad drawing id 'Mouth'",
                "Line 7: string key must be a trainer_ key",
                "Line 8: 3 columns, expected 7",
            ),
            e,
        )
    }

    @Test
    fun theHeadIsChecked() {
        assertTrue(errors("da\tsyllable\td\ta\tyes\tmouth_d\ttrainer_da\n", TrainerLanguage.PT).single().contains("expected 'pt'"))
        assertTrue((ExerciseLoader.load("format\t2\nlanguage\ten\nx\n", TrainerLanguage.EN) as ExerciseLoader.Result.Failed).errors.single().startsWith("Line 1"))
        assertEquals(listOf("No exercises"), errors(""))
        assertTrue(ExerciseLoader.load("", TrainerLanguage.EN) is ExerciseLoader.Result.Failed)
    }

    @Test
    fun portugueseSoundsAreCheckedAgainstThePortugueseInventory() {
        val pt = "format\t1\nlanguage\tpt\nid\tkind\tconsonant\tvowel\tscored\tdrawing\tstring\n"
        val ok = ExerciseLoader.load(pt + "nha\tsyllable\tnh\ta\tno\tmouth_nh\ttrainer_nha\n", TrainerLanguage.PT)
        assertTrue(ok.toString(), ok is ExerciseLoader.Result.Ok)
        val bad = ExerciseLoader.load(pt + "tha\tsyllable\tth\ta\tno\tmouth_th\ttrainer_tha\n", TrainerLanguage.PT)
        assertEquals(listOf("Line 4: unknown consonant 'th'"), (bad as ExerciseLoader.Result.Failed).errors)
    }
}
