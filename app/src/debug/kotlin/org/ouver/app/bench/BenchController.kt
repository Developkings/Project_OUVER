package org.ouver.app.bench

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.ouver.app.AppGraph
import org.ouver.app.audio.MicrophoneAudioSource
import org.ouver.app.model.ModelState
import org.ouver.core.audio.PcmWav
import org.ouver.core.audio.Resample
import org.ouver.core.speech.Language
import java.io.File

data class BenchState(
    val busy: String? = null,
    val live: Boolean = false,
    val liveText: String = "",
    val language: String = BenchController.LANGUAGES.first(),
    val lines: List<String> = emptyList(),
)

/**
 * The captions model bench (M09e item 4, debug builds only): Nemotron 3.5 streaming and Vosk small-pt
 * side by side on the same audio. One step runs at a time. Results go to the screen and to
 * files/bench/report.txt in the app's own storage, never to the log (recognised speech, rule 3).
 */
class BenchController(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val steps = Mutex()
    private val _state = MutableStateFlow(BenchState())
    val state: StateFlow<BenchState> = _state.asStateFlow()

    private var nemotron: NemotronRecognizer? = null
    private var vosk: VoskClip? = null
    private var liveJob: Job? = null

    /**
     * Where the model's four files go (docs/handouts/milestone-09e.md): the app's own internal folder,
     * reached with `adb shell run-as` on a debug build. Files that adb pushes into Android/data are not
     * readable by the app (measured on the emulator, Android 16), so that folder is not used.
     */
    val modelDir: File = File(context.filesDir, "nemotron")
    private val reportFile = File(context.filesDir, "bench/report.txt")
    private val doneFile = File(context.filesDir, "bench/done")

    fun setLanguage(language: String) = _state.update { it.copy(language = language) }

    fun loadModels() = step("Loading models") { ensureModels() }

    fun runTestClip() = step("Running the test clip") {
        ensureModels()
        for (name in clipNames().filterNot { it.startsWith(TAKE_PREFIX) }) compare(name, readClip(name))
    }

    fun runTakes() = step("Running the ma and na takes") {
        ensureModels()
        for (name in clipNames().filter { it.startsWith(TAKE_PREFIX) }) compare(name, readClip(name))
    }

    /** Everything that needs no microphone, then a "done" file: what e2e/m09e-bench.sh waits for. */
    fun runAll() = step("Running all clips") {
        doneFile.delete()
        try {
            ensureModels()
            for (name in clipNames()) compare(name, readClip(name))
        } finally {
            doneFile.parentFile?.mkdirs()
            doneFile.writeText(if (_state.value.lines.any { it.startsWith("error") }) "error\n" else "ok\n")
        }
    }

    /**
     * Live microphone: Nemotron's text updates while the user speaks. On stop, the same audio goes to
     * Vosk, so both read one recording. The caller has the RECORD_AUDIO permission.
     */
    fun startLive() {
        if (liveJob != null || _state.value.busy != null) return
        liveJob = scope.launch {
            steps.withLock {
                _state.update { it.copy(live = true, liveText = "", busy = "Live: loading models") }
                val captured = ArrayList<ShortArray>()
                var decodeMs = 0L
                var finalText = ""
                val memory = PeakMemory()
                try {
                    val model = ensureModels()
                    _state.update { it.copy(busy = "Live: speak now") }
                    model.start(_state.value.language).use { run ->
                        try {
                            MicrophoneAudioSource().frames.collect { frame ->
                                captured += frame
                                val t = SystemClock.elapsedRealtime()
                                run.feed(frame)
                                decodeMs += SystemClock.elapsedRealtime() - t
                                val text = run.text()
                                _state.update { it.copy(liveText = text) }
                            }
                        } finally {
                            // Runs on stop (cancel) too: the words of the last chunk are decoded.
                            val t = SystemClock.elapsedRealtime()
                            finalText = run.finish()
                            decodeMs += SystemClock.elapsedRealtime() - t
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    // Stopped by the user: the readings below still run.
                } catch (e: Throwable) {
                    add("error\tlive\t${e.javaClass.simpleName}: ${e.message}")
                } finally {
                    memory.close()
                }
                val samples = join(captured)
                if (samples.isNotEmpty()) {
                    val audioMs = samples.size * 1000L / NemotronRecognizer.SAMPLE_RATE
                    val reading = ModelReading(NEMOTRON, finalText, decodeMs, audioMs, memory.peakMb)
                    add(BenchFormat.reading("live", audioMs, reading))
                    runCatching { add(BenchFormat.reading("live", audioMs, readVosk(samples))) }
                        .onFailure { add("error\tlive\tVosk: ${it.message}") }
                }
                _state.update { it.copy(live = false, busy = null, liveText = finalText) }
            }
        }
    }

    fun stopLive() {
        val job = liveJob ?: return
        liveJob = null
        scope.launch { job.cancelAndJoin() }
    }

    /** A microphone failure or a refused permission ends the live run with a line, not a crash. */
    fun micDenied() = add("error\tlive\tmicrophone permission refused")

    fun close() {
        scope.cancel()
        nemotron?.close()
        vosk?.close()
    }

    private fun step(label: String, block: suspend () -> Unit) {
        if (_state.value.busy != null) return
        scope.launch {
            steps.withLock {
                _state.update { it.copy(busy = label) }
                try {
                    block()
                } catch (e: Throwable) {
                    add("error\t$label\t${e.javaClass.simpleName}: ${e.message}")
                } finally {
                    _state.update { it.copy(busy = null) }
                }
            }
        }
    }

    /** Loads both models once; each load is timed cold. */
    private suspend fun ensureModels(): NemotronRecognizer {
        if (vosk == null) {
            val dir = voskDir()
            val (model, ms, _) = PeakMemory.measure { VoskClip.load(dir) }
            vosk = model
            add(BenchFormat.load(LoadReading(VOSK, ms, PeakMemory.nowMb())))
        }
        nemotron?.let { return it }
        val missing = NemotronRecognizer.missingFiles(modelDir)
        if (missing.isNotEmpty()) error("Nemotron files missing in $modelDir: ${missing.joinToString()}")
        val threads = minOf(4, Runtime.getRuntime().availableProcessors())
        val (model, ms, _) = PeakMemory.measure { NemotronRecognizer.load(modelDir, threads) }
        nemotron = model
        add(BenchFormat.load(LoadReading("$NEMOTRON ($threads threads)", ms, PeakMemory.nowMb())))
        return model
    }

    /** The installed Vosk Portuguese model, downloaded first through the app's checked installer if needed. */
    private suspend fun voskDir(): File {
        val models = AppGraph.models(context)
        models.modelDir(Language.PORTUGUESE)?.let { return it }
        add("info\tdownloading the Vosk Portuguese model")
        models.download(Language.PORTUGUESE)
        val end = models.states.first { (it[Language.PORTUGUESE] ?: ModelState.NotInstalled) !is ModelState.Downloading }
        return models.modelDir(Language.PORTUGUESE) ?: error("Vosk Portuguese model not installed: ${end[Language.PORTUGUESE]}")
    }

    private fun compare(name: String, samples: ShortArray) {
        val audioMs = samples.size * 1000L / NemotronRecognizer.SAMPLE_RATE
        val language = _state.value.language
        val model = nemotron ?: error("Nemotron not loaded")
        val (text, ms, peak) = PeakMemory.measure { model.transcribe(samples, language) }
        add(BenchFormat.reading(name, audioMs, ModelReading("$NEMOTRON [$language]", text, ms, audioMs, peak)))
        add(BenchFormat.reading(name, audioMs, readVosk(samples)))
    }

    private fun readVosk(samples: ShortArray): ModelReading {
        val audioMs = samples.size * 1000L / NemotronRecognizer.SAMPLE_RATE
        val model = vosk ?: error("Vosk not loaded")
        val (text, ms, peak) = PeakMemory.measure { model.transcribe(samples) }
        return ModelReading(VOSK, text, ms, audioMs, peak)
    }

    private fun clipNames(): List<String> = context.assets.list(ASSET_DIR).orEmpty().filter { it.endsWith(".wav") }.sorted()

    /** Any 16-bit PCM WAV, mixed to mono and brought to 16 kHz (the test clip is 22.05 kHz). */
    private fun readClip(name: String): ShortArray {
        val wav = context.assets.open("$ASSET_DIR/$name").use { PcmWav.read(it.readBytes()) }
        return Resample.to16k(wav.samples, wav.rateHz)
    }

    private fun add(line: String) {
        _state.update { it.copy(lines = it.lines + line) }
        reportFile.parentFile?.mkdirs()
        reportFile.appendText(line + "\n")
    }

    private fun join(parts: List<ShortArray>): ShortArray {
        val out = ShortArray(parts.sumOf { it.size })
        var at = 0
        for (p in parts) { p.copyInto(out, at); at += p.size }
        return out
    }

    companion object {
        const val NEMOTRON = "Nemotron 3.5 560ms int8"
        const val VOSK = "Vosk small-pt-0.3"
        const val ASSET_DIR = "bench"
        const val TAKE_PREFIX = "user-"
        /** "pt-PT" is the model's European Portuguese prompt; the others are for comparison. */
        val LANGUAGES = listOf("pt-PT", "pt-BR", "auto")
    }
}
