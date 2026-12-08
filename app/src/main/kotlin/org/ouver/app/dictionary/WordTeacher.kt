package org.ouver.app.dictionary

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.ouver.app.audio.MicrophoneAudioSource
import org.ouver.core.dictionary.DictionaryGate
import org.ouver.core.dictionary.DictionaryRules
import org.ouver.core.dictionary.TakeCheck
import org.ouver.core.predict.SpeakLanguage
import org.ouver.core.signal.SoundMatcher
import org.ouver.core.speech.AudioSource
import kotlin.math.abs

/** One take on the Teach or word page: stored already ([stored]) or just recorded ([samples]). */
class DraftTake(val key: Long, val stored: DictTake?, val samples: ShortArray?, val durationMs: Long, val shortForVoice: Boolean) {
    override fun toString(): String = "DraftTake(key=$key, stored=${stored != null}, durationMs=$durationMs)"
}

/** What the Teach or word page tells the user. Each maps to one message in strings.xml. */
enum class TeachProblem { TOO_SHORT, TOO_LONG, SILENT, MIC, DUPLICATE, SAVE_FAILED, GONE }

data class TeachUi(
    /** Open: a word is being taught or corrected. */
    val open: Boolean = false,
    /** The word being corrected, or null when teaching a new one. */
    val editing: Long? = null,
    val text: String = "",
    val language: SpeakLanguage = SpeakLanguage.ENGLISH,
    val takes: List<DraftTake> = emptyList(),
    /** Recording now: the take's place, or [takes].size for a new take. Null when not recording. */
    val recordingAt: Int? = null,
    /** The newest loudness bars while recording, 0 to 1. */
    val levels: List<Float> = emptyList(),
    val saving: Boolean = false,
    val problem: TeachProblem? = null,
    /** The take [DictionaryGate.tooShortForVoice] flagged last: the "Too short to know it's you" card. */
    val shortWarning: Boolean = false,
    /** Saved: the page closes. */
    val saved: Boolean = false,
    /** The take the word page marks "differs", by its place, or null. */
    val oddTake: Int? = null,
) {
    val recording: Boolean get() = recordingAt != null
    val canSave: Boolean get() = !recording && !saving && DictionaryRules.validText(text) && takes.size in DictionaryRules.MIN_TAKES..DictionaryRules.MAX_TAKES
    val canAddTake: Boolean get() = !recording && takes.size < DictionaryRules.MAX_TAKES
    val canRemoveTake: Boolean get() = !recording && takes.size > DictionaryRules.MIN_TAKES

    override fun toString(): String = "TeachUi(open=$open, editing=$editing, takes=${takes.size}, recordingAt=$recordingAt, problem=$problem)"
}

/**
 * Teaching a new word and correcting a taught one (M08). Takes are kept in memory until Save, which
 * stores the word and its takes in one step; leaving or closing the app before that keeps nothing.
 * Recording one take at a time from [source]; a take stops on Stop or at the longest take.
 * Used on the main thread.
 */
class WordTeacher(
    private val store: DictionaryStore,
    private val wearerRecorded: () -> Boolean = { false },
    private val source: () -> AudioSource = { MicrophoneAudioSource() },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val sound: SoundMatcher = SoundMatcher(),
) {
    private val _ui = MutableStateFlow(TeachUi())
    val ui: StateFlow<TeachUi> = _ui.asStateFlow()

    private var recorder: Job? = null
    private var buffer = ShortArrayBuilder()
    private var nextKey = 0L

    /** A new word, in [language] (the Speak screen's language). */
    fun startNew(language: SpeakLanguage) {
        discardRecording()
        _ui.value = TeachUi(open = true, language = language)
    }

    /** Corrects [entry]; [oddTake] is the take its quality marks as different, if any. */
    fun startEdit(entry: DictEntry, oddTake: Int?) {
        discardRecording()
        _ui.value = TeachUi(
            open = true,
            editing = entry.id,
            text = entry.text,
            language = entry.language,
            takes = entry.takes.map { DraftTake(nextKey++, it, null, it.durationMs, shortForVoice = false) },
            oddTake = oddTake,
        )
    }

    fun setText(text: String) = _ui.update { it.copy(text = text.take(DictionaryRules.MAX_TEXT), problem = null) }

    fun setLanguage(language: SpeakLanguage) = _ui.update { it.copy(language = language) }

    /** Records a new take, or again the take at [at]. */
    fun record(at: Int? = null) {
        val ui = _ui.value
        if (!ui.open || ui.recording || ui.saving) return
        val place = at ?: ui.takes.size
        if (place > ui.takes.size || (place == ui.takes.size && !ui.canAddTake)) return
        buffer = ShortArrayBuilder()
        _ui.update { it.copy(recordingAt = place, levels = emptyList(), problem = null, shortWarning = false) }
        val max = (DictionaryRules.MAX_TAKE_MS * AudioSource.SAMPLE_RATE_HZ / 1_000).toInt()
        recorder = scope.launch {
            try {
                source().frames.collect { frame ->
                    buffer.add(frame)
                    _ui.update { it.copy(levels = (it.levels + level(frame)).takeLast(LEVEL_BARS)) }
                    // The longest take: stops by itself.
                    if (buffer.size >= max) throw TakeFull()
                }
                finish()
            } catch (e: TakeFull) {
                finish()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(recordingAt = null, levels = emptyList(), problem = TeachProblem.MIC) }
            }
        }
    }

    /** Stop: the take is checked and kept, or refused with a reason. */
    fun stop() {
        if (!_ui.value.recording) return
        recorder?.cancel()
        recorder = null
        finish()
    }

    /** "Record all": every take is recorded again, starting with the first. */
    fun recordAll() {
        if (_ui.value.recording) return
        _ui.update { it.copy(takes = emptyList(), oddTake = null) }
        record()
    }

    /** "Start again" on Teach: the takes so far are dropped. */
    fun startAgain() {
        discardRecording()
        _ui.update { it.copy(takes = emptyList(), problem = null, shortWarning = false) }
    }

    fun removeTake(at: Int) {
        val ui = _ui.value
        if (!ui.canRemoveTake || at !in ui.takes.indices) return
        _ui.update { it.copy(takes = it.takes.filterIndexed { i, _ -> i != at }, oddTake = it.oddTake?.let { o -> if (o == at) null else if (o > at) o - 1 else o }) }
    }

    /** Saves the word with its takes. Nothing is stored before this. */
    fun save() {
        val ui = _ui.value
        if (!ui.canSave) return
        _ui.update { it.copy(saving = true, problem = null) }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val id = ui.editing
                if (id == null) {
                    store.add(ui.text, ui.language, ui.takes.map { it.samples ?: ShortArray(0) })
                } else {
                    store.update(id, ui.text, ui.language, ui.takes.map { t -> t.stored?.let { EditTake.Keep(it.file) } ?: EditTake.New(t.samples ?: ShortArray(0)) })
                }
            }
            _ui.update {
                when (result) {
                    is SaveResult.Saved -> it.copy(saving = false, saved = true)
                    SaveResult.Duplicate -> it.copy(saving = false, problem = TeachProblem.DUPLICATE)
                    SaveResult.Gone -> it.copy(saving = false, problem = TeachProblem.GONE)
                    SaveResult.Invalid, SaveResult.Failed -> it.copy(saving = false, problem = TeachProblem.SAVE_FAILED)
                }
            }
        }
    }

    fun dismissProblem() = _ui.update { it.copy(problem = null) }

    /** Leaving the page, or the app going away: a take being recorded is dropped, and nothing is stored. */
    fun close() {
        discardRecording()
        _ui.value = TeachUi()
    }

    /** The app went to the background mid-take: that take is dropped; the takes before it stay. */
    fun discardRecording() {
        recorder?.cancel()
        recorder = null
        _ui.update { it.copy(recordingAt = null, levels = emptyList()) }
    }

    private fun finish() {
        val place = _ui.value.recordingAt ?: return
        val take = DictionaryRules.trim(buffer.toArray())
        val voiced = take.isNotEmpty() && sound.features(take).isNotEmpty()
        val check = DictionaryGate.check(take, voiced)
        if (check != TakeCheck.OK) {
            val why = when (check) {
                TakeCheck.TOO_LONG -> TeachProblem.TOO_LONG
                TakeCheck.SILENT -> TeachProblem.SILENT
                else -> TeachProblem.TOO_SHORT
            }
            _ui.update { it.copy(recordingAt = null, levels = emptyList(), problem = why) }
            return
        }
        val short = DictionaryGate.tooShortForVoice(take, wearerRecorded())
        val draft = DraftTake(nextKey++, null, take, DictionaryRules.durationMs(take), short)
        _ui.update {
            val takes = if (place < it.takes.size) it.takes.mapIndexed { i, t -> if (i == place) draft else t } else it.takes + draft
            it.copy(takes = takes, recordingAt = null, levels = emptyList(), shortWarning = short, oddTake = if (it.oddTake == place) null else it.oddTake)
        }
    }

    private fun level(frame: ShortArray): Float {
        var peak = 0
        for (s in frame) peak = maxOf(peak, abs(s.toInt()))
        return (peak / 16_000f).coerceIn(0.05f, 1f)
    }

    private class TakeFull : RuntimeException() {
        override fun fillInStackTrace(): Throwable = this
    }

    private class ShortArrayBuilder {
        private var data = ShortArray(16_000)
        var size = 0
            private set

        fun add(frame: ShortArray) {
            if (size + frame.size > data.size) data = data.copyOf(maxOf(data.size * 2, size + frame.size))
            frame.copyInto(data, size)
            size += frame.size
        }

        fun toArray(): ShortArray = data.copyOf(size)
    }

    companion object {
        /** How many loudness bars the record button's row shows. */
        const val LEVEL_BARS = 18
    }
}
