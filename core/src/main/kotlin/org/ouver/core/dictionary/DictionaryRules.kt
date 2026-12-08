package org.ouver.core.dictionary

import org.ouver.core.speech.AudioSource
import org.ouver.core.voice.VoiceMatch
import org.ouver.core.voice.VoiceMatcher
import org.ouver.core.voice.VoiceProfile
import org.ouver.core.voice.VoiceRules

/**
 * Limits of the sound dictionary (SPEC.md "Sound dictionary"). The matching limits are provisional:
 * the tuning with deaf speakers (T1) sets the real ones. Measured values: docs/handouts/milestone-08.md.
 */
object DictionaryRules {
    const val MIN_TAKES = 3
    const val MAX_TAKES = 5

    /** A take shorter than this is a click, not a word. */
    const val MIN_TAKE_MS = 200L

    /** A take longer than this is cut off: a dictionary entry is a word or a short phrase. */
    const val MAX_TAKE_MS = 5_000L

    /** The longest word or phrase, in characters. */
    const val MAX_TEXT = 60

    /** Speech shorter than this gives no voice vector, so the app cannot tell it is the wearer (10 ms frames). */
    const val VOICE_MIN_MS = VoiceRules.MIN_FRAMES * 10L

    /** A word's limit is this times the mean of its own spread and the user's scale (see [DtwWordMatcher]). */
    const val ALPHA = 1.8

    /** The best word's distance must be at most this share of the second best word's distance. */
    const val MARGIN = 0.85

    /** A sound longer than this is a sentence, not a taught word, and is not matched. */
    const val MAX_SOUND_MS = 8_000L

    /** A word or phrase may be stored: not blank, at most [MAX_TEXT] characters once trimmed. */
    fun validText(text: String): Boolean = text.isNotBlank() && text.trim().length <= MAX_TEXT

    fun durationMs(samples: ShortArray): Long = samples.size * 1000L / AudioSource.SAMPLE_RATE_HZ

    /** Quiet kept before and after the sound when a take is trimmed: 0.1 s. */
    const val TRIM_PAD = AudioSource.SAMPLE_RATE_HZ / 10

    /** A sample below this share of the take's peak, or below [TRIM_FLOOR], is quiet. */
    private const val TRIM_SHARE = 0.1
    private const val TRIM_FLOOR = 400

    /**
     * The take without the silence before and after the sound, keeping [TRIM_PAD] on each side, so a
     * take's length is the length of what was said. Empty when nothing is louder than the floor.
     */
    fun trim(samples: ShortArray): ShortArray {
        var peak = 0
        for (s in samples) peak = maxOf(peak, kotlin.math.abs(s.toInt()))
        val limit = maxOf(TRIM_FLOOR, (peak * TRIM_SHARE).toInt())
        val first = samples.indexOfFirst { kotlin.math.abs(it.toInt()) >= limit }
        if (first < 0) return ShortArray(0)
        val last = samples.indexOfLast { kotlin.math.abs(it.toInt()) >= limit }
        return samples.copyOfRange(maxOf(0, first - TRIM_PAD), minOf(samples.size, last + TRIM_PAD + 1))
    }
}

/** Whether a take may be kept, and what the teach screen says about it. */
enum class TakeCheck {
    OK,
    TOO_SHORT,
    TOO_LONG,

    /** No voiced sound in it. */
    SILENT,
}

/** Which sounds the dictionary may hear (SPEC.md "Voices": with the wearer's voice recorded, only them). */
object DictionaryGate {

    fun check(samples: ShortArray, voiced: Boolean): TakeCheck {
        val ms = DictionaryRules.durationMs(samples)
        return when {
            ms < DictionaryRules.MIN_TAKE_MS -> TakeCheck.TOO_SHORT
            ms > DictionaryRules.MAX_TAKE_MS -> TakeCheck.TOO_LONG
            !voiced -> TakeCheck.SILENT
            else -> TakeCheck.OK
        }
    }

    /**
     * True when a sentence may be matched. Without a recorded wearer, every sentence may; with one, only a
     * sentence whose voice is clearly the wearer's. A sentence too short for a voice vector is left out
     * (user's choice, 2026-12-05): the app cannot tell it is the wearer.
     */
    fun accepts(voice: FloatArray?, profiles: List<VoiceProfile>): Boolean {
        if (profiles.none { it.isWearer }) return true
        if (voice == null) return false
        val m = VoiceMatcher(profiles).match(voice)
        return m is VoiceMatch.Known && m.profile.isWearer
    }

    /** True when the teach screen should say a take is too short to tell the wearer's voice. */
    fun tooShortForVoice(samples: ShortArray, wearerRecorded: Boolean): Boolean =
        wearerRecorded && DictionaryRules.durationMs(samples) < DictionaryRules.VOICE_MIN_MS
}
