package org.ouver.core.trainer

import java.io.File

/** The small English test exercise set in tests/fixtures/trainer (test content, never shipped). */
object TestSet {
    val text: String by lazy { File("../tests/fixtures/trainer/exercises-test-en.tsv").readText() }

    val set: ExerciseSet by lazy {
        (ExerciseLoader.load(text, TrainerLanguage.EN) as ExerciseLoader.Result.Ok).set
    }

    /** A decision as the decider would give it, for map tests that need no audio. */
    fun decision(target: Exercise, consonant: String?, vowel: String?) = Decision(
        target.consonant, target.vowel, consonant, vowel,
        consonantScored = target.scored, vowelScored = false, heard = true,
    )
}
