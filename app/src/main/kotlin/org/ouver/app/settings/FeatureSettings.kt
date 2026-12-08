package org.ouver.app.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.ouver.app.model.ModelChoice
import org.ouver.core.model.ModelVariant
import org.ouver.core.output.RelaySettings
import org.ouver.core.speech.Language
import org.ouver.core.speech.CallMe
import org.ouver.core.voice.VoiceSettings

/** "Call me" mode as the user set it. [names] are the name and the nicknames, already parsed. */
data class CallMeSettings(val enabled: Boolean = false, val name: String = "", val others: String = "") {
    val names: List<String> get() = CallMe.parseNames(name, others)

    /** On and with at least one usable name; otherwise captions show as normal. */
    val active: Boolean get() = enabled && names.isNotEmpty()
}

/**
 * The user's choices for the M04b features, in private app storage (SharedPreferences, like the paired
 * device). Nothing here leaves the phone. Every value has a safe default, so a missing or unreadable
 * entry means "off".
 */
class FeatureSettings(context: Context) : ModelChoice {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _fullScreen = MutableStateFlow(prefs.getBoolean(KEY_FULL_SCREEN, true))

    /** Full screen (M12d): the system bars hide until a swipe from an edge shows them. On by default. */
    val fullScreen: StateFlow<Boolean> = _fullScreen.asStateFlow()

    fun setFullScreen(on: Boolean) {
        prefs.edit().putBoolean(KEY_FULL_SCREEN, on).apply()
        _fullScreen.value = on
    }

    private val _appLanguage = MutableStateFlow(prefs.getString(KEY_APP_LANGUAGE, null).orEmpty())

    /**
     * The app language's BCP 47 tag, or "" for the phone's language (M12d). Kept here as well as by
     * Android, so the data copy carries it; [org.ouver.app.settings.AppLanguage] applies it.
     */
    val appLanguage: StateFlow<String> = _appLanguage.asStateFlow()

    fun setAppLanguage(tag: String) {
        prefs.edit().putString(KEY_APP_LANGUAGE, tag).commit()
        _appLanguage.value = tag
    }

    private val _models = MutableStateFlow(
        Language.entries.mapNotNull { l -> ModelVariant.fromKey(prefs.getString(KEY_MODEL + l.tag, null))?.let { l to it } }.toMap(),
    )

    override val chosen: StateFlow<Map<Language, ModelVariant>> = _models.asStateFlow()

    override fun choose(language: Language, variant: ModelVariant) {
        prefs.edit().putString(KEY_MODEL + language.tag, variant.key).apply()
        _models.update { it + (language to variant) }
    }

    private val _callMe = MutableStateFlow(loadCallMe())
    val callMe: StateFlow<CallMeSettings> = _callMe.asStateFlow()

    private val _smartband = MutableStateFlow(prefs.getBoolean(KEY_SMARTBAND, false))

    /** Captions as phone notifications, so a paired smartband shows them. Off by default. */
    val smartband: StateFlow<Boolean> = _smartband.asStateFlow()

    private val _vibrate = MutableStateFlow(prefs.getBoolean(KEY_VIBRATE, false))

    /** A short buzz when someone's caption line starts while the screen is off (M13a-5). Off by default. */
    val vibrate: StateFlow<Boolean> = _vibrate.asStateFlow()

    fun setVibrate(on: Boolean) {
        prefs.edit().putBoolean(KEY_VIBRATE, on).apply()
        _vibrate.value = on
    }

    private val _boardMic = MutableStateFlow(prefs.getBoolean(KEY_BOARD_MIC, false))

    /**
     * Captions hear the Ouver display's microphone instead of the phone's (M06), while a display is
     * connected. Off by default: the phone's microphone, and the board sends no audio.
     */
    val boardMic: StateFlow<Boolean> = _boardMic.asStateFlow()

    fun setBoardMic(on: Boolean) {
        prefs.edit().putBoolean(KEY_BOARD_MIC, on).apply()
        _boardMic.value = on
    }

    private val _relay = MutableStateFlow(loadRelay())

    /** Notification relay: off by default, and no app chosen. */
    val relay: StateFlow<RelaySettings> = _relay.asStateFlow()

    private val _voice = MutableStateFlow(
        VoiceSettings(
            hideWearer = prefs.getBoolean(KEY_HIDE_WEARER, false),
            showChanges = prefs.getBoolean(KEY_SHOW_CHANGES, false),
            showNames = prefs.getBoolean(KEY_SHOW_NAMES, false),
        ),
    )

    /** The three voice settings (M04c), each off until the user turns it on. */
    val voice: StateFlow<VoiceSettings> = _voice.asStateFlow()

    fun setVoice(value: VoiceSettings) {
        prefs.edit()
            .putBoolean(KEY_HIDE_WEARER, value.hideWearer)
            .putBoolean(KEY_SHOW_CHANGES, value.showChanges)
            .putBoolean(KEY_SHOW_NAMES, value.showNames)
            .apply()
        _voice.value = value
    }

    fun setCallMe(value: CallMeSettings) {
        val clean = value.copy(name = value.name.trim().take(CallMe.MAX_NAME_LENGTH), others = value.others.trim().take(MAX_OTHERS))
        prefs.edit()
            .putBoolean(KEY_CALL_ME, clean.enabled)
            .putString(KEY_CALL_ME_NAME, clean.name)
            .putString(KEY_CALL_ME_OTHERS, clean.others)
            .apply()
        _callMe.value = clean
    }

    fun setSmartband(on: Boolean) {
        prefs.edit().putBoolean(KEY_SMARTBAND, on).apply()
        _smartband.value = on
    }

    fun setRelay(value: RelaySettings) {
        prefs.edit().putBoolean(KEY_RELAY, value.enabled).putStringSet(KEY_RELAY_APPS, value.apps.toSet()).apply()
        _relay.value = value
    }

    /** Drops chosen apps that are no longer installed. [installed] is every package now on the phone. */
    fun pruneRelayApps(installed: Set<String>) {
        val current = _relay.value
        val kept = current.apps.filterTo(HashSet()) { it in installed }
        if (kept.size != current.apps.size) setRelay(current.copy(apps = kept))
    }

    private fun loadCallMe() = CallMeSettings(
        enabled = prefs.getBoolean(KEY_CALL_ME, false),
        name = prefs.getString(KEY_CALL_ME_NAME, null).orEmpty(),
        others = prefs.getString(KEY_CALL_ME_OTHERS, null).orEmpty(),
    )

    // getStringSet returns a set owned by SharedPreferences; it is copied, never changed in place.
    private fun loadRelay() = RelaySettings(
        enabled = prefs.getBoolean(KEY_RELAY, false),
        apps = prefs.getStringSet(KEY_RELAY_APPS, null).orEmpty().toSet(),
    )

    // Internal so the data copy can name the file (PREFS).
    internal companion object {
        const val PREFS = "features"
        const val KEY_CALL_ME = "call_me"
        const val KEY_CALL_ME_NAME = "call_me_name"
        const val KEY_CALL_ME_OTHERS = "call_me_others"
        const val KEY_SMARTBAND = "smartband"
        const val KEY_VIBRATE = "vibrate_screen_off"
        const val KEY_BOARD_MIC = "board_mic"
        const val KEY_RELAY = "relay"
        const val KEY_RELAY_APPS = "relay_apps"
        const val MAX_OTHERS = 200
        const val KEY_HIDE_WEARER = "voice_hide_wearer"
        const val KEY_SHOW_CHANGES = "voice_show_changes"
        const val KEY_SHOW_NAMES = "voice_show_names"
        const val KEY_FULL_SCREEN = "full_screen"
        const val KEY_APP_LANGUAGE = "app_language"

        /** Followed by the language tag: which model captions use for that language. */
        const val KEY_MODEL = "model_"
    }
}
