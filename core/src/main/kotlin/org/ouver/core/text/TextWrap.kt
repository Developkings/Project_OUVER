package org.ouver.core.text

import java.text.BreakIterator

/** How a display counts the width of a line. */
enum class Measure {
    /** User-perceived characters: an accented letter is one, however many bytes it takes. */
    CHARACTERS,

    /** Bytes of UTF-8, for old firmware that counts bytes (the USB monocle). */
    UTF8_BYTES,
}

/** What fits on one screen: [rows] lines of at most [columns] units of [measure]. */
data class DisplayProfile(val columns: Int, val rows: Int, val measure: Measure = Measure.CHARACTERS) {
    /** False for a device without a screen (columns or rows 0): nothing is sent to it. */
    val hasScreen get() = columns > 0 && rows > 0
}

/**
 * The one place that wraps text for devices (docs/plan.md, M04 guardrail): devices never wrap.
 * Lines break between words; a word longer than a line is cut, always at a character boundary
 * (docs/rules.md, rule 2). Lines never hold control characters: the newline after each line is
 * added by whoever sends them (rule 1).
 */
object TextWrap {

    /** [text] on one line: control characters and runs of white space become one space. */
    fun clean(text: String): String = buildString(text.length) {
        var space = false
        for (c in text) {
            if (c.isWhitespace() || c.isISOControl()) {
                space = true
            } else {
                if (space && isNotEmpty()) append(' ')
                space = false
                append(c)
            }
        }
    }

    /** [text] wrapped to lines of at most [columns] units of [measure]. Empty text gives no lines. */
    fun lines(text: String, columns: Int, measure: Measure = Measure.CHARACTERS): List<String> {
        require(columns > 0) { "columns must be positive" }
        val out = ArrayList<String>()
        var line = ""
        for (word in clean(text).split(' ')) {
            if (word.isEmpty()) continue
            val joined = if (line.isEmpty()) word else "$line $word"
            if (width(joined, measure) <= columns) {
                line = joined
                continue
            }
            if (line.isNotEmpty()) out.add(line)
            line = ""
            var rest = word
            while (width(rest, measure) > columns) {
                val head = cut(rest, columns, measure)
                out.add(head)
                rest = rest.substring(head.length)
            }
            line = rest
        }
        if (line.isNotEmpty()) out.add(line)
        return out
    }

    /** [text] as screens of [DisplayProfile.rows] lines each, in reading order. */
    fun pages(text: String, profile: DisplayProfile): List<List<String>> {
        if (!profile.hasScreen) return emptyList()
        return lines(text, profile.columns, profile.measure).chunked(profile.rows)
    }

    /**
     * The last screenful of [text]: its newest [DisplayProfile.rows] lines. Live captions show this, so
     * the newest words are always on the display while a sentence grows.
     */
    fun lastPage(text: String, profile: DisplayProfile): List<String> {
        if (!profile.hasScreen) return emptyList()
        return lines(text, profile.columns, profile.measure).takeLast(profile.rows)
    }

    /** Width of [text] in units of [measure]. */
    fun width(text: String, measure: Measure): Int = when (measure) {
        Measure.CHARACTERS -> characters(text)
        Measure.UTF8_BYTES -> text.toByteArray(Charsets.UTF_8).size
    }

    /** The longest start of [text] at most [columns] wide, cut at a character boundary; at least one character. */
    private fun cut(text: String, columns: Int, measure: Measure): String {
        val breaks = BreakIterator.getCharacterInstance().apply { setText(text) }
        var end = breaks.next()
        var next = breaks.next()
        while (next != BreakIterator.DONE && width(text.substring(0, next), measure) <= columns) {
            end = next
            next = breaks.next()
        }
        return text.substring(0, end)
    }

    private fun characters(text: String): Int {
        val breaks = BreakIterator.getCharacterInstance().apply { setText(text) }
        var count = 0
        while (breaks.next() != BreakIterator.DONE) count++
        return count
    }
}
