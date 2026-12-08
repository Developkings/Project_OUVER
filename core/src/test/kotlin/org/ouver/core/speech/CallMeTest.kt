package org.ouver.core.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallMeTest {

    private fun c(text: String, final: Boolean = true) = Caption(text, final, 0)

    @Test
    fun hiddenUntilTheNameThenShown() {
        val callMe = CallMe(listOf("Maria"))
        assertNull(callMe.accept(c("bom dia a todos"), 0))
        assertEquals(CallMe.State.WAITING, callMe.state)
        assertEquals("ó maria anda cá", callMe.accept(c("ó maria anda cá"), 1_000)?.text)
        assertEquals(CallMe.State.HEARD, callMe.state)
        assertEquals("já vou", callMe.accept(c("já vou"), 2_000)?.text)
    }

    @Test
    fun accentsAndCaseAreIgnored() {
        val callMe = CallMe(listOf("Inês"))
        assertTrue(callMe.contains("a ines chegou"))
        assertTrue(callMe.contains("INÊS!"))
        assertTrue(CallMe(listOf("ines")).contains("Inês"))
        assertTrue(callMe.contains("Inés")) // wrong accent written as a combining mark still matches
    }

    @Test
    fun wholeWordsOnly() {
        val callMe = CallMe(listOf("Ana"))
        assertFalse(callMe.contains("banana"))
        assertFalse(callMe.contains("anabela"))
        assertTrue(callMe.contains("ana, anda"))
    }

    @Test
    fun nameOfSeveralWords() {
        val callMe = CallMe(listOf("Maria João"))
        assertFalse(callMe.contains("maria"))
        assertFalse(callMe.contains("maria e joão"))
        assertEquals(6..15, callMe.find("olha, maria joão!"))
    }

    @Test
    fun findMarksTheName() {
        val text = "ó Zé, anda cá"
        val range = CallMe(listOf("ze")).find(text)!!
        assertEquals("Zé", text.substring(range))
    }

    @Test
    fun waitsAgainAfterAMinuteOfQuiet() {
        val callMe = CallMe(listOf("Maria"))
        callMe.accept(c("maria"), 0)
        callMe.accept(c("diz"), 30_000)
        assertEquals(CallMe.State.HEARD, callMe.tick(89_999))
        assertEquals(CallMe.State.WAITING, callMe.tick(90_000))
        assertNull(callMe.accept(c("outra conversa"), 91_000))
    }

    @Test
    fun blankCaptionsDoNotKeepItAwake() {
        val callMe = CallMe(listOf("Maria"), quietMs = 1_000)
        callMe.accept(c("maria"), 0)
        callMe.accept(c(" ", final = false), 900)
        assertNull(callMe.accept(c("olá"), 1_000))
    }

    @Test
    fun parseNamesSplitsTrimsAndDropsDuplicates() {
        assertEquals(
            listOf("Maria", "Mariazinha", "mimi"), // the first spelling typed is kept
            CallMe.parseNames(" Maria ", "Mariazinha, mimi;; Mimi , MARIA, ,"),
        )
        assertEquals(CallMe.MAX_NAME_LENGTH, CallMe.parseNames("a".repeat(100), "").single().length)
        assertEquals(emptyList<String>(), CallMe.parseNames(" ", "!!, ?"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun needsAName() {
        CallMe(listOf(" ", "?"))
    }
}
