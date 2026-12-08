package org.ouver.app.recording

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.ouver.app.AppGraph
import org.ouver.app.audio.MicrophoneAudioSource
import org.ouver.app.speech.ModelMissingException
import org.ouver.app.speech.VoskSpeechEngine
import org.ouver.core.audio.WavReader
import org.ouver.core.speech.AudioSource
import org.ouver.core.speech.Language
import org.ouver.recording.Prompt
import org.ouver.recording.PromptList
import org.ouver.recording.RecordingStore
import org.ouver.recording.SessionChoice
import org.ouver.recording.SessionProgress
import org.ouver.recording.Take
import org.ouver.recording.TakeLevels
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A recorded take not yet kept: the user can play it, redo it or keep it. */
class PendingTake(val samples: ShortArray, val bars: FloatArray) {
    val durationMs: Int get() = TakeLevels.durationMs(samples.size)
}

/** What went wrong or needs saying; the screen maps each to a debug string. */
enum class Notice { MIC_DENIED, MIC_FAILED, TOO_SHORT, SAVE_FAILED, EXPORT_FAILED, PROMPTS_FAILED, LIST_KEPT_ASIDE, MODEL_MISSING, ENGINE_FAILED }

enum class Phase { IDLE, RECORDING, REVIEW }

data class RecordingState(
    val loading: Boolean = true,
    val prompts: List<Prompt> = emptyList(),
    val choice: SessionChoice = SessionChoice(1, 1, Language.ENGLISH),
    val all: List<Take> = emptyList(),
    val phase: Phase = Phase.IDLE,
    val pending: PendingTake? = null,
    val playing: Boolean = false,
    val busy: Boolean = false,
    val exportBytes: Long = 0,
    val waiting: Int = 0,
    val notice: Notice? = null,
) {
    val sessionTakes: List<Take> get() = choice.takesOf(all)
    val position: SessionProgress.Position? get() = SessionProgress.next(prompts, sessionTakes)
    val totalTakes: Int get() = prompts.size * SessionProgress.TAKES_PER_PROMPT
}

/**
 * The recording test's state and work: microphone capture into memory, playback, keeping takes in
 * [RecordingStore], recognising kept takes with Vosk in the background, and the export zip.
 * Recordings stay in the app's own storage; the only way out is [export], started by the user.
 * Nothing recognised is ever logged (docs/rules.md 3).
 */
class RecordingController(private val context: Context, bars: Int) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store = RecordingStore(File(context.filesDir, STORE_DIR))
    private val engine = VoskSpeechEngine { AppGraph.models(context).modelDir(it) }
    private val recognizer = TakeRecognizer(engine)
    private val recognitionTrigger = Channel<Unit>(Channel.CONFLATED)
    private val barCount = bars

    private val _state = MutableStateFlow(RecordingState())
    val state: StateFlow<RecordingState> = _state.asStateFlow()

    private var recordJob: Job? = null
    private var buffer = ShortArray(0)
    private var bufferSize = 0
    private var track: AudioTrack? = null

    init {
        scope.launch {
            val all = withContext(Dispatchers.IO) {
                try { store.load() } catch (e: IOException) { Log.w(TAG, "take list unreadable"); emptyList() }
            }
            val choice = SessionChoice.resume(all, Language.ENGLISH)
            _state.update { it.copy(all = all, choice = choice, notice = if (store.damagedCopy != null) Notice.LIST_KEPT_ASIDE else null) }
            loadPrompts(choice.language)
            refreshStore()
            _state.update { it.copy(loading = false) }
            recognitionTrigger.trySend(Unit)
        }
        scope.launch(Dispatchers.Default) { recogniseLoop() }
    }

    private suspend fun loadPrompts(language: Language) {
        val prompts = withContext(Dispatchers.IO) {
            try {
                context.assets.open(PROMPT_DIR + "/" + PromptList.fileName(language)).use { PromptList.parse(it.readBytes().decodeToString()) }
            } catch (e: IOException) {
                null
            }
        }
        _state.update { it.copy(prompts = prompts ?: emptyList(), notice = if (prompts == null) Notice.PROMPTS_FAILED else it.notice) }
    }

    private suspend fun refreshStore() {
        val (all, bytes, waiting) = withContext(Dispatchers.IO) { Triple(store.takes(), store.sizeBytes(), store.pending().size) }
        _state.update { it.copy(all = all, exportBytes = bytes, waiting = waiting) }
    }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    fun micDenied() = _state.update { it.copy(notice = Notice.MIC_DENIED) }

    // --- Recording -------------------------------------------------------------------------------

    /** Starts recording; the caller has made sure RECORD_AUDIO is granted. */
    fun startRecording() {
        val s = _state.value
        if (s.loading || s.busy || s.phase == Phase.RECORDING || s.position == null) return
        stopPlayback()
        buffer = ShortArray(MAX_SAMPLES)
        bufferSize = 0
        _state.update { it.copy(phase = Phase.RECORDING, pending = null, notice = null) }
        recordJob = scope.launch {
            try {
                MicrophoneAudioSource().frames.collect { frame ->
                    val n = minOf(frame.size, MAX_SAMPLES - bufferSize)
                    frame.copyInto(buffer, bufferSize, 0, n)
                    bufferSize += n
                    if (bufferSize >= MAX_SAMPLES) stopRecording()
                }
            } catch (e: IOException) {
                _state.update { it.copy(phase = Phase.IDLE, notice = Notice.MIC_FAILED) }
            } catch (e: SecurityException) {
                _state.update { it.copy(phase = Phase.IDLE, notice = Notice.MIC_DENIED) }
            }
        }
    }

    /** Stops recording and offers the take for review. Also called when the app goes to the background. */
    fun stopRecording() {
        if (_state.value.phase != Phase.RECORDING) return
        recordJob?.cancel()
        recordJob = null
        val samples = buffer.copyOf(bufferSize)
        buffer = ShortArray(0)
        if (samples.size < MIN_SAMPLES) {
            _state.update { it.copy(phase = Phase.IDLE, notice = Notice.TOO_SHORT) }
            return
        }
        _state.update { it.copy(phase = Phase.REVIEW, pending = PendingTake(samples, TakeLevels.bars(samples, barCount))) }
    }

    fun redo() {
        if (_state.value.phase != Phase.REVIEW) return
        stopPlayback()
        _state.update { it.copy(phase = Phase.IDLE, pending = null) }
    }

    /** Saves the pending take as the next take of the current prompt. Only one keep runs at a time. */
    fun keep() {
        val s = _state.value
        val pending = s.pending ?: return
        val pos = s.position ?: return
        if (s.busy || s.phase != Phase.REVIEW) return
        val prompt = s.prompts[pos.index - 1]
        val take = Take(s.choice.speaker, s.choice.session, s.choice.language, pos.index, prompt.text, prompt.kind, pos.take, pending.durationMs.toLong(), null)
        stopPlayback()
        _state.update { it.copy(busy = true) }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try { store.keep(take, pending.samples); true } catch (e: IOException) { false }
            }
            refreshStore()
            _state.update {
                if (ok) it.copy(busy = false, phase = Phase.IDLE, pending = null)
                else it.copy(busy = false, notice = Notice.SAVE_FAILED)
            }
            if (ok) recognitionTrigger.trySend(Unit)
        }
    }

    // --- Playback --------------------------------------------------------------------------------

    fun togglePlayback() {
        if (_state.value.playing) { stopPlayback(); return }
        val pending = _state.value.pending ?: return
        val bytes = pending.samples.size * 2
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(AudioSource.SAMPLE_RATE_HZ).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(bytes)
            .build()
        t.write(pending.samples, 0, pending.samples.size)
        t.notificationMarkerPosition = pending.samples.size
        t.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
            override fun onMarkerReached(track: AudioTrack) { stopPlayback() }
            override fun onPeriodicNotification(track: AudioTrack) = Unit
        })
        track = t
        t.play()
        _state.update { it.copy(playing = true) }
    }

    fun stopPlayback() {
        track?.let { runCatching { it.stop() }; it.release() }
        track = null
        _state.update { it.copy(playing = false) }
    }

    // --- Speaker, session, language --------------------------------------------------------------

    private fun choose(next: SessionChoice) {
        val s = _state.value
        if (s.phase == Phase.RECORDING || s.busy || next == s.choice) return
        stopPlayback()
        // A pending take belongs to the prompt it was recorded for; a new choice drops it.
        _state.update { it.copy(choice = next, phase = Phase.IDLE, pending = null) }
        if (next.language != s.choice.language) scope.launch { loadPrompts(next.language) }
    }

    fun pickSpeaker(speaker: Int) = choose(_state.value.choice.withSpeaker(_state.value.all, speaker))

    fun newSpeaker() = choose(SessionChoice(SessionChoice.nextSpeaker(_state.value.all), 1, _state.value.choice.language))

    fun pickSession(session: Int) = choose(_state.value.choice.withSession(_state.value.all, session))

    fun newSession() = with(_state.value) { choose(choice.copy(session = SessionChoice.nextSession(all, choice.speaker))) }

    fun pickLanguage(language: Language) = choose(_state.value.choice.withLanguage(_state.value.all, language))

    // --- Export ----------------------------------------------------------------------------------

    /** Writes every kept take as one zip in the app's cache and hands it to [share]. */
    fun export(share: (File) -> Unit) {
        if (_state.value.busy || _state.value.all.isEmpty()) return
        _state.update { it.copy(busy = true) }
        scope.launch {
            val name = "ouver-recordings-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT).format(Date()) + ".zip"
            val zip = withContext(Dispatchers.IO) {
                try { store.export(File(context.cacheDir, EXPORT_DIR), name) } catch (e: IOException) { null }
            }
            _state.update { it.copy(busy = false, notice = if (zip == null) Notice.EXPORT_FAILED else it.notice) }
            if (zip != null) share(zip)
        }
    }

    // --- Recognition -----------------------------------------------------------------------------

    /**
     * Recognises kept takes that have no result yet, one at a time, whenever a take is kept or the
     * screen opens. A take whose language has no installed model waits for the next round.
     */
    private suspend fun recogniseLoop() {
        for (signal in recognitionTrigger) {
            val failed = mutableSetOf<String>()
            while (true) {
                val next = store.pending().firstOrNull { it.key !in failed } ?: break
                val heard = try {
                    val samples = store.file(next).inputStream().buffered().use { WavReader.readSamples(it) }
                    recognizer.recognise(samples, next.language)
                } catch (e: ModelMissingException) {
                    _state.update { it.copy(notice = Notice.MODEL_MISSING) }
                    break
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    failed += next.key
                    _state.update { it.copy(notice = Notice.ENGINE_FAILED) }
                    continue
                }
                try { store.setHeard(next.key, heard) } catch (e: IOException) { failed += next.key }
                withContext(Dispatchers.Main) { refreshStore() }
            }
        }
    }

    /** Called when the screen leaves the foreground: a take in progress becomes a pending take. */
    fun onBackground() {
        stopRecording()
        stopPlayback()
    }

    fun close() {
        stopPlayback()
        recordJob?.cancel()
        scope.cancel()
        engine.close()
    }

    companion object {
        private const val TAG = "OuverRecording"
        const val STORE_DIR = "recordings"
        const val EXPORT_DIR = "exports"
        const val PROMPT_DIR = "prompts"
        /** Longest take: 10 s. Shortest kept: 0.2 s, so a double tap does not make an empty take. */
        const val MAX_SAMPLES = 10 * AudioSource.SAMPLE_RATE_HZ
        const val MIN_SAMPLES = AudioSource.SAMPLE_RATE_HZ / 5
    }
}
