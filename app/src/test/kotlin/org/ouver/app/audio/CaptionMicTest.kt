package org.ouver.app.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class CaptionMicTest {

    @Test
    fun phoneMicrophoneModeNeverUsesTheBoard() {
        // The guardrail: with the phone's microphone chosen, the board is never asked for audio.
        for (paired in listOf(false, true)) for (kept in listOf(false, true)) {
            assertEquals(CaptionMic.PHONE, CaptionMic.choose(boardMicOn = false, paired = paired, connectionKept = kept))
        }
    }

    @Test
    fun theBoardIsUsedOnlyWhenPairedAndKeptConnected() {
        assertEquals(CaptionMic.BOARD, CaptionMic.choose(boardMicOn = true, paired = true, connectionKept = true))
        assertEquals(CaptionMic.PHONE, CaptionMic.choose(boardMicOn = true, paired = false, connectionKept = false))
        assertEquals(CaptionMic.PHONE, CaptionMic.choose(boardMicOn = true, paired = true, connectionKept = false))
    }
}
