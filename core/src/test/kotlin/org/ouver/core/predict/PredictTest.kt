package org.ouver.core.predict

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.ouver.core.protocol.Key
import org.ouver.core.protocol.KeyAction
import org.ouver.core.protocol.KeySource
import org.ouver.core.protocol.PageKind
import org.ouver.core.text.DisplayProfile

/** Done when 1 of M07: the shipped lists, key-sequence lookup, multi-tap and learning. */
class PredictTest {

    /**
     * Twenty everyday words per language, each typed by a key sequence that the list must answer with
     * that word first. T9 sequences are shared by several words ("he" and "if" are both 4-3), so the
     * words below are common ones whose sequence the list resolves to them.
     */
    private val common = mapOf(
        SpeakLanguage.ENGLISH to "you the to it and that of is in what we this he for my on have your do was",
        SpeakLanguage.PORTUGUESE to "que não de um para eu uma está com se por ele mas bem isso como sim aqui muito estou",
        SpeakLanguage.GERMAN to "ich sie das ist du nicht die und der wir was zu ein ja mir mit wie den auf hier",
        SpeakLanguage.FRENCH to "de je est pas que la vous tu un et il ne les en on une ce pour qui bien",
        SpeakLanguage.ITALIAN to "non che di la il un per in una mi sono si ha ma lo cosa con come questo bene",
        SpeakLanguage.SPANISH to "de que no la el es en lo un por me una los se te con para está pero bien",
    )

    @Test
    fun twentyCommonWordsComeFirstInEveryLanguage() {
        for ((language, words) in common) {
            val list = WordList.load(language)
            val dictionary = Dictionary(language, list)
            val items = words.split(' ')
            assertEquals("$language needs 20 words", 20, items.size)
            for (word in items) {
                val keys = T9Keys.sequence(word)!!
                assertEquals("$language: first candidate for $keys", word, dictionary.candidates(keys).first())
            }
            assertTrue("$language list too small: ${list.size}", list.size > 40_000)
        }
    }

    @Test
    fun anUnknownWordSpelledWithMultiTapIsOfferedTheNextTime() {
        val learned = ArrayList<String>()
        val composer = Composer(Dictionary(SpeakLanguage.ENGLISH, WordList.load(SpeakLanguage.ENGLISH)), onLearn = { _, w -> learned.add(w) })
        // "zyx" is not in the list: 9-9-9 offers other words.
        assertFalse(composer.state.candidates.contains("zyx"))
        var t = 0L
        fun press(c: Char, gap: Long = 2_000) { t += gap; composer.onKey(t9(c), t) }
        press('#') // spell
        press('9'); press('9', 100); press('9', 100); press('9', 100) // z
        press('9'); press('9', 100); press('9', 100) // y
        press('9'); press('9', 100) // x
        assertEquals("Zyx", composer.state.word)
        press('0')
        assertEquals(listOf("zyx"), learned)
        press('#') // back to predictive
        press('9'); press('9'); press('9')
        assertEquals("zyx", composer.state.candidates.first())
        assertEquals("zyx", composer.state.word)

        // A new composer with the stored words, as after a restart, offers it too.
        val again = Composer(Dictionary(SpeakLanguage.ENGLISH, WordList.load(SpeakLanguage.ENGLISH), learned))
        "999".forEach { again.onKey(t9(it), 0) }
        assertEquals("Zyx", again.state.word)
    }

    @Test
    fun keysTypeWordsStepCandidatesAndSpeak() {
        val composer = Composer(Dictionary(SpeakLanguage.ENGLISH, WordList.of(listOf("good", "home", "gone", "hello"))))
        var t = 0L
        fun press(c: Char) { t += 2_000; composer.onKey(t9(c), t) }
        "4663".forEach { press(it) }
        assertEquals(listOf("Good", "Home", "Gone"), composer.state.candidates)
        press('*')
        assertEquals("Home", composer.state.word)
        press('*'); press('*')
        assertEquals("Good", composer.state.word) // wraps round
        press('0')
        "43556".forEach { press(it) }
        press('1')
        assertEquals("Good hello.", composer.state.text)
        val action = composer.onKey(t9('B'), t + 5_000)
        assertEquals(ComposeAction.Speak("Good hello."), action)
        assertEquals(ComposeAction.SpeakWarning, composer.onKey(t9('C'), t + 6_000))
        composer.onKey(t9('D'), t + 7_000)
        assertEquals("", composer.state.full)
    }

    @Test
    fun keyOneCyclesPunctuationAndHeldDigitsTypeDigits() {
        val composer = Composer(Dictionary(SpeakLanguage.ENGLISH, WordList.of(listOf("hi"))))
        composer.onKey(t9('4'), 0); composer.onKey(t9('4'), 100)
        composer.onKey(t9('1'), 3_000)
        composer.onKey(t9('1'), 3_200)
        composer.onKey(t9('1'), 3_400)
        assertEquals("Hi?", composer.state.text)
        composer.onKey(t9('0'), 6_000)
        composer.onKey(t9('5'), 8_000)
        composer.onKey(t9('5', KeyAction.HELD), 8_600)
        assertEquals("Hi? 5", composer.state.full)
        composer.onKey(t9('0'), 10_000)
        composer.onKey(t9('0', KeyAction.HELD), 10_600)
        assertEquals("Hi? 50", composer.state.full)
    }

    @Test
    fun deleteWorksOnKeysLettersAndText() {
        val composer = Composer(Dictionary(SpeakLanguage.ENGLISH, WordList.of(listOf("ok", "no"))))
        composer.setText("Café ")
        composer.onKey(t9('6'), 0); composer.onKey(t9('6'), 2_000)
        composer.onKey(t9('A'), 3_000)
        assertEquals("6", composer.state.keys)
        composer.onKey(t9('A'), 4_000)
        composer.onKey(t9('A'), 5_000)
        composer.onKey(t9('A', KeyAction.REPEAT), 5_100)
        assertEquals("Caf", composer.state.full) // the accented letter goes whole
    }

    @Test
    fun multiTapOffersTheLanguagesAccentedLetters() {
        assertEquals("abcáàâãç2", T9Keys.multiTap('2', SpeakLanguage.PORTUGUESE))
        assertEquals("mnoö6", T9Keys.multiTap('6', SpeakLanguage.GERMAN))
        assertEquals("pqrsß7", T9Keys.multiTap('7', SpeakLanguage.GERMAN))
        assertEquals('3', T9Keys.keyOf('É'))
        assertEquals('6', T9Keys.keyOf('ñ'))
        assertEquals('7', T9Keys.keyOf('ß'))
        assertNull(T9Keys.sequence("r2d2"))

        val composer = Composer(Dictionary(SpeakLanguage.SPANISH, WordList.of(listOf("si"))))
        composer.onKey(t9('#'), 0)
        listOf(0L, 100, 200, 300).forEach { composer.onKey(t9('6'), 1_000 + it) } // m n o ñ
        assertEquals("Ñ", composer.state.word)
    }

    @Test
    fun unknownSequenceShowsStemsThenFallbackLetters() {
        val list = WordList.of(listOf("beer", "been", "bed"))
        val composer = Composer(Dictionary(SpeakLanguage.ENGLISH, list))
        "233".forEach { composer.onKey(t9(it), 0) }
        assertEquals("Bed", composer.state.word)
        composer.onKey(t9('7'), 0)
        assertEquals("Beer", composer.state.word)
        val none = Composer(Dictionary(SpeakLanguage.ENGLISH, list))
        "99".forEach { none.onKey(t9(it), 0) }
        assertTrue(none.state.unknown)
        assertEquals("Ww", none.state.word)
        // The bee stem: 2-3-3 with only "beer" in the list shows "bee".
        val stem = Composer(Dictionary(SpeakLanguage.ENGLISH, WordList.of(listOf("beer"))))
        "233".forEach { stem.onKey(t9(it), 0) }
        assertEquals("Bee", stem.state.word)
        assertFalse(stem.state.unknown)
    }

    @Test
    fun cardKbTypesCharactersAndEnterSpeaks() {
        val composer = Composer(Dictionary(SpeakLanguage.ENGLISH, WordList.of(listOf("a"))))
        "Hi!x".forEach { composer.onKey(Key(KeySource.CARDKB, it.code, KeyAction.PRESSED), 0) }
        composer.onKey(Key(KeySource.CARDKB, Composer.CARDKB_BACKSPACE, KeyAction.PRESSED), 0)
        composer.onKey(Key(KeySource.CARDKB, 0xB5, KeyAction.PRESSED), 0) // arrow: ignored
        assertEquals("Hi!", composer.state.text)
        assertEquals(ComposeAction.Speak("Hi!"), composer.onKey(Key(KeySource.CARDKB, Composer.CARDKB_ENTER, KeyAction.PRESSED), 0))
        composer.onKey(Key(KeySource.CARDKB, Composer.CARDKB_ESCAPE, KeyAction.PRESSED), 0)
        assertEquals("", composer.state.full)
        assertEquals(ComposeAction.None, composer.onKey(Key(KeySource.CARDKB, Composer.CARDKB_ENTER, KeyAction.PRESSED), 0))
    }

    @Test
    fun learningSkipsKnownWordsAndForgetRemovesOnlyLearnedOnes() {
        val dictionary = Dictionary(SpeakLanguage.ENGLISH, WordList.of(listOf("home")))
        assertNull(dictionary.learn("Home"))
        assertNull(dictionary.learn("r2d2"))
        assertEquals("gome", dictionary.learn("Gome"))
        assertNull(dictionary.learn("gome"))
        assertEquals(listOf("gome", "home"), dictionary.candidates("4663"))
        dictionary.forget("gome")
        assertEquals(listOf("home"), dictionary.candidates("4663"))
        dictionary.forget("home")
        assertEquals(listOf("home"), dictionary.candidates("4663"))
    }

    @Test
    fun aDamagedOrEmptyListIsHandled() {
        val list = WordList.read("good 5\n\n   \n4you 3\nhome\nhome 1\n".byteInputStream())
        assertEquals(2, list.size)
        assertEquals(listOf("good", "home"), list.exact("4663"))
        assertEquals(true, runCatching { WordList.read("".byteInputStream()) }.isFailure)
    }

    @Test
    fun candidatePageFitsTheDisplay() {
        val composer = Composer(Dictionary(SpeakLanguage.ENGLISH, WordList.of(listOf("bees", "beds", "adds"))))
        composer.setText("Careful, there are ")
        "2337".forEach { composer.onKey(t9(it), 0) }
        composer.onKey(t9('*'), 5_000)
        val profile = DisplayProfile(21, 4)
        val page = CandidatePage.build(composer.state, profile)!!
        assertEquals(PageKind.CANDIDATES, page.kind)
        assertEquals("beds adds bees", page.lines.last())
        assertTrue(page.lines.size <= 4)
        assertTrue(page.lines.all { it.length <= 21 })
        assertTrue(page.lines.dropLast(1).joinToString(" ").endsWith("are beds"))
        assertNull(CandidatePage.build(composer.state, DisplayProfile(0, 0)))
        val oneRow = CandidatePage.build(composer.state, DisplayProfile(21, 1))!!
        assertEquals(listOf("beds adds bees"), oneRow.lines)
    }

    private fun t9(c: Char, action: KeyAction = KeyAction.PRESSED) = Key(KeySource.T9, c.code, action)
}
