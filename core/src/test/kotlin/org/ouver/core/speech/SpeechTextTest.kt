package org.ouver.core.speech

import org.junit.Assert.assertEquals
import org.junit.Test

class VoskResultParserTest {

    @Test
    fun readsPartialAndFinal() {
        assertEquals("one two", VoskResultParser.partial("{\n  \"partial\" : \"one two\"\n}"))
        assertEquals("three", VoskResultParser.text("{\"text\":\"three\"}"))
    }

    @Test
    fun readsTextBesideWordTimings() {
        val json = """{"result":[{"conf":1.0,"word":"olá"}],"text" : "olá são"}"""
        assertEquals("olá são", VoskResultParser.text(json))
    }

    @Test
    fun handlesEscapes() {
        assertEquals("a\"b\\c\nd é", VoskResultParser.text("""{"text":"a\"b\\c\nd é"}"""))
    }

    @Test
    fun missingOrBrokenGivesEmpty() {
        assertEquals("", VoskResultParser.text("{}"))
        assertEquals("", VoskResultParser.text("{\"text\": 5}"))
        assertEquals("", VoskResultParser.text("{\"text\": \"never closed"))
        assertEquals("", VoskResultParser.partial(""))
    }

    @Test
    fun keyInsideAValueIsNotTheKey() {
        assertEquals("x", VoskResultParser.text("""{"note":"text","text":"x"}"""))
    }
}

class TranscriptTest {

    @Test
    fun partialThenFinal() {
        var t = Transcript()
        t = t.with(Caption("hel", false, 100))
        assertEquals("hel", t.pending)
        t = t.with(Caption("hello there", true, 500))
        assertEquals(listOf("hello there"), t.lines)
        assertEquals("", t.pending)
    }

    @Test
    fun emptyFinalOnlyClearsPending() {
        val t = Transcript(listOf("a"), "b").with(Caption("  ", true, 1))
        assertEquals(Transcript(listOf("a"), ""), t)
    }

    @Test
    fun keepsOnlyNewestLines() {
        var t = Transcript()
        for (i in 1..5) t = t.with(Caption("line $i", true, i.toLong()), maxLines = 3)
        assertEquals(listOf("line 3", "line 4", "line 5"), t.lines)
    }

    @Test
    fun languageTagsAreUniqueAndRoundTrip() {
        assertEquals(Language.entries.size, Language.entries.map { it.tag }.toSet().size)
        Language.entries.forEach { assertEquals(it, Language.fromTag(it.tag)) }
        assertEquals(null, Language.fromTag("xx"))
    }
}
