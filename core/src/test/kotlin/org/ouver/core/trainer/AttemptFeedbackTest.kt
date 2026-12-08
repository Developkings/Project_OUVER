package org.ouver.core.trainer

import org.junit.Assert.assertEquals
import org.junit.Test

class AttemptFeedbackTest {
    private val en = SoundInventory.ENGLISH

    private fun m(onset: Onset, vot: Double? = null) =
        AttemptMeasures(true, onset, 100.0, null, vot, 0.0, null, null, 0.0, 200.0, null, null, -20.0, 400.0)

    private fun d(target: String?, produced: String?, vowelScored: Boolean = false, vowel: String? = "a", heard: Boolean = true) =
        Decision(target, "a", produced, vowel, consonantScored = target != null, vowelScored = vowelScored, heard = heard)

    @Test
    fun eachLineNamesWhatWasMeasured() {
        assertEquals(Measured.MATCH, AttemptFeedback.measured(en, d("d", "d"), m(Onset.STOP, 5.0)))
        assertEquals(Measured.NOT_HEARD, AttemptFeedback.measured(en, d("d", null, heard = false), m(Onset.NONE)))
        assertEquals(Measured.VOICE_AFTER_PUFF, AttemptFeedback.measured(en, d("d", "t"), m(Onset.STOP, 70.0)))
        assertEquals(Measured.VOICE_WITH_POP, AttemptFeedback.measured(en, d("t", "d"), m(Onset.STOP, 10.0)))
        assertEquals(Measured.VOICE_BEFORE_POP, AttemptFeedback.measured(en, d("t", "d"), m(Onset.STOP, -60.0)))
        assertEquals(Measured.VOICE_UNCLEAR, AttemptFeedback.measured(en, d("t", null), m(Onset.STOP, 30.0)))
        assertEquals(Measured.HISS_LOW, AttemptFeedback.measured(en, d("s", "sh"), m(Onset.FRICATIVE)))
        assertEquals(Measured.HISS_HIGH, AttemptFeedback.measured(en, d("sh", "s"), m(Onset.FRICATIVE)))
        assertEquals(Measured.HISS_VOICED, AttemptFeedback.measured(en, d("s", "z"), m(Onset.FRICATIVE)))
        assertEquals(Measured.HISS_VOICELESS, AttemptFeedback.measured(en, d("z", "s"), m(Onset.FRICATIVE)))
        assertEquals(Measured.HUM, AttemptFeedback.measured(en, d("d", "n"), m(Onset.NASAL)))
        assertEquals(Measured.NO_ONSET, AttemptFeedback.measured(en, d("d", null), m(Onset.NONE)))
        assertEquals(Measured.VOWEL_OTHER, AttemptFeedback.measured(en, d(null, null, vowelScored = true, vowel = "e"), m(Onset.NONE)))
        assertEquals(Measured.VOWEL_UNCLEAR, AttemptFeedback.measured(en, d(null, null, vowelScored = true, vowel = null), m(Onset.NONE)))
    }
}
