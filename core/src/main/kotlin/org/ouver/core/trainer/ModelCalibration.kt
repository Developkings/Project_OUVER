package org.ouver.core.trainer

/**
 * The vowel space of the phone's text-to-speech voice (M09d), so a model voice's vowel can be carried
 * into the user's own space with [VowelCalibration.mapFrom]. The voice says one short word per
 * calibration vowel; these words are input to the voice, never shown, so they are not UI strings.
 */
object ModelCalibration {
    /** Calibration vowel id to the word the voice says for it, per language. */
    val WORDS: Map<TrainerLanguage, Map<String, String>> = mapOf(
        TrainerLanguage.EN to mapOf("i" to "bee", "e" to "bed", "a" to "spa", "o" to "saw", "u" to "zoo"),
        TrainerLanguage.PT to mapOf("i" to "vi", "e" to "pé", "a" to "pá", "o" to "pó", "u" to "tu"),
    )

    /** The model voice's calibration from its measured [vowels] (vowel id to point), or null when refused. */
    fun of(language: TrainerLanguage, vowels: Map<String, VowelPoint?>): VowelCalibration? {
        val takes = vowels.mapNotNull { (id, p) -> p?.let { id to listOf(it) } }.toMap()
        return (VowelCalibrator.calibrate(language, takes) as? VowelCalibrator.Result.Ok)?.calibration
    }
}
