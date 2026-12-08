package org.ouver.app.trainer

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.ouver.core.trainer.TrainerLanguage

/** Short vibrations for the trainer. [available] is false on a phone without a vibration motor. */
interface Haptics {
    val available: Boolean
    fun play(pattern: LongArray)
}

class AndroidHaptics(context: Context) : Haptics {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Vibrator::class.java)
    }

    override val available: Boolean = vibrator?.hasVibrator() == true

    override fun play(pattern: LongArray) {
        if (available) vibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
    }
}

/**
 * The trainer's own choices, kept on the phone: vibration (off until the user turns it on) and the
 * language practised. Read once, written on change.
 */
class TrainerSettings(context: Context, name: String = PREFS) {
    private val prefs = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    private val _vibrate = MutableStateFlow(prefs.getBoolean(KEY_VIBRATE, false))
    val vibrate: StateFlow<Boolean> = _vibrate.asStateFlow()

    private val _language = MutableStateFlow(prefs.getString(KEY_LANGUAGE, null)?.let { TrainerLanguage.of(it) } ?: TrainerLanguage.EN)
    val language: StateFlow<TrainerLanguage> = _language.asStateFlow()

    /**
     * Whether the practice-aid notice was accepted (M09b). Written only when the user taps Start, so
     * an app closed while the notice shows brings it back. A value that cannot be read as a yes, for
     * example a damaged or wrongly typed entry, counts as not seen: the notice shows again.
     */
    val noticeSeen: Boolean
        get() = try {
            prefs.getBoolean(KEY_NOTICE_SEEN, false)
        } catch (e: RuntimeException) {
            // ClassCastException for a wrongly typed entry; a damaged file is read by Android as empty.
            false
        }

    fun setNoticeSeen() {
        prefs.edit().putBoolean(KEY_NOTICE_SEEN, true).apply()
    }

    fun setVibrate(on: Boolean) {
        _vibrate.value = on
        prefs.edit().putBoolean(KEY_VIBRATE, on).apply()
    }

    fun setLanguage(language: TrainerLanguage) {
        _language.value = language
        prefs.edit().putString(KEY_LANGUAGE, language.code).apply()
    }

    companion object {
        /** The preferences file; the data copy saves and loads it. */
        const val PREFS = "trainer"
        private const val KEY_VIBRATE = "vibrate"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_NOTICE_SEEN = "notice_seen"
    }
}
