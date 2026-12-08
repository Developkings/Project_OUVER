package org.ouver.app.speak

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.ouver.core.predict.SpeakLanguage
import java.util.Locale

/**
 * The speaking language and the user's own warning message, in private app storage. A null warning
 * means the standard message in the app's language is used.
 */
class SpeakSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _language = MutableStateFlow(
        prefs.getString(KEY_LANGUAGE, null)?.let { SpeakLanguage.fromName(it) } ?: fromLocale(Locale.getDefault()),
    )
    val language: StateFlow<SpeakLanguage> = _language.asStateFlow()

    private val _warning = MutableStateFlow(prefs.getString(KEY_WARNING, null)?.let(::clean))
    val warning: StateFlow<String?> = _warning.asStateFlow()

    fun setLanguage(value: SpeakLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, value.name).apply()
        _language.value = value
    }

    /** Saves the user's own warning. False, and nothing saved, when it is blank or too long. */
    fun setWarning(text: String): Boolean {
        val value = clean(text) ?: return false
        prefs.edit().putString(KEY_WARNING, value).apply()
        _warning.value = value
        return true
    }

    /** Goes back to the standard message. */
    fun useStandardWarning() {
        prefs.edit().remove(KEY_WARNING).apply()
        _warning.value = null
    }

    companion object {
        const val MAX_WARNING = 200
        const val PREFS = "speak"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_WARNING = "warning"

        /** Trimmed text, or null when it is blank or longer than [MAX_WARNING]. */
        fun clean(text: String): String? = text.trim().takeIf { it.isNotEmpty() && it.length <= MAX_WARNING }

        /** The phone's language when the app has its word list, else English. */
        fun fromLocale(locale: Locale): SpeakLanguage =
            SpeakLanguage.entries.firstOrNull { it.listCode == locale.language } ?: SpeakLanguage.ENGLISH
    }
}
