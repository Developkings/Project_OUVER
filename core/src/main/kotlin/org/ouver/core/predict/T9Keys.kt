package org.ouver.core.predict

import java.text.Normalizer

/**
 * The phone keypad layout used by the Bla T9 keyboard: which key each letter is on, and which letters
 * a key cycles through in multi-tap. Accented letters sit on the key of their base letter, as on old
 * Nokia phones, so "é" is typed with 3 like "e".
 */
object T9Keys {
    private val BASE = mapOf(
        '2' to "abc", '3' to "def", '4' to "ghi", '5' to "jkl",
        '6' to "mno", '7' to "pqrs", '8' to "tuv", '9' to "wxyz",
    )

    /** Letters on key 1 besides punctuation: the apostrophe, so words like "c'est" can be keyed. */
    const val APOSTROPHE = '\''

    /** Punctuation that key 1 cycles through. */
    const val PUNCTUATION = ".,?!'-"

    private val KEY_OF: Map<Char, Char> = buildMap {
        for ((key, letters) in BASE) for (c in letters) put(c, key)
        put('ß', '7'); put('æ', '2'); put('œ', '6'); put('ø', '6')
        put(APOSTROPHE, '1')
    }

    /** Accented letters each language adds to a key's multi-tap cycle, after the plain letters. */
    private val EXTRAS: Map<SpeakLanguage, Map<Char, String>> = mapOf(
        SpeakLanguage.ENGLISH to emptyMap(),
        SpeakLanguage.PORTUGUESE to mapOf('2' to "áàâãç", '3' to "éê", '4' to "í", '6' to "óôõ", '8' to "úü"),
        SpeakLanguage.GERMAN to mapOf('2' to "ä", '6' to "ö", '7' to "ß", '8' to "ü"),
        SpeakLanguage.FRENCH to mapOf('2' to "àâæç", '3' to "éèêë", '4' to "îï", '6' to "ôœ", '8' to "ùûü", '9' to "ÿ"),
        SpeakLanguage.ITALIAN to mapOf('2' to "à", '3' to "èé", '4' to "ìí", '6' to "òó", '8' to "ùú"),
        SpeakLanguage.SPANISH to mapOf('2' to "á", '3' to "é", '4' to "í", '6' to "ñó", '8' to "úü"),
    )

    /** The key a letter is on, or null for a character no key types (a digit, a symbol). */
    fun keyOf(c: Char): Char? {
        val lower = c.lowercaseChar()
        KEY_OF[lower]?.let { return it }
        // Accented letters: the base letter of the canonical decomposition decides the key.
        val base = Normalizer.normalize(lower.toString(), Normalizer.Form.NFD).firstOrNull() ?: return null
        return KEY_OF[base]
    }

    /** The key sequence that types [word], or null when one of its characters has no key. */
    fun sequence(word: String): String? {
        val out = StringBuilder(word.length)
        for (c in word) out.append(keyOf(c) ?: return null)
        return out.toString()
    }

    /** What [key] cycles through in multi-tap for [language]: letters, accented letters, then the digit. */
    fun multiTap(key: Char, language: SpeakLanguage): String = when (key) {
        '1' -> PUNCTUATION + "1"
        in BASE -> BASE.getValue(key) + EXTRAS.getValue(language)[key].orEmpty() + key
        else -> ""
    }

    fun isLetterKey(key: Char) = key in BASE
}
