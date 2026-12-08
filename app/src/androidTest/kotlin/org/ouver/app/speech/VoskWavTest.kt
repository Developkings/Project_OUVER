package org.ouver.app.speech

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.model.HttpsFetcher
import org.ouver.core.audio.WavAudioSource
import org.ouver.core.model.InstallResult
import org.ouver.core.model.ModelCatalog
import org.ouver.core.model.ModelInstaller
import org.ouver.core.speech.Caption
import org.ouver.core.speech.Language
import java.io.File
import java.util.Collections

/**
 * Feeds the demo recording through [WavAudioSource] into the Vosk engine (M01 Done when 3).
 * The English model is downloaded on the first run, through the same checked install as the app.
 */
@RunWith(AndroidJUnit4::class)
class VoskWavTest {

    private val appContext = InstrumentationRegistry.getInstrumentation().targetContext
    private val testContext = InstrumentationRegistry.getInstrumentation().context

    // What vosk-model-small-en-us-0.15 hears in tests/fixtures/audio/10001-90210-01803.wav. The speaker
    // says "one zero zero zero one nine oh two one oh zero one eight zero three"; the small model
    // mishears the middle the same way every time, as in Vosk's own demo. A changed model or a fault
    // in the audio path changes this text.
    private val expected = "one zero zero zero one nah no to i know zero one eight zero three"

    @Test
    fun wavThroughAudioSourceGivesExpectedWords() = runBlocking {
        val installer = ModelInstaller(File(appContext.filesDir, "models"), HttpsFetcher)
        if (!installer.isInstalled(Language.ENGLISH)) {
            val result = withTimeout(600_000) {
                launchInstall(installer)
            }
            assertTrue("model install failed: $result", result is InstallResult.Installed)
        }

        val engine = VoskSpeechEngine { if (installer.isInstalled(it)) installer.modelDir(it) else null }
        val captions = Collections.synchronizedList(mutableListOf<Caption>())
        val collector = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
            engine.results.collect { captions += it }
        }
        val source = WavAudioSource { testContext.assets.open("10001-90210-01803.wav") }
        engine.start(source, Language.ENGLISH)
        withTimeout(120_000) { engine.state.first { it == VoskSpeechEngine.State.IDLE } }
        collector.cancel()
        engine.close()

        assertNull("engine failed: ${engine.failure.value}", engine.failure.value)
        val heard = captions.filter { it.isFinal }.joinToString(" ") { it.text }
        assertEquals(expected, normalise(heard))
        // Times count audio, so they only grow.
        assertEquals(captions.map { it.timeMs }.sorted(), captions.map { it.timeMs })
    }

    private suspend fun launchInstall(installer: ModelInstaller): InstallResult =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            installer.install(ModelCatalog.forLanguage(Language.ENGLISH))
        }

    private fun normalise(text: String) =
        text.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
}
