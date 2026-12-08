package org.ouver.app.voice

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.AppGraph
import org.ouver.app.service.CaptionService
import org.ouver.app.service.CaptionSession
import org.ouver.app.service.SessionPhase
import org.ouver.app.service.SessionState
import org.ouver.app.service.TestAudio
import org.ouver.app.speech.VoiceFixtures
import org.ouver.app.ui.MainActivity
import org.ouver.core.audio.WavWriter
import org.ouver.core.speech.AudioClip
import org.ouver.core.speech.Language
import org.ouver.core.voice.SpeakerLabel
import org.ouver.core.voice.VoiceSettings
import java.io.File
import java.util.Collections

/**
 * M04c Done when 2 and 3, through the real caption service: a recording plays instead of the
 * microphone (TestAudio, once), and the test reads what the captions screen and the history got.
 */
@RunWith(AndroidJUnit4::class)
class VoiceCaptionTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val testContext = instrumentation.context
    private val settings get() = AppGraph.settings(app)
    private val store get() = AppGraph.voices(app)

    @Before
    fun setUp() = runBlocking {
        VoiceFixtures.installModels(app)
        val needed = listOfNotNull(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS.takeIf { Build.VERSION.SDK_INT >= 33 })
        needed.forEach { instrumentation.uiAutomation.grantRuntimePermission(app.packageName, it) }
        settings.setCallMe(settings.callMe.value.copy(enabled = false))
        assertTrue(AppGraph.history(app).clear())
        clearVoices()
    }

    @After
    fun tearDown() = runBlocking {
        CaptionService.stop(app)
        settings.setVoice(VoiceSettings())
        clearVoices()
    }

    @Test
    fun twoAlternatingSpeakersGiveExactlyTheExpectedChanges() = runBlocking {
        settings.setVoice(VoiceSettings(showChanges = true))
        val order = listOf("zira-h1", "george-h2", "zira-h3", "george-h1", "zira-h2", "george-h3")
        val before = CaptionSession.state.value.transcript.lines.size

        val s = runCaptions(VoiceFixtures.conversation(testContext, order.map { "$it.wav" }))

        val shown = s.transcript.lines.drop(before)
        val labels = s.transcript.speakers.drop(before)
        assertEquals("one line per sentence: $shown", order.size, shown.size)
        assertEquals(listOf(0, 1, 0, 1, 0, 1).map { SpeakerLabel.Letter(it) }, labels)
        assertEquals(5, labels.zipWithNext().count { (a, b) -> a != b })
        // The history keeps the same labels in its speaker column.
        val kept = historyTail(order.size).map { SpeakerLabel.decode(it.speaker) }
        assertEquals(labels, kept)
    }

    @Test
    fun theWearersSentencesLeaveTheCaptionsForWearerSpeech() = runBlocking {
        enrolWearer("deep")
        settings.setVoice(VoiceSettings(hideWearer = true))
        val clips = Collections.synchronizedList(mutableListOf<AudioClip>())
        val collector = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) { WearerSpeech.clips.collect { clips += it } }
        val countBefore = WearerSpeech.count
        val before = CaptionSession.state.value.transcript.lines.size
        // The wearer and George take turns, each with sentences the other never says.
        val order = listOf("deep-h1", "george-e1", "deep-h2", "george-e2", "deep-h3", "george-e3")

        val s = runCaptions(VoiceFixtures.conversation(testContext, order.map { "$it.wav" }))
        collector.cancel()

        val shown = s.transcript.lines.drop(before).map { it.lowercase() }
        assertEquals("only George's sentences are captioned: $shown", GEORGE_WORDS.size, shown.size)
        GEORGE_WORDS.forEachIndexed { i, word -> assertTrue("line $i lacks '$word': $shown", word in shown[i]) }
        WEARER_WORDS.forEach { word -> assertTrue("the wearer's '$word' was captioned: $shown", shown.none { word in it }) }
        assertEquals("nothing is labelled with hide-wearer alone", listOf(null, null, null), s.transcript.speakers.drop(before))
        assertTrue("wearer lines in the history", historyTail(GEORGE_WORDS.size).none { line -> WEARER_WORDS.any { it in line.text.lowercase() } })

        assertEquals("sentences handed to WearerSpeech", WEARER_WORDS.size.toLong(), WearerSpeech.count - countBefore)
        assertEquals(WEARER_WORDS.size, clips.size)
        clips.forEach { assertTrue("a clip of ${it.durationMs} ms is not a whole sentence", it.durationMs >= MIN_SENTENCE_MS) }
    }

    /**
     * M04d Done when 1: with hiding on, no caption state shown during the run (live partial line or
     * settled line) ever holds a word of the wearer's sentences.
     */
    @Test
    fun noWordOfTheWearerIsEverShownNotEvenAsAPartial() = runBlocking {
        enrolWearer("deep")
        settings.setVoice(VoiceSettings(hideWearer = true, showChanges = true))
        // Unconfined: the collector runs inside each state change, so no state is skipped. Earlier
        // tests' lines stay in the transcript, so only the live line and each newly settled line count.
        val seen = Collections.synchronizedList(mutableListOf<String>())
        val partials = Collections.synchronizedList(mutableListOf<String>())
        var finals = CaptionSession.state.value.finalCount
        val watcher = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            CaptionSession.state.collect { s ->
                if (s.transcript.pending.isNotEmpty()) {
                    partials += s.transcript.pending
                    seen += s.transcript.pending.lowercase()
                }
                if (s.finalCount > finals) s.transcript.lines.lastOrNull()?.let { seen += it.lowercase() }
                finals = s.finalCount
            }
        }
        val order = listOf("deep-h1", "george-e1", "deep-h2", "george-e2", "deep-h3", "george-e3")

        val s = runCaptions(VoiceFixtures.conversation(testContext, order.map { "$it.wav" }))
        watcher.cancel()

        assertTrue("states were seen", seen.size > 1)
        WEARER_WORDS.forEach { word ->
            val leaked = seen.firstOrNull { word in it }
            assertNull("the wearer's '$word' was shown: $leaked", leaked)
        }
        assertEquals("no live line while hiding is on: $partials", emptyList<String>(), partials)
        // George is still captioned, sentence by sentence.
        val shown = s.transcript.lines.takeLast(GEORGE_WORDS.size).map { it.lowercase() }
        GEORGE_WORDS.forEachIndexed { i, word -> assertTrue("line $i lacks '$word': $shown", word in shown[i]) }
    }

    /** Records [voice]'s four enrolment sentences as the wearer, through the app's enroller. */
    private suspend fun enrolWearer(voice: String) {
        val enroller = AppGraph.enroller(app)
        val audio = VoiceFixtures.conversation(testContext, (1..4).map { "$voice-e$it.wav" })
        val started = withContext(Dispatchers.Main) { enroller.startWearer(WEARER_COLOR, Language.ENGLISH, VoiceFixtures.source(audio)) }
        assertTrue("enrolment did not start", started)
        val end = withTimeout(RUN_TIMEOUT_MS) { enroller.state.first { it is EnrolState.Saved || it is EnrolState.Failed } }
        assertTrue("enrolment failed", end is EnrolState.Saved)
        withContext(Dispatchers.Main) { enroller.dismiss() }
        withTimeout(TIMEOUT_MS) { store.voices.first { list -> list.any { it.isWearer } } }
    }

    /** Plays [samples] once through CaptionService, with the app in front, and waits for the run to end. */
    private suspend fun runCaptions(samples: ShortArray): SessionState {
        val name = "voice-test.wav"
        File(app.filesDir, name).writeBytes(WavWriter.toBytes(samples))
        ActivityScenario.launch(MainActivity::class.java).use {
            val intent = Intent(app, CaptionService::class.java)
                .putExtra(CaptionService.EXTRA_LANGUAGE, Language.ENGLISH.tag)
                .putExtra(TestAudio.EXTRA_TEST_WAV, name)
                .putExtra(TestAudio.EXTRA_TEST_WAV_ONCE, true)
            withContext(Dispatchers.Main) { ContextCompat.startForegroundService(app, intent) }
            try {
                withTimeout(RUN_TIMEOUT_MS) {
                    CaptionSession.state.first { it.phase == SessionPhase.LISTENING }
                    CaptionSession.state.first { it.phase == SessionPhase.IDLE }
                }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                throw AssertionError("the run did not end: ${CaptionSession.state.value.phase}, error ${CaptionSession.state.value.error}", e)
            }
        }
        val s = CaptionSession.state.value
        assertNull("captions failed", s.error)
        return s
    }

    /** The newest [n] history lines, once the service's writes have landed. */
    private suspend fun historyTail(n: Int): List<org.ouver.core.history.HistoryLine> {
        val history = AppGraph.history(app)
        var lines = emptyList<org.ouver.core.history.HistoryLine>()
        withTimeout(TIMEOUT_MS) {
            while (true) {
                lines = history.conversations().first().flatMap { it.lines }
                if (lines.size >= n) break
                delay(STEP_MS)
            }
        }
        return lines.takeLast(n)
    }

    private suspend fun clearVoices() {
        withTimeout(TIMEOUT_MS) { store.loaded.first { it } }
        store.voices.value.forEach { assertTrue(store.delete(it.id)) }
        assertEquals(0, store.vectorCount())
    }

    private companion object {
        /** A word of each of George's sentences (e1, e2, e3), in order. */
        val GEORGE_WORDS = listOf("weather", "window", "brother")
        /** A word of each of the wearer's sentences (h1, h2, h3). */
        val WEARER_WORDS = listOf("bread", "train", "kitchen")
        const val WEARER_COLOR = 0xFF5EE0C8.toInt()
        const val MIN_SENTENCE_MS = 1_500L
        const val RUN_TIMEOUT_MS = 180_000L
        const val TIMEOUT_MS = 10_000L
        const val STEP_MS = 50L
    }
}
