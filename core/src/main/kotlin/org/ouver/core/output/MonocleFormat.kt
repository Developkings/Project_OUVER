package org.ouver.core.output

import org.ouver.core.text.DisplayProfile
import org.ouver.core.text.Measure
import org.ouver.core.text.TextWrap

/**
 * The serial format of the old USB cable monocle, whose firmware (`legacy/Firmware/final_nano.ino`)
 * stays unchanged. At 9600 baud it reads one message up to a newline byte and shows it on a 128×32
 * OLED in three lines, cutting the message itself at byte 21 and byte 42 (Arduino `String` counts
 * bytes). It never wraps at word boundaries and a longer message loses its end.
 *
 * So the app wraps (in [TextWrap], by bytes) and pads every line but the last to exactly
 * [LINE_BYTES] bytes: the firmware's cuts then fall between our lines and never inside a word or
 * an accented letter. The message ends with a real newline byte, never the two characters `/n`
 * (docs/rules.md, rule 1).
 */
object MonocleFormat {
    const val BAUD_RATE = 9_600
    const val LINE_BYTES = 21
    const val ROWS = 3
    val PROFILE = DisplayProfile(LINE_BYTES, ROWS, Measure.UTF8_BYTES)

    /** The bytes that show [lines] (already wrapped to [PROFILE]). No lines clears the screen. */
    fun encode(lines: List<String>): ByteArray {
        require(lines.size <= ROWS) { "at most $ROWS lines" }
        // The firmware ignores an empty message, so a clear is one space: it blanks the screen.
        if (lines.isEmpty()) return CLEAR
        val out = java.io.ByteArrayOutputStream(LINE_BYTES * ROWS + 1)
        lines.forEachIndexed { i, line ->
            val bytes = line.toByteArray(Charsets.UTF_8)
            require(bytes.size <= LINE_BYTES) { "line wider than $LINE_BYTES bytes" }
            require(bytes.none { it == NEWLINE }) { "line holds a newline" }
            out.write(bytes)
            if (i < lines.lastIndex) repeat(LINE_BYTES - bytes.size) { out.write(' '.code) }
        }
        out.write(NEWLINE.toInt())
        return out.toByteArray()
    }

    /** The last screenful of [text], ready to write to the port. */
    fun forText(text: String): ByteArray = encode(TextWrap.lastPage(text, PROFILE))

    private const val NEWLINE: Byte = 0x0A
    private val CLEAR = byteArrayOf(' '.code.toByte(), NEWLINE)
}
