package org.ouver.app.recording

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.model.HttpsFetcher
import org.ouver.app.speech.VoskSpeechEngine
import org.ouver.core.audio.WavReader
import org.ouver.core.model.InstallResult
import org.ouver.core.model.ModelCatalog
import org.ouver.core.model.ModelInstaller
import org.ouver.core.speech.Language
import org.ouver.recording.PromptKind
import org.ouver.recording.SessionArchive
import org.ouver.recording.Take
import org.ouver.recording.TakeLevels
import java.io.File
import java.io.IOException

/**
 * Makes tests/fixtures/sample-session.zip (tests/fixtures/README.md): runs the raw fixture takes
 * through [TakeRecognizer], the same Vosk path the recording test uses on the phone, and writes the
 * zip with what Vosk heard in each take. Skipped unless the raw takes were generated into
 * app/build/fixture-raw by tests/tools/make-sample-takes.ps1 before the test APK was built.
 */
@RunWith(AndroidJUnit4::class)
class SampleSessionTest {

    private val appContext = InstrumentationRegistry.getInstrumentation().targetContext
    private val testContext = InstrumentationRegistry.getInstrumentation().context

    @Test
    fun makeSampleSession() = runBlocking {
        val list = try { testContext.assets.open("takes.tsv").use { it.readBytes().decodeToString() } } catch (e: IOException) { null }
        assumeTrue("raw fixture takes not generated", list != null)

        val installer = ModelInstaller(File(appContext.filesDir, "models"), HttpsFetcher)
        if (!installer.isInstalled(Language.ENGLISH)) {
            val result = withTimeout(600_000) { withContext(Dispatchers.IO) { installer.install(ModelCatalog.forLanguage(Language.ENGLISH)) } }
            assertTrue("model install failed: $result", result is InstallResult.Installed)
        }
        val engine = VoskSpeechEngine { if (installer.isInstalled(it)) installer.modelDir(it) else null }
        val recognizer = TakeRecognizer(engine)

        val takes = list!!.lines().filter { it.isNotBlank() }.map { line ->
            val f = line.split('\t')
            val (speaker, index) = f[0].toInt() to f[1].toInt()
            val bare = Take(speaker, 1, Language.ENGLISH, index, f[2], PromptKind.fromTag(f[3])!!, f[4].toInt(), 0, null)
            val samples = testContext.assets.open(bare.file).use { WavReader.readSamples(it) }
            val heard = withTimeout(60_000) { recognizer.recognise(samples, Language.ENGLISH) }
            bare.copy(durationMs = TakeLevels.durationMs(samples.size).toLong(), heard = heard)
        }
        engine.close()

        val out = File(appContext.filesDir, "sample-session.zip")
        out.outputStream().buffered().use { SessionArchive.write(it, takes) { t -> testContext.assets.open(t.file) } }
        assertEquals(takes, SessionArchive.read(out).use { it.takes })
        // Vosk must have heard something in most takes, or the fixture would measure nothing.
        assertTrue("Vosk heard almost nothing", takes.count { !it.heard.isNullOrEmpty() } * 2 > takes.size)
    }
}
