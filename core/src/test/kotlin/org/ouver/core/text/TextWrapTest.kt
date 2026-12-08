package org.ouver.core.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextWrapTest {

    // The three display profiles the app wraps for.
    private val ouver = DisplayProfile(21, 4) // 128×64 OLED, 6 px font
    private val monocle = DisplayProfile(21, 3, Measure.UTF8_BYTES) // legacy firmware counts bytes
    private val wide = DisplayProfile(32, 6)

    private val accented = "A Inês não sabe que o pão está ótimo, disse o João à avó Conceição"

    /** Every line fits, holds no control character, and the words read back in order. */
    private fun assertWrapped(text: String, profile: DisplayProfile) {
        val lines = TextWrap.lines(text, profile.columns, profile.measure)
        for (line in lines) {
            assertTrue("'$line' too wide", TextWrap.width(line, profile.measure) <= profile.columns)
            assertFalse(line.any { it.isISOControl() })
            assertEquals(line, line.trim())
        }
        assertEquals(TextWrap.clean(text).replace(" ", ""), lines.joinToString("").replace(" ", ""))
    }

    @Test
    fun accentedTextAtThreeProfiles() {
        for (p in listOf(ouver, monocle, wide)) assertWrapped(accented, p)
    }

    @Test
    fun ouverProfileBreaksBetweenWords() {
        assertEquals(
            listOf("A Inês não sabe que o", "pão está ótimo, disse", "o João à avó", "Conceição"),
            TextWrap.lines(accented, 21),
        )
    }

    @Test
    fun monocleCountsBytesSoAccentsTakeTwo() {
        val lines = TextWrap.lines(accented, 21, Measure.UTF8_BYTES)
        // "A Inês não sabe que" is 21 bytes (ê and ã take two); adding " o" would be 23.
        assertEquals("A Inês não sabe que", lines.first())
        assertTrue(lines.all { it.toByteArray(Charsets.UTF_8).size <= 21 })
    }

    @Test
    fun wideProfile() {
        assertEquals(
            listOf("A Inês não sabe que o pão está", "ótimo, disse o João à avó", "Conceição"),
            TextWrap.lines(accented, 32),
        )
    }

    @Test
    fun wordLongerThanALineIsCutAtCharacterBoundaries() {
        val word = "Pneumoultramicroscópicossilicovulcanoconiótico"
        for (p in listOf(ouver, monocle, wide)) assertWrapped("o $word fim", p)
        // Bytes: "ó" must never be split between two lines.
        val lines = TextWrap.lines(word, 21, Measure.UTF8_BYTES)
        assertTrue(lines.all { String(it.toByteArray(Charsets.UTF_8), Charsets.UTF_8) == it })
        assertEquals(word, lines.joinToString(""))
    }

    @Test
    fun combiningAccentStaysWithItsLetter() {
        val decomposed = "é".repeat(5) // five é written as e + combining acute
        val lines = TextWrap.lines(decomposed, 2)
        assertEquals(listOf("éé", "éé", "é"), lines)
        // Bytes: each é is 3 bytes here, so a 4-byte line holds one.
        assertEquals(5, TextWrap.lines(decomposed, 4, Measure.UTF8_BYTES).size)
    }

    @Test
    fun aCharacterWiderThanTheLineStillMoves() {
        // A 4-byte emoji on a 3-byte line: it gets a line of its own rather than looping forever.
        assertEquals(listOf("😀", "😀"), TextWrap.lines("😀😀", 3, Measure.UTF8_BYTES))
    }

    @Test
    fun controlCharactersAndNewlinesBecomeSpaces() {
        assertEquals(listOf("one two", "three"), TextWrap.lines("one\ntwo\r\n\tthree\u0000", 7))
        assertEquals("a b", TextWrap.clean("  a \n\n b  "))
    }

    @Test
    fun emptyTextHasNoLines() {
        assertEquals(emptyList<String>(), TextWrap.lines(" \n ", 10))
        assertEquals(emptyList<List<String>>(), TextWrap.pages("", ouver))
    }

    @Test
    fun pagesAndLastPage() {
        val pages = TextWrap.pages(accented, DisplayProfile(21, 2))
        assertEquals(2, pages.size)
        assertEquals(listOf("o João à avó", "Conceição"), pages[1])
        assertEquals(listOf("o João à avó", "Conceição"), TextWrap.lastPage(accented, DisplayProfile(21, 2)))
    }

    @Test
    fun noScreenGivesNothing() {
        assertEquals(emptyList<String>(), TextWrap.lastPage(accented, DisplayProfile(0, 0)))
        assertFalse(DisplayProfile(0, 4).hasScreen)
    }
}
