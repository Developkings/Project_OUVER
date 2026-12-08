package org.ouver.app.trainer

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.ouver.app.audio.MicrophoneAudioSource
import org.ouver.core.speech.AudioSource
import org.ouver.core.trainer.AttemptFeedback
import org.ouver.core.trainer.BestTake
import org.ouver.core.trainer.BestTakes
import org.ouver.core.trainer.Comparison
import org.ouver.core.trainer.Goal
import org.ouver.core.trainer.MicStart
import org.ouver.core.trainer.ModelCalibration
import org.ouver.core.trainer.Strips
import org.ouver.core.trainer.TakeComparer
import org.ouver.core.trainer.TakeStrip
import org.ouver.core.trainer.VowelCalibration
import org.ouver.core.trainer.AttemptMeasures
import org.ouver.core.trainer.AttemptSegmenter
import org.ouver.core.trainer.Decision
import org.ouver.core.trainer.Exercise
import org.ouver.core.trainer.ExerciseSet
import org.ouver.core.trainer.Measured
import org.ouver.core.trainer.MeterReading
import org.ouver.core.trainer.ProgressStore
import org.ouver.core.trainer.ReachedMap
import org.ouver.core.trainer.SibilantCalibrator
import org.ouver.core.trainer.SoundDecider
import org.ouver.core.trainer.SoundInventory
import org.ouver.core.trainer.SoundMap
import org.ouver.core.trainer.TrainerLanguage
import org.ouver.core.trainer.TrainerMeter
import org.ouver.core.trainer.TrainerProgress
import org.ouver.core.trainer.VibrationCues
import org.ouver.core.trainer.VowelCalibrator
import org.ouver.core.trainer.VowelPoint

enum class TrainerPage { PRACTICE, CALIBRATION, MAP, COMPARE, WORDS }

/** What the last take is compared with (M09d). */
enum class CompareReference { BEST, MODEL }

/**
 * The comparison of the last take with a reference (M09d). [reference] is what is shown: with no
 * offline voice it falls back to [CompareReference.BEST] and [noVoice] says why.
 *
 * @property modelOffered the model voice is offered only for a sound not reached yet.
 * @property referenceStrip null with no reference to show ([noBest], or still [loading]).
 * @property referenceAtMs when the best take was made; null for the model voice.
 * @property takeVowel,referenceVowel the vowel id each take's vowel sits nearest on the user's map.
 */
data class CompareUi(
    val exercise: Exercise,
    val reference: CompareReference = CompareReference.BEST,
    val modelOffered: Boolean = false,
    val loading: Boolean = true,
    val take: TakeStrip,
    val takeVowel: String? = null,
    val referenceStrip: TakeStrip? = null,
    val referenceVowel: String? = null,
    val referenceAtMs: Long? = null,
    val comparison: Comparison? = null,
    val goal: Goal? = null,
    val noVoice: Boolean = false,
    val noBest: Boolean = false,
)

/** Why the trainer cannot listen. Each maps to a card in strings.xml. */
enum class MicProblem { BUSY, DENIED }

/** One-off messages about the stored progress. */
enum class TrainerMessage { PROGRESS_SET_ASIDE, PROGRESS_NEWER, SAVE_FAILED }

/** The result of one attempt, shown until the user moves on. */
data class AttemptResult(
    val exercise: Exercise,
    val decision: Decision,
    val measured: Measured,
    /** The unit credited ("syl:t+a"), or null when nothing was. */
    val credited: String?,
    val discovery: Boolean,
    /** What "Next" offers: the discovered sound, the same one again, or the next open one. */
    val next: Exercise?,
)

sealed interface CalibrationRefusal {
    /** No usable take of these sounds yet (vowel ids, "s", "sh"). */
    data class Missing(val sounds: List<String>) : CalibrationRefusal
    /** Two sounds could not be told apart. */
    data class Alike(val first: String, val second: String) : CalibrationRefusal
}

/**
 * The calibration in progress: one take per step, the newest kept. Nothing is stored until Save,
 * and Save stores the vowels and the s and sh together, or nothing.
 */
data class CalibrationUi(
    val step: Int = 0,
    val vowels: Map<String, VowelPoint> = emptyMap(),
    val peaks: Map<String, Double> = emptyMap(),
    val refusal: CalibrationRefusal? = null,
    /** The last take had nothing to measure: the step asks again. */
    val missed: Boolean = false,
) {
    fun done(step: String): Boolean = step in vowels || step in peaks
    val complete: Boolean get() = STEPS.all { done(it) }

    companion object {
        /** The five vowels, then s and sh (user decision 3, 2026-12-05). */
        val STEPS = SoundInventory.CALIBRATION_VOWELS + listOf("s", "sh")
    }
}

data class TrainerUi(
    val loaded: Boolean = false,
    val language: TrainerLanguage = TrainerLanguage.EN,
    val page: TrainerPage = TrainerPage.PRACTICE,
    /** The language's exercises; null when this version has none for it. */
    val set: ExerciseSet? = null,
    val progress: TrainerProgress = TrainerProgress(),
    val exercise: Exercise? = null,
    val listening: Boolean = false,
    val reading: MeterReading? = null,
    /** The newest vowel positions, for the short trail on the vowel area. */
    val trail: List<Pair<Double, Double>> = emptyList(),
    val analysing: Boolean = false,
    val result: AttemptResult? = null,
    val mic: MicProblem? = null,
    val calibration: CalibrationUi = CalibrationUi(),
    /** The map cell selected on a tablet, by unit key. */
    val selected: String? = null,
    val message: TrainerMessage? = null,
    val vibrate: Boolean = false,
    val canVibrate: Boolean = false,
    /** The practice-aid notice shows: before first use, and when opened from "A practice aid" (M09b). */
    val notice: Boolean = false,
    /** The built-in practice words of the language (M09d); null when this version has none. */
    val words: ExerciseSet? = null,
    /** Practice runs through the chosen words, in the order chosen. */
    val wordMode: Boolean = false,
    /** The last take can be compared: it was heard and gave a result. */
    val canCompare: Boolean = false,
    val compare: CompareUi? = null,
) {
    val map: SoundMap? get() = set?.let { ReachedMap.map(progress, it) }
    val hasVowels: Boolean get() = progress.of(language).calibration != null
    /** The chosen practice words of the language, in the order chosen. */
    val chosen: List<Exercise> get() = words?.let { w -> progress.of(language).words.mapNotNull { w.byId(it) } }.orEmpty()

    override fun toString(): String =
        "TrainerUi(page=$page, language=$language, exercise=${exercise?.id}, listening=$listening, result=${result?.decision}, mic=$mic, message=$message)"
}

/**
 * The speech trainer (M09a): live meters, one attempt at a time, the reached-sound map and the
 * calibration. Listening runs only while the trainer is in front; an attempt cut off by leaving or
 * closing the app is dropped and credits nothing. The only audio stored is the best take of each
 * exercise (M09d), on this phone; the last take stays in memory until the next one, for the
 * comparison. Used on the main thread.
 */
class TrainerController(
    private val store: ProgressStore,
    /** The exercise set of a language, or null when this version ships none. */
    private val loadSet: (TrainerLanguage) -> ExerciseSet?,
    private val settings: TrainerSettings,
    private val haptics: Haptics,
    /** Whether the microphone may be used now (RECORD_AUDIO granted). */
    private val hasMic: () -> Boolean,
    /** Frees the microphone before listening: captions stop. */
    private val beforeListen: () -> Unit = {},
    private val source: () -> AudioSource = { MicrophoneAudioSource(STEP_SAMPLES) },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val clock: () -> Long = System::currentTimeMillis,
    /** The practice words of a language (M09d), or null when this version ships none. */
    private val loadWords: (TrainerLanguage) -> ExerciseSet? = { null },
    private val modelVoice: ModelVoice = NoModelVoice,
    /** The text an exercise shows, which the model voice says. */
    private val textOf: (Exercise) -> String = { it.id },
) {
    private val _ui = MutableStateFlow(
        TrainerUi(language = settings.language.value, vibrate = settings.vibrate.value, canVibrate = haptics.available, notice = !settings.noticeSeen),
    )
    val ui: StateFlow<TrainerUi> = _ui.asStateFlow()

    private var recorder: Job? = null
    private var loading: Job? = null
    private val saving = Mutex()
    private var compareJob: Job? = null
    private val modelCalibrations = HashMap<TrainerLanguage, VowelCalibration>()

    /**
     * The last scored take, kept in memory only, for the comparison. When it became the best take,
     * [previous] holds the best take it replaced (read before the file was overwritten).
     */
    private class LastTake(
        val exercise: Exercise,
        val samples: ShortArray,
        val strip: TakeStrip,
        val becameBest: Boolean,
        /** The sound was reached before this take; a take that reaches it still gets the model voice. */
        val reachedBefore: Boolean,
    ) {
        var previous: ShortArray? = null
        var previousAtMs: Long? = null
    }
    private var last: LastTake? = null

    /** Listening is allowed only while the trainer is in front. */
    private var inFront = false

    /** Counts stops; an attempt analysed across a stop belongs to the past and is dropped. */
    private var generation = 0

    /** The trainer came to the front: loads once, then listens on the practice page. */
    fun enter() {
        inFront = true
        if (_ui.value.loaded) {
            listen()
            return
        }
        if (loading != null) return
        loading = scope.launch {
            val loaded = withContext(Dispatchers.IO) { store.load() }
            val message = when (loaded) {
                is ProgressStore.Loaded.SetAside -> if (loaded.newer) TrainerMessage.PROGRESS_NEWER else TrainerMessage.PROGRESS_SET_ASIDE
                is ProgressStore.Loaded.Migrated -> if (loaded.saved) null else TrainerMessage.SAVE_FAILED
                is ProgressStore.Loaded.Fresh -> null
            }
            val language = _ui.value.language
            val set = withContext(Dispatchers.IO) { loadSet(language) }
            val words = withContext(Dispatchers.IO) { loadWords(language) }
            _ui.update {
                it.copy(loaded = true, progress = loaded.progress, set = set, words = words, message = message,
                    exercise = set?.let { s -> ReachedMap.next(loaded.progress, s, null, null, false)?.exercise })
            }
            loading = null
            listen()
        }
    }

    /**
     * The trainer left the front, or the app closed: listening stops, and an attempt cut off or
     * still being measured is dropped, unscored. Nothing it heard is kept.
     */
    fun leave() {
        inFront = false
        stopListening()
    }

    private fun stopListening() {
        generation++
        recorder?.cancel()
        recorder = null
        _ui.update { it.copy(listening = false, analysing = false, reading = null, trail = emptyList()) }
    }

    fun setLanguage(language: TrainerLanguage) {
        if (language == _ui.value.language) return
        stopListening()
        settings.setLanguage(language)
        scope.launch {
            val set = withContext(Dispatchers.IO) { loadSet(language) }
            val words = withContext(Dispatchers.IO) { loadWords(language) }
            last = null
            _ui.update {
                it.copy(language = language, set = set, words = words, wordMode = false, compare = null, canCompare = false,
                    page = if (it.page == TrainerPage.COMPARE) TrainerPage.PRACTICE else it.page,
                    result = null, selected = null, calibration = CalibrationUi(),
                    exercise = set?.let { s -> ReachedMap.next(it.progress, s, null, null, false)?.exercise })
            }
            listen()
        }
    }

    fun showPage(page: TrainerPage) {
        if (page == _ui.value.page) return
        stopListening()
        _ui.update { it.copy(page = page, calibration = if (page == TrainerPage.CALIBRATION) CalibrationUi() else it.calibration) }
        listen()
    }

    /** Practise [exercise], chosen on the map. */
    fun practise(exercise: Exercise) {
        stopListening()
        _ui.update { it.copy(page = TrainerPage.PRACTICE, exercise = exercise, result = null, selected = exercise.unitKey, wordMode = false, compare = null) }
        listen()
    }

    fun select(unit: String) = _ui.update { it.copy(selected = unit) }

    /** After a result: the sound it offers next. */
    fun next() {
        val next = _ui.value.result?.next ?: _ui.value.exercise
        _ui.update { it.copy(result = null, exercise = next, canCompare = false) }
        listen()
    }

    /** Another try of the same sound, from the result or from the comparison. */
    fun tryAgain() {
        _ui.update { it.copy(result = null, page = TrainerPage.PRACTICE, compare = null, canCompare = false) }
        listen()
    }

    // Practice words (M09d).

    /** Chooses [id] as a practice word, at the end of the order, or unchooses it. */
    fun toggleWord(id: String) {
        val ui = _ui.value
        if (ui.words?.byId(id) == null) return
        val lp = ui.progress.of(ui.language)
        val words = if (id in lp.words) lp.words - id else lp.words + id
        val progress = ui.progress.with(ui.language, lp.copy(words = words))
        _ui.update { it.copy(progress = progress) }
        save(progress)
    }

    /** Practice of the chosen words, in the order chosen; nothing happens with none chosen. */
    fun practiseWords() {
        val first = _ui.value.chosen.firstOrNull() ?: return
        stopListening()
        _ui.update { it.copy(page = TrainerPage.PRACTICE, exercise = first, result = null, wordMode = true, compare = null, canCompare = false) }
        listen()
    }

    /** In word practice: the chosen word after [current], from the start again after the last. */
    private fun nextWord(ui: TrainerUi, current: Exercise): Exercise? {
        val chosen = ui.chosen
        if (chosen.isEmpty()) return null
        val i = chosen.indexOf(current)
        return chosen[(i + 1) % chosen.size]
    }

    // Comparison (M09d).

    /** Opens the comparison of the last take with the best take. */
    fun compare() {
        val take = last ?: return
        stopListening()
        val ui = _ui.value
        val offered = !take.reachedBefore
        _ui.update {
            it.copy(page = TrainerPage.COMPARE, compare = CompareUi(
                exercise = take.exercise, modelOffered = offered, take = take.strip,
                takeVowel = vowelId(ui, take.strip.vowel),
                goal = Goal.of(take.exercise, SoundInventory.of(ui.language)),
            ))
        }
        compareWith(CompareReference.BEST)
    }

    /** Switches the reference; the model voice only for a sound not reached yet. */
    fun compareWith(reference: CompareReference) {
        val take = last ?: return
        val current = _ui.value.compare ?: return
        if (reference == CompareReference.MODEL && !current.modelOffered) return
        _ui.update { it.copy(compare = it.compare?.copy(reference = reference, loading = true, referenceStrip = null, comparison = null)) }
        compareJob?.cancel()
        compareJob = scope.launch {
            val ui = _ui.value
            var noVoice = false
            var ref: Reference? = null
            if (reference == CompareReference.MODEL) {
                ref = modelReference(ui, take.exercise)
                noVoice = ref == null
            }
            // The best take, also when the model voice cannot be made.
            if (ref == null) ref = bestReference(ui, take)
            val comparison = ref?.let { r -> withContext(Dispatchers.Default) { TakeComparer.compare(take.strip, r.strip) } }
            _ui.update {
                it.copy(compare = it.compare?.copy(
                    reference = if (noVoice) CompareReference.BEST else reference,
                    loading = false, noVoice = noVoice, noBest = ref == null,
                    referenceStrip = ref?.strip, referenceVowel = vowelId(ui, ref?.strip?.vowel), referenceAtMs = ref?.atMs,
                    comparison = comparison,
                ))
            }
        }
    }

    /** Back from the comparison to the result it was opened from. */
    fun closeCompare() {
        compareJob?.cancel()
        _ui.update { it.copy(page = TrainerPage.PRACTICE, compare = null) }
    }

    private class Reference(val strip: TakeStrip, val atMs: Long?)

    /**
     * The best take to compare with. When the last take became the best, the one it replaced is the
     * reference; with none before it there is nothing to compare with yet.
     */
    private suspend fun bestReference(ui: TrainerUi, take: LastTake): Reference? {
        // Waits for the save of the last take, so the file read is the one the progress records.
        val (samples, atMs) = saving.withLock {
            if (take.becameBest) take.previous to take.previousAtMs
            else withContext(Dispatchers.IO) { store.best.load(ui.language, take.exercise.id) } to ui.progress.of(ui.language).best[take.exercise.id]?.atMs
        }
        if (samples == null || atMs == null) return null
        val strip = withContext(Dispatchers.Default) { Strips.analyze(samples).second }
        return if (strip.isEmpty) null else Reference(strip, atMs)
    }

    /** The model voice saying the exercise, its vowel carried into the user's vowel map; null with no offline voice. */
    private suspend fun modelReference(ui: TrainerUi, exercise: Exercise): Reference? {
        val samples = modelVoice.say(ui.language, textOf(exercise), exercise.id) ?: return null
        val strip = withContext(Dispatchers.Default) { Strips.analyze(samples).second }
        if (strip.isEmpty) return null
        val user = ui.progress.of(ui.language).calibration
        return Reference(Strips.mapped(strip, modelCalibration(ui.language), user), null)
    }

    /** The model voice's own vowel space, measured once per language from its calibration words. */
    private suspend fun modelCalibration(language: TrainerLanguage): VowelCalibration? {
        modelCalibrations[language]?.let { return it }
        val vowels = ModelCalibration.WORDS.getValue(language).mapValues { (vowel, word) ->
            modelVoice.say(language, word, "cal_$vowel")?.let { s -> withContext(Dispatchers.Default) { Strips.analyze(s).first.vowel } }
        }
        return ModelCalibration.of(language, vowels)?.also { modelCalibrations[language] = it }
    }

    private fun vowelId(ui: TrainerUi, point: VowelPoint?): String? =
        point?.let { p -> ui.progress.of(ui.language).calibration?.classify(p) }

    /** A sound that is not scored was practised with the drawing: it counts on the map. */
    fun practised() {
        val ui = _ui.value
        val exercise = ui.exercise ?: return
        val set = ui.set ?: return
        val decision = Decision(exercise.consonant, exercise.vowel, exercise.consonant, exercise.vowel, false, false, true)
        val credit = ReachedMap.credit(ui.progress, set, exercise, decision, clock())
        val next = if (ui.wordMode) nextWord(ui, exercise) else ReachedMap.next(credit.progress, set, exercise, credit, true)?.exercise
        _ui.update { it.copy(progress = credit.progress, exercise = next) }
        save(credit.progress)
        listen()
    }

    fun skip() {
        val ui = _ui.value
        val set = ui.set ?: return
        val current = ui.exercise
        val next = if (ui.wordMode && current != null) nextWord(ui, current) else ReachedMap.next(ui.progress, set, current, null, true)?.exercise
        _ui.update { it.copy(result = null, exercise = next, canCompare = false) }
        listen()
    }

    /**
     * Starts listening when the page has something to hear: practice without a result showing, or
     * a calibration step. Not while the trainer is behind another screen, and not without the
     * microphone permission.
     */
    fun listen() {
        val ui = _ui.value
        // Nothing is heard before the practice-aid notice is accepted (M09b).
        if (!inFront || !ui.loaded || ui.notice || recorder != null) return
        if (ui.page != TrainerPage.PRACTICE && ui.page != TrainerPage.CALIBRATION) return
        if (ui.page == TrainerPage.PRACTICE && (ui.exercise == null || ui.result != null)) return
        if (!hasMic()) {
            _ui.update { it.copy(mic = MicProblem.DENIED, listening = false) }
            return
        }
        beforeListen()
        val lp = ui.progress.of(ui.language)
        val meter = TrainerMeter(lp.calibration, STEP_SAMPLES, lp.sibilants)
        val segmenter = AttemptSegmenter()
        // A new microphone each attempt: its first 300 ms (digital silence, then a click) are dropped.
        val start = MicStart()
        _ui.update { it.copy(listening = true, mic = null, reading = null, trail = emptyList()) }
        recorder = scope.launch {
            try {
                var previous: MeterReading? = null
                // The meter and the segmenter run off the main thread every 20 ms; only their
                // readings and a finished attempt come back to update the screen.
                source().frames.transform { raw ->
                    val frame = start.pass(raw) ?: return@transform
                    var i = 0
                    while (i < frame.size) {
                        val chunk = frame.copyOfRange(i, minOf(i + STEP_SAMPLES, frame.size))
                        i += STEP_SAMPLES
                        val reading = meter.feed(chunk)
                        emit(Step(reading, segmenter.feed(chunk, reading.sounding)))
                    }
                }.flowOn(Dispatchers.Default).collect { step ->
                    val reading = step.reading
                    if (_ui.value.vibrate) VibrationCues.live(previous, reading)?.let { haptics.play(VibrationCues.pattern(it)) }
                    previous = reading
                    step.attempt?.let { throw AttemptTaken(it) }
                    _ui.update { u -> u.copy(reading = reading, trail = reading.vowel?.let { v -> (u.trail + v).takeLast(TRAIL) } ?: u.trail) }
                }
                // The source ended by itself: nothing more to hear.
                recorder = null
                _ui.update { it.copy(listening = false) }
            } catch (e: AttemptTaken) {
                recorder = null
                _ui.update { it.copy(listening = false, analysing = true) }
                attempt(e.samples)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The microphone would not open or stopped: most often another app holds it.
                recorder = null
                _ui.update { it.copy(listening = false, reading = null, mic = MicProblem.BUSY) }
            }
        }
    }

    /** The microphone permission was refused. */
    fun micDenied() {
        stopListening()
        _ui.update { it.copy(mic = MicProblem.DENIED) }
    }

    fun setVibrate(on: Boolean) {
        if (!haptics.available) return
        settings.setVibrate(on)
        _ui.update { it.copy(vibrate = on) }
    }

    fun dismissMessage() = _ui.update { it.copy(message = null) }

    /**
     * The practice-aid notice was accepted (Start, or the sheet closed by the user): it is not shown
     * again on its own, and listening may start.
     */
    fun acceptNotice() {
        settings.setNoticeSeen()
        _ui.update { it.copy(notice = false) }
        listen()
    }

    /** The "A practice aid" line: shows the notice again; listening waits until it is closed. */
    fun showNotice() {
        stopListening()
        _ui.update { it.copy(notice = true) }
    }

    // Calibration.

    /** Records the take of [step] (an index into [CalibrationUi.STEPS]); tapping a done step redoes it. */
    fun recordStep(step: Int) {
        if (step !in CalibrationUi.STEPS.indices) return
        stopListening()
        _ui.update { it.copy(calibration = it.calibration.copy(step = step, refusal = null, missed = false)) }
        listen()
    }

    /** Stop on the recorder: the take so far is dropped. */
    fun stopStep() = stopListening()

    /** Saves the vowels and the s and sh, or refuses with what to record again. */
    fun saveCalibration() {
        val ui = _ui.value
        val cal = ui.calibration
        val vowelResult = VowelCalibrator.calibrate(ui.language, cal.vowels.mapValues { listOf(it.value) })
        val sibResult = SibilantCalibrator.calibrate(listOfNotNull(cal.peaks["s"]), listOfNotNull(cal.peaks["sh"]))
        val missing = (vowelResult as? VowelCalibrator.Result.TooFew)?.missing.orEmpty() +
            (sibResult as? SibilantCalibrator.Result.Missing)?.missing.orEmpty()
        val refusal = when {
            missing.isNotEmpty() -> CalibrationRefusal.Missing(missing)
            vowelResult is VowelCalibrator.Result.TooClose -> CalibrationRefusal.Alike(vowelResult.first, vowelResult.second)
            sibResult is SibilantCalibrator.Result.TooClose -> CalibrationRefusal.Alike("s", "sh")
            else -> null
        }
        if (refusal != null) {
            stopListening()
            _ui.update { it.copy(calibration = it.calibration.copy(refusal = refusal)) }
            return
        }
        val lp = ui.progress.of(ui.language).copy(
            calibration = (vowelResult as VowelCalibrator.Result.Ok).calibration,
            sibilants = (sibResult as SibilantCalibrator.Result.Ok).calibration,
        )
        val progress = ui.progress.with(ui.language, lp)
        stopListening()
        _ui.update { it.copy(progress = progress, calibration = CalibrationUi(), page = TrainerPage.PRACTICE) }
        save(progress)
        listen()
    }

    // Attempts.

    /** One 20 ms step of the live meter, and the attempt it ended, if any. */
    private class Step(val reading: MeterReading, val attempt: ShortArray?)

    private class AttemptTaken(val samples: ShortArray) : RuntimeException() {
        override fun fillInStackTrace(): Throwable = this
    }

    private fun attempt(samples: ShortArray) {
        val taken = generation
        scope.launch {
            // One pass over the frames gives both the measures and the comparison strip (M09d).
            val (measures, strip) = withContext(Dispatchers.Default) { Strips.analyze(samples) }
            // Left or stopped while measuring: the attempt is dropped.
            if (taken != generation) return@launch
            _ui.update { it.copy(analysing = false) }
            if (_ui.value.page == TrainerPage.CALIBRATION) calibrationTake(measures) else practiceTake(measures, samples, strip)
        }
    }

    private fun calibrationTake(m: AttemptMeasures) {
        val cal = _ui.value.calibration
        val step = CalibrationUi.STEPS[cal.step]
        val updated = when {
            step in SoundInventory.CALIBRATION_VOWELS && m.vowel != null -> cal.copy(vowels = cal.vowels + (step to m.vowel!!), missed = false)
            step !in SoundInventory.CALIBRATION_VOWELS && m.hissPeakHz != null -> cal.copy(peaks = cal.peaks + (step to m.hissPeakHz!!), missed = false)
            else -> cal.copy(missed = true)
        }
        // On to the next step not yet recorded; a missed take asks for the same step again.
        val nextStep = if (updated.missed) cal.step else CalibrationUi.STEPS.indices.firstOrNull { !updated.done(CalibrationUi.STEPS[it]) }
        _ui.update { it.copy(calibration = updated.copy(step = nextStep ?: updated.step)) }
        if (nextStep != null) listen()
    }

    private fun practiceTake(m: AttemptMeasures, samples: ShortArray, strip: TakeStrip) {
        val ui = _ui.value
        val exercise = ui.exercise ?: return
        val set = ui.set ?: return
        // Sounds that are not scored never get a verdict: listening simply goes on.
        if (!exercise.scored || !m.heard) {
            listen()
            return
        }
        val lang = ui.language
        val lp = ui.progress.of(lang)
        val inventory = SoundInventory.of(lang)
        val decision = SoundDecider(inventory).decide(exercise.consonant, exercise.vowel, m, lp.calibration, lp.sibilants)
        val now = clock()
        val credit = ReachedMap.credit(ui.progress, set, exercise, decision, now)
        val next = when {
            !ui.wordMode -> ReachedMap.next(credit.progress, set, exercise, credit, decision.matched)?.exercise
            decision.matched -> nextWord(ui, exercise)
            else -> exercise
        }
        // The best take of this exercise is replaced only by a strictly better one (M09d).
        val tier = BestTakes.tier(decision)
        val old = lp.best[exercise.id]
        val becomesBest = BestTakes.replaces(tier, old)
        val progress = if (becomesBest) {
            val clp = credit.progress.of(lang)
            credit.progress.with(lang, clp.copy(best = clp.best + (exercise.id to BestTake(tier!!, now))))
        } else {
            credit.progress
        }
        val take = LastTake(exercise, samples, strip, becomesBest, reachedBefore = lp.reached[exercise.unitKey] != null)
        last = take
        val result = AttemptResult(exercise, decision, AttemptFeedback.measured(inventory, decision, m), credit.unit, credit.discovery, next)
        if (ui.vibrate) VibrationCues.result(decision)?.let { haptics.play(VibrationCues.pattern(it)) }
        _ui.update { it.copy(progress = progress, result = result, reading = null, trail = emptyList(), canCompare = !strip.isEmpty) }
        when {
            becomesBest -> saveBest(progress, lang, take, old)
            credit.unit != null -> save(progress)
        }
    }

    private fun save(progress: TrainerProgress) {
        // One save at a time, in order, so an older progress never lands after a newer one.
        scope.launch {
            val saved = saving.withLock { withContext(Dispatchers.IO) { store.save(progress) } }
            if (saved is ProgressStore.Saved.Failed) _ui.update { it.copy(message = TrainerMessage.SAVE_FAILED) }
        }
    }

    /**
     * Writes the new best take, then the progress that records it, inside the saving lock. The take
     * it replaces is read first, for the comparison. When the recording cannot be written, the old
     * record is put back, so the progress never names a take that is not there.
     */
    private fun saveBest(progress: TrainerProgress, lang: TrainerLanguage, take: LastTake, old: BestTake?) {
        val id = take.exercise.id
        scope.launch {
            // Null: all saved. False: the recording was refused. True: only the progress was refused.
            val outcome: Boolean? = saving.withLock {
                withContext(Dispatchers.IO) {
                    if (old != null) {
                        take.previous = store.best.load(lang, id)
                        take.previousAtMs = old.atMs.takeIf { take.previous != null }
                    }
                    if (!store.best.save(lang, id, take.samples)) {
                        // The rest of the progress (a reached sound) is still saved, with the old record.
                        store.save(withBest(progress, lang, id, old))
                        false
                    } else if (store.save(progress) is ProgressStore.Saved.Failed) {
                        true
                    } else {
                        null
                    }
                }
            }
            if (outcome == null) return@launch
            // A refused recording: the screen goes back to the old best take too.
            _ui.update {
                it.copy(message = TrainerMessage.SAVE_FAILED, progress = if (outcome) it.progress else withBest(it.progress, lang, id, old))
            }
        }
    }

    private fun withBest(p: TrainerProgress, lang: TrainerLanguage, id: String, best: BestTake?): TrainerProgress {
        val lp = p.of(lang)
        return p.with(lang, lp.copy(best = if (best == null) lp.best - id else lp.best + (id to best)))
    }

    companion object {
        /** 20 ms at 16 kHz: the live meters step at this rate. */
        const val STEP_SAMPLES = 320
        const val TRAIL = 8
    }
}
