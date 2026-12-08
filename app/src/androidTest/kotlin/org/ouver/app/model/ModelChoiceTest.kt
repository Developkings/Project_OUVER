package org.ouver.app.model

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.AppGraph
import org.ouver.app.speech.VoskSpeechEngine
import org.ouver.core.audio.WavAudioSource
import org.ouver.core.model.ModelVariant
import org.ouver.core.speech.Caption
import org.ouver.core.speech.Language
import java.io.File
import java.util.Collections

/**
 * M12d Done when 2: choosing English's more accurate model (vosk-model-en-us-0.22-lgraph) makes
 * captions load it, and switching back loads the small one. Uses the app's own repository and
 * catalog, so the first run downloads the 131 MB model over HTTPS with the app's checked install.
 *
 * One engine runs all three times, as the caption service keeps its engine between restarts.
 */
@RunWith(AndroidJUnit4::class)
class ModelChoiceTest {
    private val appContext = InstrumentationRegistry.getInstrumentation().targetContext
    private val testContext = InstrumentationRegistry.getInstrumentation().context
    private val repo = AppGraph.models(appContext)
    private val small = ModelKey(Language.ENGLISH, ModelVariant.STANDARD)
    private val big = ModelKey(Language.ENGLISH, ModelVariant.ACCURATE)

    // What the small model hears in the fixture (VoskWavTest): a change of model changes it.
    private val smallHears = "one zero zero zero one nah no to i know zero one eight zero three"

    @After
    fun restore() {
        repo.choose(small)
    }

    private fun install(key: ModelKey) = runBlocking {
        if (repo.models.value[key] == ModelState.Installed) return@runBlocking
        assertTrue("download of $key did not start", repo.download(key))
        val end = withTimeout(DOWNLOAD_MS) { repo.models.first { it[key] == ModelState.Installed || it[key] is ModelState.Failed } }
        assertEquals("install of $key", ModelState.Installed, end[key])
    }

    /** Runs the fixture through [engine]; returns the dirs it asked for and what it heard. */
    private fun hear(engine: VoskSpeechEngine, asked: MutableList<File>): Pair<File?, String> = runBlocking {
        asked.clear()
        val captions = Collections.synchronizedList(mutableListOf<Caption>())
        val collector = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) { engine.results.collect { captions += it } }
        engine.start(WavAudioSource { testContext.assets.open("10001-90210-01803.wav") }, Language.ENGLISH)
        withTimeout(180_000) {
            engine.state.first { it != VoskSpeechEngine.State.IDLE }
            engine.state.first { it == VoskSpeechEngine.State.IDLE }
        }
        collector.cancel()
        assertNull("engine failed: ${engine.failure.value}", engine.failure.value)
        val text = captions.filter { it.isFinal }.joinToString(" ") { it.text }.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
        asked.lastOrNull() to text
    }

    @Test
    fun theChosenModelIsTheOneCaptionsLoad() {
        install(small)
        install(big)
        val asked = Collections.synchronizedList(mutableListOf<File>())
        // The same lookup the caption service passes to its engine (repo::modelDir), recorded.
        val engine = VoskSpeechEngine { language -> repo.modelDir(language)?.also { asked += it } }
        try {
            assertTrue(repo.choose(small))
            val (dir1, text1) = hear(engine, asked)
            assertEquals(File(appContext.filesDir, "models/en-us"), dir1)
            assertEquals(smallHears, text1)

            assertTrue(repo.choose(big))
            val (dir2, text2) = hear(engine, asked)
            assertEquals("captions load the more accurate model", File(appContext.filesDir, "models/en-us-lgraph"), dir2)
            Log.i(TAG, "lgraph heard: $text2")
            assertTrue("the more accurate model heard nothing", text2.isNotEmpty())
            assertTrue("the text did not change with the model, so it may not have loaded", text2 != smallHears)

            assertTrue(repo.choose(small))
            val (dir3, text3) = hear(engine, asked)
            assertEquals("switching back loads the small model", File(appContext.filesDir, "models/en-us"), dir3)
            assertEquals(smallHears, text3)
        } finally {
            engine.close()
        }
    }

    private companion object {
        const val TAG = "ModelChoiceTest"
        const val DOWNLOAD_MS = 20 * 60_000L
    }
}
