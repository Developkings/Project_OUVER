package org.ouver.core.output

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.ouver.core.voice.SpeakerLabel

class NewLineBuzzTest {
    private val a = SpeakerLabel.Letter(0)

    @Test
    fun aLineBuzzesOnceWhenItStartsNotWhileItGrows() {
        val buzz = NewLineBuzz()
        val results = listOf(
            buzz.onCaption("good", false, null, 0),
            buzz.onCaption("good morning", false, null, 200),
            buzz.onCaption("good morning", true, null, 400),
        )
        assertEquals(listOf(true, false, false), results)
    }

    @Test
    fun aLongLineStillBuzzesOnceWhenItGrowsPastTheQuietTime() {
        val buzz = NewLineBuzz(quietMs = 3_000)
        assertTrue(buzz.onCaption("so", false, a, 0))
        assertFalse(buzz.onCaption("so anyway", false, a, 4_000))
        assertFalse(buzz.onCaption("so anyway we went home", true, a, 8_000))
    }

    @Test
    fun aNewLineAfterTheQuietTimeBuzzesAndOneInsideItDoesNot() {
        val buzz = NewLineBuzz(quietMs = 3_000)
        assertTrue(buzz.onCaption("hello", true, a, 0))
        assertFalse(buzz.onCaption("how are you", true, a, 2_999))
        assertTrue(buzz.onCaption("are you there", true, a, 6_000))
    }

    @Test
    fun theWearersOwnLinesNeverBuzz() {
        val buzz = NewLineBuzz()
        listOf(SpeakerLabel.Wearer, SpeakerLabel.FromDictionary, SpeakerLabel.Typed).forEachIndexed { i, label ->
            assertFalse(label.toString(), buzz.onCaption("mine", true, label, i * 10_000L))
        }
        // Their lines took no quiet time: the next person's line still buzzes.
        assertTrue(buzz.onCaption("yours", true, a, 30_001))
    }

    @Test
    fun blankCaptionsNeverBuzzAndAFinalBlankClosesTheLine() {
        val buzz = NewLineBuzz()
        assertFalse(buzz.onCaption(" ", false, a, 0))
        assertTrue(buzz.onCaption("hi", false, a, 10))
        assertFalse(buzz.onCaption("", true, a, 20))
        assertTrue(buzz.onCaption("next", false, a, 5_000))
    }

    @Test
    fun resetForgetsTheOpenLineAndTheLastBuzz() {
        val buzz = NewLineBuzz()
        assertTrue(buzz.onCaption("hi", false, a, 0))
        buzz.reset()
        assertTrue(buzz.onCaption("hi again", false, a, 100))
    }
}
