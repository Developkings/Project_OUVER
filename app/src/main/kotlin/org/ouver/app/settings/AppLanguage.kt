package org.ouver.app.settings

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import org.ouver.app.R
import java.util.Locale

/**
 * The app language (M12d item 3): the phone's language or one of the six the app is translated into.
 *
 * [FeatureSettings.appLanguage] holds the choice, so the data copy carries it. Android holds it too:
 * on Android 13 and later the system keeps it (and offers it in its own app settings, from the
 * generated localeConfig); on Android 8 to 12 AppCompat applies it to [androidx.appcompat.app.AppCompatActivity].
 */
object AppLanguage {

    /** The choices in the order the sheet lists them; "" is the phone's language. */
    val tags: List<String> = listOf("", "en", "pt-PT", "de", "fr", "it", "es")

    /** Each language's own name, so it reads right whatever language the app is in; never translated. */
    @StringRes
    fun label(tag: String): Int = when (tag) {
        "en" -> R.string.lang_name_en
        "pt-PT" -> R.string.lang_name_pt
        "de" -> R.string.lang_name_de
        "fr" -> R.string.lang_name_fr
        "it" -> R.string.lang_name_it
        "es" -> R.string.lang_name_es
        else -> R.string.app_language_default
    }

    /** Stores [tag] and applies it; Android then recreates the screen in the new language. */
    fun set(context: Context, settings: FeatureSettings, tag: String) {
        val clean = tag.takeIf { it in tags } ?: ""
        settings.setAppLanguage(clean)
        markApplied(context, clean)
        apply(context, clean)
    }

    /**
     * Called once per process start. Applies the stored choice, unless the user changed the language
     * in Android's own app settings since Ouver last applied one: then that choice is stored instead.
     * The last applied tag is kept apart from the settings file, so loading a data copy (which
     * replaces the settings file) counts as a change made in Ouver and is applied.
     */
    fun sync(context: Context, settings: FeatureSettings) {
        val stored = settings.appLanguage.value
        val applied = local(context).getString(KEY_APPLIED, null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val system = systemTag(context)
            if (applied != null && system != applied) {
                val chosen = known(system)
                settings.setAppLanguage(chosen)
                markApplied(context, system)
                return
            }
            if (system != stored) apply(context, stored)
        } else {
            apply(context, stored)
        }
        markApplied(context, stored)
    }

    /**
     * The sheet's tag for a tag Android holds. Android's own app settings list the languages by the
     * resource folders (values-pt gives "pt"), so a language matches when the exact tag does not.
     */
    private fun known(tag: String): String {
        if (tag in tags) return tag
        val language = Locale.forLanguageTag(tag).language
        return tags.firstOrNull { it.isNotEmpty() && Locale.forLanguageTag(it).language == language } ?: ""
    }

    private fun apply(context: Context, tag: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Straight to the system service: AppCompat needs a live activity for this on Android 13.
            context.getSystemService(LocaleManager::class.java)?.applicationLocales = LocaleList.forLanguageTags(tag)
        } else {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
        }
    }

    private fun systemTag(context: Context): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java)?.applicationLocales?.toLanguageTags().orEmpty()
        } else {
            AppCompatDelegate.getApplicationLocales().toLanguageTags()
        }

    private fun markApplied(context: Context, tag: String) = local(context).edit().putString(KEY_APPLIED, tag).commit()

    // Not in the data copy (DataCopy.PREFS): it records what this phone last applied.
    private fun local(context: Context) = context.applicationContext.getSharedPreferences(LOCAL_PREFS, Context.MODE_PRIVATE)

    private const val LOCAL_PREFS = "app_language_state"
    private const val KEY_APPLIED = "applied"
}
