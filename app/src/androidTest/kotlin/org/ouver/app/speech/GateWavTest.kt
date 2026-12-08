package org.ouver.app.speech

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.model.HttpsFetcher
import org.ouver.core.speech.AudioSource
import org.ouver.core.audio.GatedAudioSource
import org.ouver.core.audio.LoudnessGate
import org.ouver.core.audio.WavAudioSource
import org.ouver.core.audio.WavReader
import org.ouver.core.audio.WavWriter
import org.ouver.core.model.InstallResult
import org.ouver.core.model.ModelCatalog
import org.ouver.core.model.ModelInstaller
import org.ouver.core.speech.Caption
import org.ouver.core.speech.Language
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Collections
import kotlin.random.Random

/**
 * M04b Done when 3: 5 s of quiet room, then speech, through the loudness gate into Vosk. The gate
 * must hold the quiet back, open for the speech, and keep its first word (the pre-roll).
 */
@RunWith(AndroidJUnit4::class)
class GateWavTest {

    private val appContext = InstrumentationRegistry.getInstrumentation().targetContext
    private val testContext = InstrumentationRegistry.getInstrumentation().context

    @Test
    fun silenceThenSpeechOpensTheGateAndKeepsTheFirstWord() = runBlocking {
        val installer = ModelInstaller(File(appContext.filesDir, "models"), HttpsFetcher)
        if (!installer.isInstalled(Language.ENGLISH)) {
            val result = withTimeout(INSTALL_TIMEOUT_MS) {
                withContext(Dispatchers.IO) { installer.install(ModelCatalog.forLanguage(Language.ENGLISH)) }
            }
            assertTrue("model install failed: $result", result is InstallResult.Installed)
        }

        val speech = testContext.assets.open(SPEECH).use { WavReader.readSamples(it) }
        val wav = WavWriter.toBytes(quietRoom(SILENCE_MS, floorOf(speech)) + speech)

        var gate: LoudnessGate? = null
        val source = GatedAudioSource(WavAudioSource { ByteArrayInputStream(wav) }) { gate = it }
        val engine = VoskSpeechEngine { if (installer.isInstalled(it)) installer.modelDir(it) else null }
        val captions = Collections.synchronizedList(mutableListOf<Caption>())
        val collector = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
            engine.results.collect { captions += it }
        }
        engine.start(source, Language.ENGLISH)
        withTimeout(RUN_TIMEOUT_MS) { engine.state.first { it == VoskSpeechEngine.State.IDLE } }
        collector.cancel()
        engine.close()

        assertNull("engine failed: ${engine.failure.value}", engine.failure.value)
        val g = gate ?: error("the gate was never made")
        val silenceSamples = SILENCE_MS * AudioSource.SAMPLE_RATE_HZ / 1000L
        val preRoll = PRE_ROLL_LIMIT_MS * AudioSource.SAMPLE_RATE_HZ / 1000L
        assertTrue("the gate passed the quiet room (first sample ${g.firstPassedSample})", g.firstPassedSample >= silenceSamples - preRoll)
        assertTrue("the gate opened late (first sample ${g.firstPassedSample})", g.firstPassedSample <= silenceSamples + ONSET_LIMIT_MS * AudioSource.SAMPLE_RATE_HZ / 1000L)
        assertTrue("the gate passed everything (${g.samplesOut} of ${g.samplesIn})", g.samplesOut <= g.samplesIn - silenceSamples + preRoll)
        // The pre-roll: what was passed starts well before the first loud sound, not where the gate opened.
        val onset = silenceSamples + onsetOf(speech)
        val lead = LEAD_MIN_MS * AudioSource.SAMPLE_RATE_HZ / 1000L
        assertTrue("no pre-roll: first sample ${g.firstPassedSample}, speech onset $onset", g.firstPassedSample <= onset - lead)

        val heard = captions.filter { it.isFinal }.joinToString(" ") { it.text }.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        assertTrue("nothing was recognised", heard.isNotEmpty())
        assertEquals("the first word was lost: $heard", "one", heard.first())
    }

    /**
     * The recording's own background level, as the peak of even noise with the same loudness as its
     * first 100 ms. A quieter room would open the gate on the recording's hiss, not on the first word.
     */
    private fun floorOf(speech: ShortArray): Int {
        val lead = speech.copyOfRange(0, AudioSource.SAMPLE_RATE_HZ / 10)
        val rms = kotlin.math.sqrt(lead.sumOf { it.toDouble() * it } / lead.size)
        return (rms * kotlin.math.sqrt(3.0)).toInt()
    }

    /** A quiet room: random noise up to [peak], the same every run. */
    private fun quietRoom(ms: Int, peak: Int): ShortArray {
        val random = Random(SEED)
        return ShortArray(ms * AudioSource.SAMPLE_RATE_HZ / 1000) { (random.nextInt(-peak, peak + 1)).toShort() }
    }

    /** The first sample of the first word: a 10 ms block far louder than the quiet room. */
    private fun onsetOf(speech: ShortArray): Long {
        val block = AudioSource.SAMPLE_RATE_HZ / 100
        for (start in speech.indices step block) {
            val end = minOf(start + block, speech.size)
            if ((start until end).any { kotlin.math.abs(speech[it].toInt()) > ONSET_LEVEL }) return start.toLong()
        }
        error("the speech recording is silent")
    }

    private companion object {
        const val SPEECH = "10001-90210-01803.wav"
        /** A peak this high is speech, several times the recording's background. */
        const val ONSET_LEVEL = 600
        /** With a 600 ms pre-roll the passed audio starts at least this long before the first word. */
        const val LEAD_MIN_MS = 300
        const val SILENCE_MS = 5_000
        /** The gate keeps 600 ms before it opens; allow that much either side of the speech start. */
        const val PRE_ROLL_LIMIT_MS = 600
        /** The recording starts with a short pause before the first word. */
        const val ONSET_LIMIT_MS = 2_000L
        const val SEED = 4
        const val INSTALL_TIMEOUT_MS = 600_000L
        const val RUN_TIMEOUT_MS = 120_000L
    }
}
