package org.ouver.core.predict

import org.junit.Assert.assertEquals
import org.junit.Test

/** Speech follows the captions language (M13a-5). */
class SpeakLanguageTest {
    private val all = SpeakLanguage.entries.toSet()

    @Test
    fun aCaptionsLanguageWithAVoiceIsSpokenInIt() {
        assertEquals(SpeakLanguage.PORTUGUESE, SpeakLanguage.forCaptions("pt", all))
        assertEquals(SpeakLanguage.ENGLISH, SpeakLanguage.forCaptions("en-us", all))
        assertEquals(SpeakLanguage.GERMAN, SpeakLanguage.forCaptions("DE", all))
    }

    @Test
    fun withoutAWordListOrAVoiceEnglishIsUsed() {
        // Dutch has captions but no speaking language.
        assertEquals(SpeakLanguage.ENGLISH, SpeakLanguage.forCaptions("nl", all))
        // French has no offline voice installed.
        assertEquals(SpeakLanguage.ENGLISH, SpeakLanguage.forCaptions("fr", setOf(SpeakLanguage.ENGLISH)))
        assertEquals(SpeakLanguage.ENGLISH, SpeakLanguage.forCaptions("it", emptySet()))
        assertEquals(SpeakLanguage.ENGLISH, SpeakLanguage.forCaptions("", all))
    }
}
