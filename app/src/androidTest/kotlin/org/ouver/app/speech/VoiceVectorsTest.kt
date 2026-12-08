package org.ouver.app.speech

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.model.HttpsFetcher
import org.ouver.core.audio.WavAudioSource
import org.ouver.core.audio.WavReader
import org.ouver.core.audio.WavWriter
import org.ouver.core.speech.AudioSource
import java.io.ByteArrayInputStream
import org.ouver.core.model.InstallResult
import org.ouver.core.model.ModelCatalog
import org.ouver.core.model.ModelInstaller
import org.ouver.core.speech.Language
import org.ouver.core.speech.VoskResultParser
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.SpeakerModel
import java.io.File
import java.util.Locale

/**
 * Makes the core fixture `tests/fixtures/voices/vectors.tsv` (tests/fixtures/README.md, "voices"):
 * the speaker model's vector of every fixture sentence, as heard on the test emulator. Runs only when
 * the fixture is made again, by tests/tools/make-voice-vectors.sh; it is not one of the Done when checks.
 * Also proves the speaker model installs from its real address with the catalogue's size and hash.
 */
@RunWith(AndroidJUnit4::class)
class VoiceVectorsTest {

    private val appContext = InstrumentationRegistry.getInstrumentation().targetContext
    private val testContext = InstrumentationRegistry.getInstrumentation().context

    @Test
    fun writeVectorsOfEveryFixtureSentence() = runBlocking {
        val installer = VoiceFixtures.installModels(appContext)
        val rows = mutableListOf("file\tvoice\trole\tframes\tvector")
        Model(installer.modelDir(Language.ENGLISH).absolutePath).use { model ->
            SpeakerModel(installer.modelDir(ModelCatalog.speaker.folder).absolutePath).use { spk ->
                val clips = VoiceFixtures.manifest(testContext).map { Triple(it.file, it.voice, it.role) } +
                    Triple(VoiceFixtures.STRANGER, "stranger", "held")
                for ((file, voice, role) in clips) {
                    val path = if (file == VoiceFixtures.STRANGER) file else "voices/$file"
                    val samples = testContext.assets.open(path).use { WavReader.readSamples(it) }
                    for (json in results(model, spk, samples)) {
                        val frames = framesOf(json) ?: continue
                        val vector = VoskResultParser.voice(json, minFrames = 0) ?: continue
                        val text = vector.joinToString(",") { String.format(Locale.ROOT, "%.6f", it) }
                        rows += "$file\t$voice\t$role\t$frames\t$text"
                    }
                }
            }
        }
        val out = File(appContext.filesDir, "voice-vectors.tsv")
        out.writeText(rows.joinToString("\n", postfix = "\n"))
        assertTrue("too few vectors: ${rows.size - 1}", rows.size - 1 >= 33)
    }

    /** Every result with a speaker vector, as the engine would see them, in order. */
    private fun results(model: Model, spk: SpeakerModel, samples: ShortArray): List<String> {
        val out = mutableListOf<String>()
        Recognizer(model, 16_000f, spk).use { rec ->
            var i = 0
            while (i < samples.size) {
                val n = minOf(FRAME, samples.size - i)
                val frame = samples.copyOfRange(i, i + n)
                if (rec.acceptWaveForm(frame, n)) out += rec.result
                i += n
            }
            out += rec.finalResult
        }
        return out.filter { it.contains("\"spk\"") }
    }

    private fun framesOf(json: String): Int? = Regex("\"spk_frames\"\\s*:\\s*(\\d+)").find(json)?.groupValues?.get(1)?.toInt()

    private companion object {
        const val FRAME = 1_600
    }
}

/** Shared by the voice tests: the fixture manifest and the models they need. */
object VoiceFixtures {
    /** Vosk's demo recording (a real man's voice): the speaker nobody enrolled. */
    const val STRANGER = "10001-90210-01803.wav"
    private const val INSTALL_TIMEOUT_MS = 600_000L

    data class Clip(val file: String, val voice: String, val role: String)

    fun manifest(testContext: android.content.Context): List<Clip> =
        testContext.assets.open("voices/manifest.tsv").bufferedReader().readLines().drop(1)
            .filter { it.isNotBlank() }
            .map { it.split('\t') }
            .map { Clip(it[0], it[1], it[2]) }

    fun samples(testContext: android.content.Context, file: String): ShortArray =
        testContext.assets.open("voices/$file").use { WavReader.readSamples(it) }

    /**
     * The clips [files] one after another, as one recording: a second of silence first, [GAP_MS] between
     * them and at the end. The gap is longer than the loudness gate's hangover, so Vosk ends each sentence.
     */
    fun conversation(testContext: android.content.Context, files: List<String>): ShortArray {
        val gap = ShortArray(GAP_MS * AudioSource.SAMPLE_RATE_HZ / 1000)
        val parts = mutableListOf(ShortArray(AudioSource.SAMPLE_RATE_HZ))
        for (f in files) {
            parts += samples(testContext, f)
            parts += gap
        }
        val out = ShortArray(parts.sumOf { it.size })
        var at = 0
        for (p in parts) {
            p.copyInto(out, at)
            at += p.size
        }
        return out
    }

    /** [samples] as a microphone would give them: in real time, once. */
    fun source(samples: ShortArray): AudioSource {
        val bytes = WavWriter.toBytes(samples)
        return WavAudioSource(paced = true) { ByteArrayInputStream(bytes) }
    }

    private const val GAP_MS = 2_000

    /** Installs the English and speaker models with the app's checked installer, if missing. */
    suspend fun installModels(appContext: android.content.Context): ModelInstaller {
        val installer = ModelInstaller(File(appContext.filesDir, "models"), HttpsFetcher)
        for (spec in listOf(ModelCatalog.forLanguage(Language.ENGLISH), ModelCatalog.speaker)) {
            if (installer.isInstalled(spec.folder)) continue
            val result = withTimeout(INSTALL_TIMEOUT_MS) { withContext(Dispatchers.IO) { installer.install(spec) } }
            assertTrue("model install failed for ${spec.folder}: $result", result is InstallResult.Installed)
        }
        return installer
    }
}
