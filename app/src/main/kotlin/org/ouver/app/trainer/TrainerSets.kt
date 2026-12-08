package org.ouver.app.trainer

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import org.ouver.core.trainer.Exercise
import org.ouver.core.trainer.ExerciseLoader
import org.ouver.core.trainer.ExerciseSet
import org.ouver.core.trainer.TrainerLanguage
import java.io.FileNotFoundException
import java.io.IOException

/**
 * The exercise sets shipped in the app's assets, one file per language (`trainer/exercises-en.tsv`).
 * The sets themselves arrive with M09b and M09c; until then, and for any language without a file,
 * there is no set and the trainer says so.
 */
object TrainerSets {
    private const val TAG = "TrainerSets"

    fun path(language: TrainerLanguage): String = "trainer/exercises-${language.code}.tsv"

    /** The practice words of [language] (M09d), in the same format as the exercises. */
    fun practicePath(language: TrainerLanguage): String = "trainer/practice-${language.code}.tsv"

    /** The text [e] shows, from its string key (checked to exist by scripts/check-trainer-content.mjs). */
    @SuppressLint("DiscouragedApi")
    fun text(context: Context, e: Exercise): String {
        val id = context.resources.getIdentifier(e.stringKey, "string", context.packageName)
        return if (id != 0) context.getString(id) else e.id
    }

    /** The set for [language], or null when there is none or it is broken (the errors are logged). */
    fun load(assets: AssetManager, language: TrainerLanguage, path: String = path(language)): ExerciseSet? {
        val text = try {
            assets.open(path).use { it.readBytes().toString(Charsets.UTF_8) }
        } catch (e: FileNotFoundException) {
            return null
        } catch (e: IOException) {
            Log.w(TAG, "Unreadable exercise set $path", e)
            return null
        }
        return when (val r = ExerciseLoader.load(text, language)) {
            is ExerciseLoader.Result.Ok -> r.set
            is ExerciseLoader.Result.Failed -> {
                Log.w(TAG, "Exercise set $path refused: ${r.errors.joinToString("; ")}")
                null
            }
        }
    }
}
