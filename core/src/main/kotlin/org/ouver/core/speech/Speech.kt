package org.ouver.core.speech

import kotlinx.coroutines.flow.Flow

/**
 * One piece of recognised speech.
 *
 * @property text the words heard. Never written to a log (docs/rules.md, rule 3).
 * @property isFinal false while the engine may still change the words, true once they are settled.
 * @property timeMs audio time in milliseconds since [SpeechEngine.start] at which the result was produced.
 *   It counts audio samples, not wall time, so the same audio always gives the same times.
 * @property voice the speaker's voice vector, on final captions only and only when the speaker model
 *   runs and the sentence was long enough to tell the voice (VoiceRules.MIN_FRAMES). Biometric data:
 *   never written to a log, and kept only in the app's database as part of a voice profile.
 */
data class Caption(val text: String, val isFinal: Boolean, val timeMs: Long, val voice: FloatArray? = null) {
    // A data class compares arrays by identity; captions compare by content, so tests and flows that
    // drop repeated values behave the same with or without a voice.
    override fun equals(other: Any?): Boolean = other is Caption && text == other.text && isFinal == other.isFinal &&
        timeMs == other.timeMs && (voice?.contentEquals(other.voice) ?: (other.voice == null))

    override fun hashCode(): Int = ((text.hashCode() * 31 + isFinal.hashCode()) * 31 + timeMs.hashCode()) * 31 + (voice?.contentHashCode() ?: 0)

    // The default toString would print the vector: it must never reach a log.
    override fun toString(): String = "Caption(chars=${text.length}, isFinal=$isFinal, timeMs=$timeMs, voice=${voice != null})"
}

/** A stretch of 16 kHz mono audio: one sentence, ending at [endMs] of the recognition's audio time. */
class AudioClip(val samples: ShortArray, val endMs: Long) {
    val durationMs: Long get() = samples.size * 1000L / AudioSource.SAMPLE_RATE_HZ
}

/**
 * A stream of audio for speech recognition: 16 kHz, mono, signed 16-bit samples.
 * Every audio feature (phone microphone, the board's microphone, test files) supplies audio this way.
 * The flow ends when the audio ends; cancelling its collection releases the source.
 */
interface AudioSource {
    val frames: Flow<ShortArray>

    companion object {
        const val SAMPLE_RATE_HZ = 16_000
    }
}

/** Turns audio into captions. One recognition runs at a time. */
interface SpeechEngine {
    /** Captions of the running recognition, partial and final. A hot flow: collect it before [start]. */
    val results: Flow<Caption>

    /** Starts recognising [source] in [language]. A running recognition is stopped first. */
    fun start(source: AudioSource, language: Language)

    /** Stops the running recognition. Words still pending are sent as a final caption. */
    fun stop()
}

/** Caption languages. [tag] names the model folder and is stable across versions. */
enum class Language(val tag: String) {
    ENGLISH("en-us"),
    PORTUGUESE("pt"),
    FRENCH("fr"),
    GERMAN("de"),
    ITALIAN("it"),
    DUTCH("nl");

    companion object {
        fun fromTag(tag: String): Language? = entries.firstOrNull { it.tag == tag }
    }
}
