package org.ouver.app.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.ouver.core.speech.AudioClip
import org.ouver.core.speech.Caption
import org.ouver.core.voice.SpeakerDecision
import org.ouver.core.voice.SpeakerLabel
import org.ouver.core.voice.VoiceProfile
import org.ouver.core.voice.VoiceRules
import org.ouver.core.voice.VoiceSettings

/** The caption service's voice routing: settings, the wearer's audio, and a voice deleted mid-captions. */
class VoiceRouterTest {

    /** A voice pointing mostly along axis [axis], with a small spread per sentence. */
    private fun voice(axis: Int, spread: Int = 0) = FloatArray(DIM) { i ->
        when (i) {
            axis -> 1f
            (axis + 1 + spread) % DIM -> 0.05f
            else -> 0f
        }
    }

    private fun known(id: Long, name: String, axis: Int, wearer: Boolean = false) =
        KnownVoice(VoiceProfile(id, name, wearer, List(VoiceRules.ENROL_VECTORS) { voice(axis, it) }), color = COLOR + id.toInt(), createdMs = 0)

    private fun final(axis: Int, timeMs: Long = 1_000) = Caption("said", isFinal = true, timeMs = timeMs, voice = voice(axis, spread = 7))

    @Test
    fun aVoiceDeletedWhileCaptionsRunIsNeverNamedAgain() {
        val router = VoiceRouter(takeClip = { null })
        val ana = known(1, "Ana", axis = 0)
        router.update(listOf(ana), VoiceSettings(showNames = true))
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Named(1, "Ana", ana.color)), router.route(final(0), 0))

        router.update(emptyList(), VoiceSettings(showNames = true))
        assertEquals(SpeakerDecision.Show(null), router.route(final(0), 1))
    }

    @Test
    fun theWearersSentenceGoesToWearerSpeechWithItsAudio() {
        val taken = mutableListOf<Long>()
        val heard = mutableListOf<AudioClip>()
        val router = VoiceRouter(takeClip = { end -> taken += end; AudioClip(ShortArray(CLIP), end) }, wearer = { heard += it })
        router.update(listOf(known(1, "", axis = 2, wearer = true)), VoiceSettings(hideWearer = true))

        assertEquals(SpeakerDecision.Wearer, router.route(final(2, timeMs = 4_200), 0))
        assertEquals(listOf(4_200L), taken)
        assertEquals(1, heard.size)
        // Somebody else is shown, and their audio is not taken.
        assertEquals(SpeakerDecision.Show(null), router.route(final(5, timeMs = 9_000), 1))
        assertEquals(listOf(4_200L), taken)
    }

    @Test
    fun withEverySettingOffNothingIsMatchedOrTaken() {
        var takes = 0
        val router = VoiceRouter(takeClip = { takes++; null }, wearer = { error("nothing goes to WearerSpeech") })
        router.update(listOf(known(1, "", axis = 2, wearer = true), known(2, "Ana", axis = 0)), VoiceSettings())
        assertEquals(SpeakerDecision.Show(null), router.route(final(2), 0))
        assertEquals(SpeakerDecision.Show(null), router.route(final(0), 1))
        assertEquals(0, takes)
    }

    @Test
    fun theWearerIsShownWhenHideIsOffAndANameIsShownOnlyWhenAsked() {
        val router = VoiceRouter(takeClip = { error("no audio is kept") }, wearer = { error("nothing goes to WearerSpeech") })
        val voices = listOf(known(1, "", axis = 2, wearer = true), known(2, "Ana", axis = 0))
        router.update(voices, VoiceSettings(showChanges = true))
        val wearer = router.route(final(2), 0)
        val ana = router.route(final(0), 1)
        // M04d: the wearer is labelled as the wearer, never a letter (no audio is taken).
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Wearer), wearer)
        // Without "show names" Ana is an unknown voice, lettered like anyone else.
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Letter(0)), ana)
    }

    /** M04d Done when 4: the router makes its tracker again on every change, and the letters stay. */
    @Test
    fun lettersStayWhenASettingChangesOrAVoiceIsAdded() {
        val router = VoiceRouter(takeClip = { null })
        router.update(emptyList(), VoiceSettings(showChanges = true))
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Letter(0)), router.route(final(3), 0))
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Letter(1)), router.route(final(5), 1))
        // A person is added and names turned on mid-conversation.
        val ana = known(1, "Ana", axis = 0)
        router.update(listOf(ana), VoiceSettings(showChanges = true, showNames = true))
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Letter(1)), router.route(final(5), 2))
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Named(1, "Ana", ana.color)), router.route(final(0), 3))
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Letter(0)), router.route(final(3), 4))
        // All settings off, then on again: still the same conversation.
        router.update(listOf(ana), VoiceSettings())
        router.update(listOf(ana), VoiceSettings(showChanges = true))
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Letter(1)), router.route(final(5), 5))
    }

    private companion object {
        const val DIM = 16
        const val CLIP = 3_200
        const val COLOR = 0xFF000000.toInt()
    }
}
