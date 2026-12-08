package org.ouver.app.dictionary

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How a matched word is spoken (Test screen, "Speak the word"). */
enum class SpeakMode {
    /** Spoken after a short countdown, unless cancelled. */
    AFTER_PAUSE,

    /** Spoken only when the user taps Speak. */
    CONFIRM,
}

/**
 * The sound dictionary's two choices, in private app storage. "Use while captions run" is on by default
 * (M08 mockup frame 6); it does nothing until a word is taught.
 */
class DictionarySettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _mode = MutableStateFlow(
        SpeakMode.entries.firstOrNull { it.name == prefs.getString(KEY_MODE, null) } ?: SpeakMode.AFTER_PAUSE,
    )
    val mode: StateFlow<SpeakMode> = _mode.asStateFlow()

    private val _withCaptions = MutableStateFlow(prefs.getBoolean(KEY_WITH_CAPTIONS, true))
    val withCaptions: StateFlow<Boolean> = _withCaptions.asStateFlow()

    fun setMode(mode: SpeakMode) {
        prefs.edit().putString(KEY_MODE, mode.name).apply()
        _mode.value = mode
    }

    fun setWithCaptions(on: Boolean) {
        prefs.edit().putBoolean(KEY_WITH_CAPTIONS, on).apply()
        _withCaptions.value = on
    }

    // Internal so the data copy can name the file (PREFS).
    internal companion object {
        const val PREFS = "dictionary"
        const val KEY_MODE = "speak_mode"
        const val KEY_WITH_CAPTIONS = "with_captions"
    }
}
