package org.ouver.core.predict

import org.ouver.core.protocol.Key
import org.ouver.core.protocol.KeyAction
import org.ouver.core.protocol.KeySource

/** What the text being composed looks like now. [word] is the word still being typed, shown after [text]. */
data class ComposeState(
    val text: String = "",
    val word: String = "",
    /** Key sequence of [word] in predictive mode; empty in multi-tap. */
    val keys: String = "",
    /** Whole words (or stems) offered for [keys], most likely first; [index] is the one shown. */
    val candidates: List<String> = emptyList(),
    val index: Int = 0,
    val multiTap: Boolean = false,
    /** Predictive mode found no word or stem for [keys]: the user may spell it with multi-tap. */
    val unknown: Boolean = false,
    /** Multi-tap: letters of the key being tapped, for the hint; empty when none. */
    val tapLetters: String = "",
) {
    val full: String get() = text + word
}

/** A request the keys make beyond editing the text. */
sealed interface ComposeAction {
    data object None : ComposeAction

    /** Say [text]. The composer keeps the text; the caller clears it once it was spoken. */
    data class Speak(val text: String) : ComposeAction

    data object SpeakWarning : ComposeAction
}

/**
 * Turns Bla key presses into text, as on old Nokia phones (SPEC.md, "Speaking for the user").
 *
 * T9 keypad: 2–9 type one letter per press and the dictionary picks the word; `*` steps to the next
 * candidate; `0` ends the word with a space; `1` ends it with punctuation (tap again for the next
 * mark); `#` switches to multi-tap to spell a new word and back. Holding a digit types the digit.
 * The four letter keys: A deletes, B says the text, C says the warning message, D clears the text.
 *
 * CardKB: printable characters are typed as they come, Backspace deletes, Enter says the text,
 * Escape clears it.
 *
 * A word spelled with multi-tap that the dictionary does not know is learned and handed to [onLearn],
 * which stores it, so it is offered the next time. Typed text is never logged.
 */
class Composer(
    private var dictionary: Dictionary,
    private val onLearn: (language: SpeakLanguage, word: String) -> Unit = { _, _ -> },
    /** Two taps of one key closer than this cycle its letters in multi-tap. */
    private val tapMs: Long = 1_000,
) {
    private var text = ""
    private var keys = ""
    private var index = 0
    private var multiTap = false
    private var letters = ""
    private var tapKey: Char? = null
    private var tapIndex = 0
    private var lastTap: Char? = null
    private var lastTapAt = Long.MIN_VALUE
    private var punctuationAt = -1 // index in text of the mark key 1 is cycling, or -1
    private var beforePress: Snapshot? = null

    var state: ComposeState = ComposeState()
        private set

    val language get() = dictionary.language

    /** Uses another language's dictionary. The text stays; a word being typed is kept as it is shown. */
    fun setDictionary(next: Dictionary) {
        commitWord(learn = false)
        dictionary = next
        publish()
    }

    /** Replaces the whole text, as when the user edits it on the phone. */
    fun setText(value: String) {
        resetWord()
        text = value
        punctuationAt = -1
        publish()
    }

    fun clear() = setText("")

    /** Handles one key event at [nowMs] (any monotonic clock). */
    fun onKey(key: Key, nowMs: Long): ComposeAction {
        val action = when (key.source) {
            KeySource.T9 -> onT9(key.code.toChar(), key.action, nowMs)
            KeySource.CARDKB -> if (key.action == KeyAction.PRESSED) onCardKb(key.code) else ComposeAction.None
        }
        publish()
        return action
    }

    private fun onT9(key: Char, action: KeyAction, nowMs: Long): ComposeAction {
        when (action) {
            KeyAction.RELEASED -> return ComposeAction.None
            KeyAction.REPEAT -> {
                if (key == 'A') backspace()
                return ComposeAction.None
            }
            KeyAction.HELD -> {
                // The press already did its normal work; a held digit types the digit instead.
                if (key in '0'..'9') {
                    beforePress?.let { restore(it) }
                    commitWord(learn = true)
                    text += key
                    punctuationAt = -1
                }
                beforePress = null
                return ComposeAction.None
            }
            KeyAction.PRESSED -> Unit
        }
        beforePress = snapshot()
        val tappedAgain = lastTap == key && nowMs - lastTapAt < tapMs
        lastTap = key
        lastTapAt = nowMs
        when {
            T9Keys.isLetterKey(key) -> if (multiTap) tap(key, tappedAgain) else type(key)
            key == '1' -> punctuation(tappedAgain)
            key == '0' -> {
                commitWord(learn = true)
                if (text.isNotEmpty()) text += ' '
                punctuationAt = -1
            }
            key == '*' -> if (!multiTap && candidatesFor(keys).size > 1) {
                index = (index + 1) % candidatesFor(keys).size
            }
            key == '#' -> toggleMultiTap()
            key == 'A' -> backspace()
            key == 'B' -> return speak()
            key == 'C' -> return ComposeAction.SpeakWarning
            key == 'D' -> setText("")
        }
        return ComposeAction.None
    }

    private fun onCardKb(code: Int): ComposeAction {
        when (code) {
            CARDKB_BACKSPACE -> backspace()
            CARDKB_ENTER -> return speak()
            CARDKB_ESCAPE -> setText("")
            in 0x20..0x7E -> {
                commitWord(learn = true)
                text += code.toChar()
                punctuationAt = -1
            }
        }
        return ComposeAction.None
    }

    private fun type(key: Char) {
        keys += key
        index = 0
        punctuationAt = -1
    }

    private fun tap(key: Char, again: Boolean) {
        val cycle = T9Keys.multiTap(key, dictionary.language)
        if (again && tapKey == key) {
            tapIndex = (tapIndex + 1) % cycle.length
        } else {
            confirmTap()
            tapKey = key
            tapIndex = 0
        }
        punctuationAt = -1
    }

    private fun confirmTap() {
        val key = tapKey ?: return
        letters += T9Keys.multiTap(key, dictionary.language)[tapIndex]
        tapKey = null
        tapIndex = 0
    }

    private fun punctuation(again: Boolean) {
        if (again && punctuationAt in text.indices) {
            val next = (T9Keys.PUNCTUATION.indexOf(text[punctuationAt]) + 1) % T9Keys.PUNCTUATION.length
            text = text.substring(0, punctuationAt) + T9Keys.PUNCTUATION[next] + text.substring(punctuationAt + 1)
            return
        }
        commitWord(learn = true)
        punctuationAt = text.length
        text += T9Keys.PUNCTUATION[0]
    }

    private fun toggleMultiTap() {
        if (multiTap) {
            commitWord(learn = true)
            multiTap = false
        } else {
            // Spelling starts the word afresh: the predicted letters were not what the user meant.
            resetWord()
            multiTap = true
        }
    }

    private fun backspace() {
        when {
            multiTap && tapKey != null -> { tapKey = null; tapIndex = 0 }
            multiTap && letters.isNotEmpty() -> letters = letters.dropLast(1)
            !multiTap && keys.isNotEmpty() -> { keys = keys.dropLast(1); index = 0 }
            text.isNotEmpty() -> text = text.substring(0, text.offsetByCodePoints(text.length, -1))
        }
        punctuationAt = -1
        lastTap = null
    }

    private fun speak(): ComposeAction {
        commitWord(learn = true)
        val said = text.trim()
        return if (said.isEmpty()) ComposeAction.None else ComposeAction.Speak(said)
    }

    /** Moves the word being typed into the text. A spelled word the dictionary lacks is learned. */
    private fun commitWord(learn: Boolean) {
        if (multiTap) confirmTap()
        val word = shownWord()
        if (word.isNotEmpty()) {
            if (multiTap && learn) dictionary.learn(word)?.let { onLearn(dictionary.language, it) }
            text += word
        }
        resetWord()
    }

    private fun resetWord() {
        keys = ""
        index = 0
        letters = ""
        tapKey = null
        tapIndex = 0
    }

    private fun candidatesFor(keys: String): List<String> {
        if (keys.isEmpty()) return emptyList()
        return dictionary.candidates(keys).ifEmpty { dictionary.stems(keys) }
    }

    private fun shownWord(): String {
        val raw = if (multiTap) {
            letters + (tapKey?.let { T9Keys.multiTap(it, dictionary.language)[tapIndex].toString() } ?: "")
        } else {
            val found = candidatesFor(keys)
            if (found.isEmpty()) fallback(keys) else found[index.coerceIn(found.indices)]
        }
        return if (atSentenceStart()) raw.replaceFirstChar { it.uppercaseChar() } else raw
    }

    /** For keys no word matches: the first letter of each key, so the user sees how many were typed. */
    private fun fallback(keys: String) = keys.map { T9Keys.multiTap(it, dictionary.language).first() }.joinToString("")

    private fun atSentenceStart(): Boolean {
        val t = text.trimEnd()
        return t.isEmpty() || (t.last() in ".?!" && t.length < text.length)
    }

    private fun publish() {
        val found = if (multiTap) emptyList() else candidatesFor(keys)
        val start = atSentenceStart()
        state = ComposeState(
            text = text,
            word = shownWord(),
            keys = keys,
            candidates = if (start) found.map { w -> w.replaceFirstChar { it.uppercaseChar() } } else found,
            index = index.coerceIn(0, (found.size - 1).coerceAtLeast(0)),
            multiTap = multiTap,
            unknown = !multiTap && keys.isNotEmpty() && found.isEmpty(),
            tapLetters = tapKey?.let { T9Keys.multiTap(it, dictionary.language) }.orEmpty(),
        )
    }

    private data class Snapshot(
        val text: String, val keys: String, val index: Int, val letters: String,
        val tapKey: Char?, val tapIndex: Int, val punctuationAt: Int,
    )

    private fun snapshot() = Snapshot(text, keys, index, letters, tapKey, tapIndex, punctuationAt)

    private fun restore(s: Snapshot) {
        text = s.text; keys = s.keys; index = s.index; letters = s.letters
        tapKey = s.tapKey; tapIndex = s.tapIndex; punctuationAt = s.punctuationAt
    }

    companion object {
        const val CARDKB_BACKSPACE = 0x08
        const val CARDKB_ENTER = 0x0D
        const val CARDKB_ESCAPE = 0x1B
    }
}
