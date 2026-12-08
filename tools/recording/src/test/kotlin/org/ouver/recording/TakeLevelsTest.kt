package org.ouver.recording

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class TakeLevelsTest {

    @Test
    fun barsFollowLoudnessAndPeakAtOne() {
        val quietThenLoud = ShortArray(400) { if (it < 200) 100 else 1000 }
        assertArrayEquals(floatArrayOf(0.1f, 1f), TakeLevels.bars(quietThenLoud, 2), 1e-6f)
        assertArrayEquals(FloatArray(3), TakeLevels.bars(ShortArray(300), 3), 0f)
        assertArrayEquals(FloatArray(4), TakeLevels.bars(ShortArray(0), 4), 0f)
        // More bars than samples still fills every bar.
        assertEquals(5, TakeLevels.bars(shortArrayOf(5, -5), 5).size)
    }

    @Test
    fun durationAndPromptShare() {
        assertEquals(1_400, TakeLevels.durationMs(22_400))
        assertEquals(1f, TakeLevels.promptShare(5))
        assertEquals(1f, TakeLevels.promptShare(7))
        assertEquals(7f / 9, TakeLevels.promptShare(9), 1e-6f)
        assertEquals(TakeLevels.MIN_PROMPT_SHARE, TakeLevels.promptShare(40))
    }
}
