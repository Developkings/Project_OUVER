package org.ouver.app.speech

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.ouver.core.speech.AudioClip
import org.ouver.core.speech.AudioSource
import org.ouver.core.speech.Caption
import org.ouver.core.voice.VoiceRules
import org.vosk.SpeakerModel
import org.ouver.core.speech.Language
import org.ouver.core.speech.SpeechEngine
import org.ouver.core.speech.VoskResultParser
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File

/** The model for the chosen language is not installed. */
class ModelMissingException(val language: Language) : IllegalStateException("Model missing")

/**
 * [SpeechEngine] on Vosk. Recognition runs on a background dispatcher, never on the main thread.
 * The loaded model is kept between runs that use the same model folder, because loading takes seconds.
 * The folder is asked for at each start, so a change of model variant (M12d) is picked up.
 *
 * @param modelDir returns the folder of an installed model, or null when it is not installed.
 */
class VoskSpeechEngine(
    private val modelDir: (Language) -> File?,
) : SpeechEngine {

    enum class State { IDLE, LOADING, LISTENING }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _results = MutableSharedFlow<Caption>(extraBufferCapacity = 256)
    private val _state = MutableStateFlow(State.IDLE)
    private val _failure = MutableStateFlow<Throwable?>(null)

    private var job: Job? = null
    private var model: Model? = null
    private var modelPath: String? = null
    private var speakerModel: SpeakerModel? = null
    private var speakerModelPath: String? = null

    /**
     * The installed speaker model's folder, or null to recognise words only. Read at [start]: final
     * captions then carry the speaker's voice vector (M04c).
     */
    @Volatile
    var speakerDir: File? = null

    /**
     * When true, the audio of each final sentence is kept briefly for [takeClip] (the wearer's own
     * speech goes to WearerSpeech). Read at [start]. Off, no audio is kept.
     */
    @Volatile
    var keepClips: Boolean = false

    /** When true, the steps of the next run go to the caption start timing log (M09e). Read at [start]. */
    @Volatile
    var timed: Boolean = false

    // The newest sentences' audio, by their end time; only while keepClips is on. Guarded by itself.
    private val clips = ArrayDeque<AudioClip>()

    // Each start gets a number, so a cancelled run that finishes late cannot overwrite the newer run's state.
    private var generation = 0
    private var closed = false
    private val runLock = Mutex()

    override val results: Flow<Caption> = _results.asSharedFlow()

    /** IDLE once a recognition has ended, whether the audio ran out, [stop] was called or it failed. */
    val state: StateFlow<State> = _state.asStateFlow()

    /** Why the last recognition ended early, or null. Cleared by [start]. */
    val failure: StateFlow<Throwable?> = _failure.asStateFlow()

    init {
        // Vosk's own log stays quiet: recognised speech must never reach the log (docs/rules.md 3).
        LibVosk.setLogLevel(LogLevel.WARNINGS)
    }

    @Synchronized
    override fun start(source: AudioSource, language: Language) {
        check(!closed) { "Engine closed" }
        job?.cancel()
        _failure.value = null
        // Set before the coroutine runs, so a caller waiting for IDLE never sees the old IDLE.
        _state.value = State.LOADING
        val run = ++generation
        job = scope.launch { recognise(source, language, run) }
    }

    @Synchronized
    override fun stop() {
        job?.cancel()
    }

    /**
     * Stops recognition and gives the model back to [VoskModelCache], which keeps it loaded for the
     * next start. The engine cannot be used afterwards. The model is given back under [runLock], after
     * any run has closed its recognizer, so native code never runs on a freed model.
     */
    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        job?.cancel()
        CoroutineScope(Dispatchers.Default).launch {
            runLock.withLock {
                model?.let { VoskModelCache.release(it) }
                model = null
                modelPath = null
                speakerModel?.close()
                speakerModel = null
                speakerModelPath = null
            }
            synchronized(clips) { clips.clear() }
            scope.cancel()
        }
    }

    @Synchronized
    private fun finishRun(run: Int) {
        if (run != generation) return
        job = null
        _state.value = State.IDLE
    }

    private suspend fun recognise(source: AudioSource, language: Language, run: Int) {
        try {
            // One run at a time: a new run waits until the cancelled one has closed its recognizer.
            runLock.withLock { recogniseLocked(source, language, run) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _failure.value = e
        } finally {
            finishRun(run)
        }
    }

    /** Runs under [runLock]; the only place that loads, uses or swaps the model while a run exists. */
    private suspend fun recogniseLocked(source: AudioSource, language: Language, run: Int) {
        var samples = 0L
        var recognizer: Recognizer? = null
        val spkDir = speakerDir
        val sentence = if (keepClips) SentenceAudio() else null
        val mark: (String) -> Unit = if (timed) StartTiming::mark else { _ -> }
        synchronized(clips) { clips.clear() }
        try {
            mark("run")
            val m = loadModel(language)
            mark("model")
            val spk = spkDir?.let { loadSpeakerModel(it) }
            if (spk != null) mark("speakerModel")
            val rec = if (spk != null) {
                Recognizer(m, AudioSource.SAMPLE_RATE_HZ.toFloat(), spk)
            } else {
                Recognizer(m, AudioSource.SAMPLE_RATE_HZ.toFloat())
            }
            recognizer = rec
            mark("recognizer")
            setListening(run)
            var lastPartial = ""
            var firstFrame = true
            var firstText = true
            source.frames.collect { frame ->
                if (firstFrame) { firstFrame = false; mark("firstAudio") }
                samples += frame.size
                sentence?.add(frame)
                if (rec.acceptWaveForm(frame, frame.size)) {
                    keepClip(sentence, samples)
                    emitFinal(rec.result, samples)
                    lastPartial = ""
                } else {
                    val partial = VoskResultParser.partial(rec.partialResult)
                    if (partial != lastPartial) {
                        if (firstText) { firstText = false; mark("firstText") }
                        lastPartial = partial
                        _results.tryEmit(Caption(partial, isFinal = false, timeMs = toMs(samples)))
                    }
                }
            }
        } finally {
            // Words still pending when the audio ends or the user stops are settled, not lost.
            recognizer?.let { rec ->
                runCatching {
                    keepClip(sentence, samples)
                    emitFinal(rec.finalResult, samples)
                }
                rec.close()
            }
        }
    }

    /**
     * The audio of the sentence that ended at [endMs], or null when it was not kept (keepClips off,
     * or too old). Each clip can be taken once.
     */
    fun takeClip(endMs: Long): AudioClip? = synchronized(clips) {
        val clip = clips.firstOrNull { it.endMs == endMs } ?: return null
        clips.remove(clip)
        clip
    }

    private fun keepClip(sentence: SentenceAudio?, samples: Long) {
        sentence ?: return
        val clip = AudioClip(sentence.drain(), toMs(samples))
        synchronized(clips) {
            clips.addLast(clip)
            while (clips.size > MAX_CLIPS) clips.removeFirst()
        }
    }

    private fun loadSpeakerModel(dir: File): SpeakerModel {
        speakerModel?.let { if (speakerModelPath == dir.absolutePath) return it }
        speakerModel?.close()
        speakerModel = null
        return SpeakerModel(dir.absolutePath).also {
            speakerModel = it
            speakerModelPath = dir.absolutePath
        }
    }

    /** The audio since the last final result, at most [MAX_CLIP_SAMPLES] (the newest are kept). */
    private class SentenceAudio {
        // 30 s of audio, about 1 MB, allocated once per run and only while clips are kept.
        private val buf = ShortArray(MAX_CLIP_SAMPLES)
        private var size = 0

        fun add(frame: ShortArray) {
            val take = minOf(frame.size, MAX_CLIP_SAMPLES)
            val over = size + take - MAX_CLIP_SAMPLES
            if (over > 0) {
                buf.copyInto(buf, 0, over, size)
                size -= over
            }
            frame.copyInto(buf, size, frame.size - take, frame.size)
            size += take
        }

        fun drain(): ShortArray = buf.copyOf(size).also { size = 0 }
    }

    private companion object {
        /** 30 s: a longer stretch without a sentence end is cut to its last 30 s. */
        const val MAX_CLIP_SAMPLES = 30 * AudioSource.SAMPLE_RATE_HZ
        const val MAX_CLIPS = 4
    }

    @Synchronized
    private fun setListening(run: Int) {
        if (run == generation) _state.value = State.LISTENING
    }

    /** The language model, from [VoskModelCache], which keeps it loaded after this engine closes. */
    private fun loadModel(language: Language): Model {
        val dir = modelDir(language) ?: throw ModelMissingException(language)
        model?.let { if (modelPath == dir.absolutePath) return it }
        model?.let { VoskModelCache.release(it) }
        model = null
        return VoskModelCache.acquire(dir).also {
            model = it
            modelPath = dir.absolutePath
        }
    }

    private fun emitFinal(json: String, samples: Long) {
        val text = VoskResultParser.text(json)
        if (text.isNotBlank()) {
            val voice = VoskResultParser.voice(json, VoiceRules.MIN_FRAMES)
            _results.tryEmit(Caption(text, isFinal = true, timeMs = toMs(samples), voice = voice))
        }
    }

    private fun toMs(samples: Long) = samples * 1000 / AudioSource.SAMPLE_RATE_HZ
}
