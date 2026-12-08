package org.ouver.core.speech

import java.text.Normalizer

/**
 * "Call me" mode: captions stay hidden until one of the user's names is heard. From the caption that
 * holds the name onwards they are shown, until [quietMs] pass with no words; then it waits again.
 *
 * Names match whole words, ignoring case and accents ("Inês" matches "ines"); a name of several
 * words matches those words in a row. Times are wall-clock milliseconds from the caller, because
 * audio time stands still while the loudness gate is closed.
 */
class CallMe(names: List<String>, private val quietMs: Long = DEFAULT_QUIET_MS) {

    enum class State { WAITING, HEARD }

    private val wanted: List<List<String>> = names.map(::words).filter { it.isNotEmpty() }.distinct()

    init {
        require(wanted.isNotEmpty()) { "at least one name" }
        require(quietMs > 0) { "quietMs must be positive" }
    }

    var state = State.WAITING
        private set

    private var lastWordsMs = 0L

    /**
     * Returns [caption] when it is to be shown, or null while waiting for a name. Call [tick] as well
     * when no captions come, so the mode returns to waiting after the quiet time.
     */
    fun accept(caption: Caption, nowMs: Long): Caption? {
        tick(nowMs)
        val hasWords = caption.text.isNotBlank()
        if (state == State.WAITING) {
            if (!hasWords || !contains(caption.text)) return null
            state = State.HEARD
        }
        if (hasWords) lastWordsMs = nowMs
        return caption
    }

    /** Goes back to waiting once [quietMs] passed since the last words. Returns the state. */
    fun tick(nowMs: Long): State {
        if (state == State.HEARD && nowMs - lastWordsMs >= quietMs) state = State.WAITING
        return state
    }

    /** True when [text] holds one of the names as whole words. */
    fun contains(text: String): Boolean = find(text) != null

    /**
     * Where the first name stands in [text], as a range of character indexes, so the screen can mark it;
     * null when no name is there.
     */
    fun find(text: String): IntRange? {
        val tokens = tokens(text)
        val keys = tokens.map { it.key }
        for (start in keys.indices) {
            for (name in wanted) {
                val end = start + name.size
                if (end <= keys.size && keys.subList(start, end) == name) {
                    return tokens[start].range.first..tokens[end - 1].range.last
                }
            }
        }
        return null
    }

    private class Token(val key: String, val range: IntRange)

    companion object {
        const val DEFAULT_QUIET_MS = 60_000L

        /** Longest name kept, in characters; longer input is cut. */
        const val MAX_NAME_LENGTH = 40

        /** A name or caption reduced to comparable words: lower case, no accents, letters and digits only. */
        fun words(text: String): List<String> = tokens(text).map { it.key }

        private fun tokens(text: String): List<Token> {
            val out = ArrayList<Token>()
            var start = -1
            for (i in 0..text.length) {
                val letter = i < text.length && text[i].isLetterOrDigit() || i < text.length && start >= 0 && isMark(text[i])
                if (letter && start < 0) start = i
                if (!letter && start >= 0) {
                    out.add(Token(fold(text.substring(start, i)), start until i))
                    start = -1
                }
            }
            return out
        }

        private fun isMark(c: Char) = Character.getType(c) == Character.NON_SPACING_MARK.toInt()

        private fun fold(word: String): String =
            Normalizer.normalize(word.lowercase(), Normalizer.Form.NFD).filter { !isMark(it) }

        /** The names from the two fields of the sheet: the main name and a comma-separated list of others. */
        fun parseNames(name: String, others: String): List<String> =
            (listOf(name) + others.split(',', ';'))
                .map { it.trim().take(MAX_NAME_LENGTH) }
                .filter { words(it).isNotEmpty() }
                .distinctBy { words(it) }
    }
}
