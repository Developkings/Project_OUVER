package org.ouver.app.voice

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.ouver.app.speech.VoskSpeechEngine
import org.ouver.core.speech.AudioSource
import org.ouver.core.speech.Language
import org.ouver.core.voice.Enrolment
import org.ouver.core.voice.VoiceRules
import java.io.File

/** Whose voice is being recorded. [color] is the caption colour (ARGB). */
data class Enrollee(val name: String, val color: Int, val isWearer: Boolean)

sealed interface EnrolState {
    data object Idle : EnrolState

    /** Recording: [kept] good sentences so far; [tooShort] when the last one was too short to use. */
    data class Recording(val who: Enrollee, val kept: Int, val listening: Boolean, val tooShort: Boolean) : EnrolState

    data class Saved(val who: Enrollee, val id: Long) : EnrolState

    /** The microphone, the model or the write failed. Nothing was kept. */
    data class Failed(val who: Enrollee) : EnrolState
}

/**
 * Records a voice: the wearer's, or another person's after they agreed to the consent notice.
 * Sentences are kept in memory only; the profile is written once all [VoiceRules.ENROL_VECTORS]
 * were heard. Cancelling, or the app closing, drops them and saves nothing.
 *
 * @param newEngine makes a recognition engine; one is made per enrolment and closed after it.
 */
class VoiceEnroller(
    private val store: VoiceStore,
    private val speakerDir: () -> File?,
    private val newEngine: () -> VoskSpeechEngine,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    private val _state = MutableStateFlow<EnrolState>(EnrolState.Idle)
    val state: StateFlow<EnrolState> = _state.asStateFlow()

    private var job: Job? = null
    private var engine: VoskSpeechEngine? = null

    /** Records the wearer's own voice; a new one replaces the old. False when it cannot start. */
    fun startWearer(color: Int, language: Language, source: AudioSource): Boolean =
        start(Enrollee("", color, isWearer = true), language, source)

    /**
     * Records another person. Refused unless [consentConfirmed]: the person must have read and agreed
     * to the consent notice first. Also refused without a name.
     */
    fun startPerson(name: String, color: Int, consentConfirmed: Boolean, language: Language, source: AudioSource): Boolean {
        if (!consentConfirmed) return false
        val clean = name.trim().take(VoiceStore.MAX_NAME)
        if (clean.isEmpty()) return false
        return start(Enrollee(clean, color, isWearer = false), language, source)
    }

    /** Stops and forgets every sentence heard so far. */
    fun cancel() {
        stopEngine()
        _state.value = EnrolState.Idle
    }

    /** Leaves the saved or failed screen. */
    fun dismiss() {
        if (_state.value !is EnrolState.Recording) _state.value = EnrolState.Idle
    }

    private fun start(who: Enrollee, language: Language, source: AudioSource): Boolean {
        if (_state.value is EnrolState.Recording) return false
        val dir = speakerDir() ?: return false
        val enrolment = Enrolment()
        val e = newEngine().also { engine = it }
        e.speakerDir = dir
        e.keepClips = false
        _state.value = EnrolState.Recording(who, 0, listening = false, tooShort = false)
        job = scope.launch {
            launch {
                e.state.collect { s ->
                    val now = _state.value
                    if (now is EnrolState.Recording) _state.value = now.copy(listening = s == VoskSpeechEngine.State.LISTENING)
                }
            }
            launch {
                e.results.collect { caption ->
                    if (!caption.isFinal || _state.value !is EnrolState.Recording) return@collect
                    when (enrolment.add(caption.voice)) {
                        Enrolment.Step.TOO_SHORT -> update { it.copy(tooShort = true) }
                        Enrolment.Step.KEPT -> update { it.copy(kept = enrolment.count, tooShort = false) }
                        Enrolment.Step.DONE -> save(who, enrolment)
                    }
                }
            }
            launch {
                // The audio ended or failed before four sentences were heard: nothing is saved.
                e.state.first { it == VoskSpeechEngine.State.LISTENING }
                e.state.first { it == VoskSpeechEngine.State.IDLE }
                if (_state.value is EnrolState.Recording) {
                    stopEngine()
                    _state.value = EnrolState.Failed(who)
                }
            }
            e.start(source, language)
        }
        return true
    }

    private fun save(who: Enrollee, enrolment: Enrolment) {
        val vectors = enrolment.result() ?: return
        stopEngine()
        scope.launch {
            val id = store.save(who.name, who.color, who.isWearer, vectors)
            _state.value = if (id != null) EnrolState.Saved(who, id) else EnrolState.Failed(who)
        }
    }

    private inline fun update(change: (EnrolState.Recording) -> EnrolState.Recording) {
        val now = _state.value
        if (now is EnrolState.Recording) _state.value = change(now)
    }

    private fun stopEngine() {
        val j = job
        job = null
        engine?.close()
        engine = null
        // Cancelled last: this may run inside the job itself.
        j?.cancel()
    }
}
