package org.ouver.core.trainer

/** The two trainer languages (plan decision 2026-12-04). [code] is used in files and string keys. */
enum class TrainerLanguage(val code: String) {
    EN("en"), PT("pt");

    companion object {
        fun of(code: String): TrainerLanguage? = entries.firstOrNull { it.code == code }
    }
}

enum class Manner { STOP, FRICATIVE, NASAL, OTHER }

enum class Place { LABIAL, LABIODENTAL, DENTAL, ALVEOLAR, POSTALVEOLAR, PALATAL, VELAR, UVULAR, GLOTTAL }

/**
 * A consonant of a language's inventory.
 *
 * @property id ASCII name used in exercise files and progress data ("sh" for /ʃ/, "nh" for /ɲ/).
 * @property scored true only when research §10 lists a contrast of it as measurable: voicing of
 *   stops and fricatives, s against sh, hiss against no hiss, nasal hum against a stop. Place of a
 *   stop, which nasal, f against th, and the liquids and glides are not measurable, so a sound
 *   whose only contrasts are those is shown with drawings and marked "not scored".
 */
data class Consonant(
    val id: String,
    val ipa: String,
    val manner: Manner,
    val place: Place,
    val voiced: Boolean,
    val scored: Boolean,
)

/**
 * A vowel. [calibrated] vowels are the five the user records in calibration; only they are scored,
 * because vowel quality is measurable only against the user's own vowels (research §10).
 */
data class Vowel(val id: String, val ipa: String, val calibrated: Boolean)

/** The sounds of one language, fixed in code: the exercise files refer to them by id. */
class SoundInventory(val language: TrainerLanguage, val consonants: List<Consonant>, val vowels: List<Vowel>) {
    private val byId = consonants.associateBy { it.id }
    private val vowelById = vowels.associateBy { it.id }

    fun consonant(id: String): Consonant? = byId[id]
    fun vowel(id: String): Vowel? = vowelById[id]

    /** The consonant with this manner, place and voicing, if the language has one. */
    fun find(manner: Manner, place: Place, voiced: Boolean): Consonant? =
        consonants.firstOrNull { it.manner == manner && it.place == place && it.voiced == voiced }

    companion object {
        /** The five vowels calibrated per user, in the order the calibration screen asks for them. */
        val CALIBRATION_VOWELS = listOf("i", "e", "a", "o", "u")

        private fun c(id: String, ipa: String, m: Manner, p: Place, v: Boolean, scored: Boolean = true) =
            Consonant(id, ipa, m, p, v, scored)

        private val shared = listOf(
            c("p", "p", Manner.STOP, Place.LABIAL, false), c("b", "b", Manner.STOP, Place.LABIAL, true),
            c("t", "t", Manner.STOP, Place.ALVEOLAR, false), c("d", "d", Manner.STOP, Place.ALVEOLAR, true),
            c("k", "k", Manner.STOP, Place.VELAR, false), c("g", "ɡ", Manner.STOP, Place.VELAR, true),
            c("f", "f", Manner.FRICATIVE, Place.LABIODENTAL, false), c("v", "v", Manner.FRICATIVE, Place.LABIODENTAL, true),
            c("s", "s", Manner.FRICATIVE, Place.ALVEOLAR, false), c("z", "z", Manner.FRICATIVE, Place.ALVEOLAR, true),
            c("sh", "ʃ", Manner.FRICATIVE, Place.POSTALVEOLAR, false), c("zh", "ʒ", Manner.FRICATIVE, Place.POSTALVEOLAR, true),
            c("m", "m", Manner.NASAL, Place.LABIAL, true), c("n", "n", Manner.NASAL, Place.ALVEOLAR, true),
            c("l", "l", Manner.OTHER, Place.ALVEOLAR, true, scored = false),
        )

        val ENGLISH = SoundInventory(
            TrainerLanguage.EN,
            shared + listOf(
                c("th", "θ", Manner.FRICATIVE, Place.DENTAL, false, scored = false),
                c("dh", "ð", Manner.FRICATIVE, Place.DENTAL, true, scored = false),
                c("ng", "ŋ", Manner.NASAL, Place.VELAR, true, scored = false),
                c("ch", "tʃ", Manner.OTHER, Place.POSTALVEOLAR, false, scored = false),
                c("j", "dʒ", Manner.OTHER, Place.POSTALVEOLAR, true, scored = false),
                c("r", "ɹ", Manner.OTHER, Place.ALVEOLAR, true, scored = false),
                c("w", "w", Manner.OTHER, Place.LABIAL, true, scored = false),
                c("y", "j", Manner.OTHER, Place.PALATAL, true, scored = false),
                c("h", "h", Manner.OTHER, Place.GLOTTAL, false, scored = false),
            ),
            listOf(
                Vowel("i", "iː", true), Vowel("e", "e", true), Vowel("a", "ɑː", true),
                Vowel("o", "ɔː", true), Vowel("u", "uː", true),
                Vowel("ih", "ɪ", false), Vowel("ae", "æ", false), Vowel("uh", "ʌ", false),
                Vowel("oo", "ʊ", false), Vowel("er", "ɜː", false), Vowel("ax", "ə", false),
            ),
        )

        /** European Portuguese, research §10: consonants /p b t d k g f v s z ʃ ʒ m n ɲ l ʎ ɾ ʁ/. */
        val PORTUGUESE = SoundInventory(
            TrainerLanguage.PT,
            shared + listOf(
                c("nh", "ɲ", Manner.NASAL, Place.PALATAL, true, scored = false),
                c("lh", "ʎ", Manner.OTHER, Place.PALATAL, true, scored = false),
                c("r", "ɾ", Manner.OTHER, Place.ALVEOLAR, true, scored = false),
                c("rr", "ʁ", Manner.OTHER, Place.UVULAR, true, scored = false),
            ),
            listOf(
                Vowel("i", "i", true), Vowel("e", "e", true), Vowel("a", "a", true),
                Vowel("o", "o", true), Vowel("u", "u", true),
                Vowel("eh", "ɛ", false), Vowel("oh", "ɔ", false), Vowel("ax", "ɐ", false), Vowel("ix", "ɨ", false),
                Vowel("in", "ĩ", false), Vowel("en", "ẽ", false), Vowel("an", "ɐ̃", false),
                Vowel("on", "õ", false), Vowel("un", "ũ", false),
            ),
        )

        fun of(language: TrainerLanguage): SoundInventory = when (language) {
            TrainerLanguage.EN -> ENGLISH
            TrainerLanguage.PT -> PORTUGUESE
        }
    }
}
