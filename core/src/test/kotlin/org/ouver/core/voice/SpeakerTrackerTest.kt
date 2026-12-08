package org.ouver.core.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.ouver.core.history.HistoryRules
import org.ouver.core.speech.Caption
import org.ouver.core.speech.Transcript
import org.ouver.core.speech.VoskResultParser

class SpeakerTrackerTest {

    private fun held(voice: String, i: Int) = VoiceFixtures.of(voice, "held")[i].vector
    private fun final(voice: FloatArray?) = Caption("words", isFinal = true, timeMs = 0, voice = voice)

    @Test
    fun alternatingUnknownVoicesBecomeSpeakerAAndB() {
        val groups = SpeakerGroups()
        val got = (0 until 3).flatMap { listOf(groups.assign(held("zira", it)), groups.assign(held("george", it))) }
        assertEquals(listOf(0, 1, 0, 1, 0, 1), got)
    }

    @Test
    fun everyDistinctVoiceGetsItsOwnLetter() {
        val groups = SpeakerGroups()
        val clear = listOf("zira", "george", "deep")
        val first = clear.map { groups.assign(held(it, 0)) }
        assertEquals(listOf(0, 1, 2), first)
        val again = clear.map { groups.assign(held(it, 2)) }
        assertEquals(first, again)
    }

    @Test
    fun aVoiceCloseToAGroupIsNeverGivenThatGroupsLetter() {
        // Hazel's sentences score up to 0.66 with Zira's: no letter, or a new one, never Zira's.
        for (i in 0 until 3) {
            val groups = SpeakerGroups()
            assertEquals(0, groups.assign(held("zira", i)))
            for (j in 0 until 3) assertTrue(groups.assign(held("hazel", j)) != 0)
        }
    }

    @Test
    fun lettersRunOutAfterZ() {
        val groups = SpeakerGroups()
        // Unit vectors on separate axes are unrelated voices.
        for (i in 0 until VoiceRules.MAX_GROUPS) assertEquals(i, groups.assign(axis(i)))
        assertNull(groups.assign(axis(VoiceRules.MAX_GROUPS)))
    }

    @Test
    fun wearerIsHiddenOnlyWhenTheSettingIsOn() {
        val wearer = VoiceFixtures.profile(9, "deep", isWearer = true)
        val on = SpeakerTracker(listOf(wearer), VoiceSettings(hideWearer = true))
        for (i in 0 until 3) assertEquals(SpeakerDecision.Wearer, on.decide(final(held("deep", i)), 0))
        assertEquals(SpeakerDecision.Show(null), on.decide(final(held("george", 0)), 0))

        val off = SpeakerTracker(listOf(wearer), VoiceSettings(showChanges = true))
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Wearer), off.decide(final(held("deep", 0)), 0))
    }

    /** M04d Done when 2: hide off and changes on, the wearer is labelled as the wearer and others keep A, B. */
    @Test
    fun withHideOffTheWearerGetsTheirOwnLabelNeverALetter() {
        val t = SpeakerTracker(listOf(VoiceFixtures.profile(9, "deep", isWearer = true)), VoiceSettings(showChanges = true))
        val got = (0 until 3).flatMap { i -> listOf("deep", "zira", "george").map { t.decide(final(held(it, i)), 0) } }
        val wearer = SpeakerDecision.Show(SpeakerLabel.Wearer)
        val a = SpeakerDecision.Show(SpeakerLabel.Letter(0))
        val b = SpeakerDecision.Show(SpeakerLabel.Letter(1))
        assertEquals(List(3) { listOf(wearer, a, b) }.flatten(), got)
    }

    /** M04d item 1: who said a partial is known only at the sentence's end, so with hiding on partials are held. */
    @Test
    fun partialsAreHeldWhileTheWearersSpeechIsHidden() {
        val wearer = VoiceFixtures.profile(9, "deep", isWearer = true)
        val partial = Caption("bre", isFinal = false, timeMs = 0)
        assertEquals(SpeakerDecision.Hold, SpeakerTracker(listOf(wearer), VoiceSettings(hideWearer = true)).decide(partial, 0))
        assertEquals(SpeakerDecision.Hold, SpeakerTracker(listOf(wearer), VoiceSettings(hideWearer = true, showChanges = true)).decide(partial, 0))
        // Hiding off, or no wearer recorded to hide: partials show as before.
        assertEquals(SpeakerDecision.Show(null), SpeakerTracker(listOf(wearer), VoiceSettings(showChanges = true)).decide(partial, 0))
        assertEquals(SpeakerDecision.Show(null), SpeakerTracker(emptyList(), VoiceSettings(hideWearer = true)).decide(partial, 0))
    }

    /** M04d Done when 4: a tracker made again mid-conversation (a setting changed, a voice added) keeps the letters. */
    @Test
    fun aRebuiltTrackerKeepsTheLettersOfTheConversation() {
        val conversation = SpeakerConversation()
        val first = SpeakerTracker(emptyList(), VoiceSettings(showChanges = true), conversation)
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Letter(0)), first.decide(final(held("zira", 0)), 0))
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Letter(1)), first.decide(final(held("george", 0)), 1_000))
        // A known voice is added and names turned on: a new tracker, the same conversation.
        val hazel = VoiceFixtures.profile(4, "hazel")
        val second = SpeakerTracker(listOf(hazel), VoiceSettings(showChanges = true, showNames = true), conversation)
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Letter(1)), second.decide(final(held("george", 1)), 2_000))
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Letter(0)), second.decide(final(held("zira", 1)), 3_000))
        // A long pause still starts a new conversation, even across a rebuild.
        val third = SpeakerTracker(emptyList(), VoiceSettings(showChanges = true), conversation)
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Letter(0)), third.decide(final(held("george", 2)), 3_000 + HistoryRules.CONVERSATION_GAP_MS + 1))
    }

    @Test
    fun knownPeopleAreNamedInTheirColourOnlyWithShowNames() {
        val ana = VoiceFixtures.profile(4, "hazel")
        val colour = 0xFFC7B2FF.toInt()
        val named = SpeakerTracker(listOf(ana), VoiceSettings(showNames = true)) { colour }
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Named(4, "hazel", colour)), named.decide(final(held("hazel", 1)), 0))

        // Names off, changes on: the same voice is just a letter.
        val letters = SpeakerTracker(listOf(ana), VoiceSettings(showChanges = true))
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Letter(0)), letters.decide(final(held("hazel", 1)), 0))
    }

    @Test
    fun allSettingsOffShowsEveryLineWithoutALabel() {
        val t = SpeakerTracker(listOf(VoiceFixtures.profile(1, "zira", isWearer = true)), VoiceSettings())
        assertEquals(SpeakerDecision.Show(null), t.decide(final(held("zira", 0)), 0))
    }

    @Test
    fun aSentenceTooShortGetsNoLabel() {
        val t = SpeakerTracker(listOf(VoiceFixtures.profile(1, "zira")), VoiceSettings(showChanges = true, showNames = true))
        // The engine gives no vector for a short sentence: VoskResultParser.voice returns null.
        val json = """{"spk":[${List(128) { "0.1" }.joinToString(",")}],"spk_frames":51,"text":"yes"}"""
        assertNull(VoskResultParser.voice(json, VoiceRules.MIN_FRAMES))
        assertEquals(SpeakerDecision.Show(null), t.decide(final(null), 0))
    }

    @Test
    fun partialCaptionsAreNeverLabelled() {
        val t = SpeakerTracker(emptyList(), VoiceSettings(showChanges = true))
        val partial = Caption("wor", isFinal = false, timeMs = 0, voice = held("zira", 0))
        assertEquals(SpeakerDecision.Show(null), t.decide(partial, 0))
    }

    @Test
    fun aDeletedProfileIsNoLongerNamed() {
        val rui = VoiceFixtures.profile(7, "george")
        val before = SpeakerTracker(listOf(rui), VoiceSettings(showChanges = true, showNames = true))
        assertTrue(before.decide(final(held("george", 0)), 0).let { it is SpeakerDecision.Show && it.label is SpeakerLabel.Named })
        // Deleted mid-caption: the service builds a new tracker from the remaining profiles.
        val after = SpeakerTracker(emptyList(), VoiceSettings(showChanges = true, showNames = true))
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Letter(0)), after.decide(final(held("george", 1)), 0))
    }

    @Test
    fun aLongPauseStartsANewConversationFromA() {
        val t = SpeakerTracker(emptyList(), VoiceSettings(showChanges = true))
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Letter(0)), t.decide(final(held("zira", 0)), 0))
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Letter(1)), t.decide(final(held("george", 0)), 1_000))
        val later = 1_000 + HistoryRules.CONVERSATION_GAP_MS + 1
        assertEquals(SpeakerDecision.Show(SpeakerLabel.Letter(0)), t.decide(final(held("george", 1)), later))
    }

    @Test
    fun enrolmentKeepsOnlyLongSentencesAndSavesNothingEarly() {
        val e = Enrolment()
        assertEquals(Enrolment.Step.TOO_SHORT, e.add(null))
        assertEquals(0, e.count)
        val vectors = VoiceFixtures.of("zira", "enrol").map { it.vector }
        assertEquals(Enrolment.Step.KEPT, e.add(vectors[0]))
        assertEquals(Enrolment.Step.KEPT, e.add(vectors[1]))
        assertNull("cancelled half way: nothing to save", e.result())
        assertEquals(Enrolment.Step.TOO_SHORT, e.add(null))
        assertEquals(Enrolment.Step.KEPT, e.add(vectors[2]))
        assertEquals(Enrolment.Step.DONE, e.add(vectors[3]))
        assertEquals(Enrolment.Step.DONE, e.add(vectors[0]))
        val result = e.result()!!
        assertEquals(4, result.size)
        // The enrolled profile recognises its own held-out sentences.
        val p = VoiceProfile(1, "zira", false, result)
        for (i in 0 until 3) assertTrue(VoiceMatcher(listOf(p)).match(held("zira", i)) is VoiceMatch.Known)
    }

    @Test
    fun labelsSurviveTheHistoryColumn() {
        val labels = listOf(
            SpeakerLabel.Letter(0),
            SpeakerLabel.Letter(25),
            SpeakerLabel.Named(12, "Grandma: Marta", 0xFF9BE0A0.toInt()),
            SpeakerLabel.Named(3, "", -1),
            SpeakerLabel.Wearer,
        )
        for (l in labels) assertEquals(l, SpeakerLabel.decode(l.encode()))
        for (bad in listOf(null, "", "x", "l:", "l:26", "l:-1", "n:1:2", "n:a:1:x", "n:1:b:x", "w:x")) {
            assertNull(bad, SpeakerLabel.decode(bad))
        }
        assertEquals('A', SpeakerLabel.Letter(0).letter)
        assertEquals('Z', SpeakerLabel.Letter(25).letter)
    }

    @Test
    fun transcriptKeepsSpeakersBesideTheirLines() {
        var t = Transcript()
        t = t.with(Caption("one", true, 0), speaker = SpeakerLabel.Letter(0))
        t = t.with(Caption("two", true, 0))
        t = t.with(Caption("thr", false, 0)).withoutPending()
        t = t.with(Caption("three", true, 0), speaker = SpeakerLabel.Letter(1))
        assertEquals(listOf("one", "two", "three"), t.lines)
        assertEquals(listOf(SpeakerLabel.Letter(0), null, SpeakerLabel.Letter(1)), t.speakers)
        assertEquals("", t.pending)
        // Trimming keeps the two lists aligned.
        val trimmed = t.with(Caption("four", true, 0), maxLines = 2, speaker = SpeakerLabel.Letter(0))
        assertEquals(listOf("three", "four"), trimmed.lines)
        assertEquals(listOf(SpeakerLabel.Letter(1), SpeakerLabel.Letter(0)), trimmed.speakers)
        // A transcript made before speakers existed still lines up.
        val old = Transcript(lines = listOf("a", "b")).with(Caption("c", true, 0), speaker = SpeakerLabel.Letter(2))
        assertEquals(listOf(null, null, SpeakerLabel.Letter(2)), old.speakers)
        assertNull(old.speakerOf(5))
    }

    @Test
    fun parserReadsTheSpeakerVectorOrNothing() {
        val v = List(128) { (it - 64) / 100f }
        val json = """{"result":[],"spk":[${v.joinToString(",")}],"spk_frames":282,"text":"hello"}"""
        val got = VoskResultParser.voice(json, VoiceRules.MIN_FRAMES)!!
        assertEquals(128, got.size)
        assertEquals(v[3], got[3], 1e-6f)
        assertNull(VoskResultParser.voice("""{"text":"hello"}""", VoiceRules.MIN_FRAMES))
        assertNull(VoskResultParser.voice("""{"spk":[1,2,"x"],"spk_frames":300}""", VoiceRules.MIN_FRAMES))
        assertNull(VoskResultParser.voice("""{"spk":[1,2,3""", VoiceRules.MIN_FRAMES))
        assertNull(VoskResultParser.voice("""{"spk":[],"spk_frames":300}""", VoiceRules.MIN_FRAMES))
        assertNull(VoskResultParser.voice("""{"spk":[1,2],"spk_frames":"many"}""", VoiceRules.MIN_FRAMES))
    }

    @Test
    fun captionTextLeavesOutWordsAndVoice() {
        val c = Caption("secret words", true, 5, held("zira", 0))
        assertTrue(!c.toString().contains("secret"))
        assertTrue(!c.toString().contains(held("zira", 0)[0].toString()))
        assertEquals(c, Caption("secret words", true, 5, held("zira", 0).copyOf()))
    }

    private fun axis(i: Int) = FloatArray(128).also { it[i] = 1f }
}
