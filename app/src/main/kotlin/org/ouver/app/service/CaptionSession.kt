package org.ouver.app.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.ouver.core.speech.Caption
import org.ouver.core.speech.Language
import org.ouver.core.speech.Transcript
import org.ouver.core.voice.SpeakerLabel

/** Why captions stopped or could not start. Each maps to one message in strings.xml. */
enum class CaptionError { MIC_PERMISSION, MIC_UNAVAILABLE, MODEL_MISSING, ENGINE, SERVICE_START }

enum class SessionPhase { IDLE, LOADING, LISTENING }

data class SessionState(
    val phase: SessionPhase = SessionPhase.IDLE,
    val language: Language? = null,
    val transcript: Transcript = Transcript(),
    val error: CaptionError? = null,
    /** Final captions received in this session; for the status dump, never the words themselves. */
    val finalCount: Int = 0,
    /** Audio time of the newest caption, in milliseconds since the engine started. */
    val audioMs: Long = 0,
    /** "Call me" mode is on and no name was heard yet: the screen shows the waiting panel. */
    val waitingForName: Boolean = false,
)

/**
 * The captions of the running session, shared by the service (which writes) and the screen (which
 * reads). It lives as long as the app process, so turning the phone keeps the text.
 */
object CaptionSession {
    private val _state = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = _state.asStateFlow()

    fun begin(language: Language) = _state.update {
        // A new language starts a fresh transcript; the same language continues the old one.
        val transcript = if (it.language == language) it.transcript else Transcript()
        SessionState(SessionPhase.LOADING, language, transcript, null)
    }

    fun phase(phase: SessionPhase) = _state.update { it.copy(phase = phase) }

    /** Adds [caption]; a final line keeps [speaker], the label the voice settings gave it (M04c). */
    fun caption(caption: Caption, speaker: SpeakerLabel? = null) = _state.update {
        it.copy(
            transcript = it.transcript.with(caption, speaker = speaker),
            finalCount = it.finalCount + if (caption.isFinal) 1 else 0,
            audioMs = caption.timeMs,
        )
    }

    /**
     * A word the sound dictionary spoke for the wearer (M08): a line of the phone's conversation only,
     * not counted as a caption, not stored and not sent out. The line still being heard is kept.
     */
    fun dictionaryLine(text: String) = saidLine(text, SpeakerLabel.FromDictionary)

    /** Text the app said for the wearer from the typing field or the Warning button (M13a-5), shown as [dictionaryLine]. */
    fun typedLine(text: String) = saidLine(text, SpeakerLabel.Typed)

    private fun saidLine(text: String, speaker: SpeakerLabel) = _state.update {
        val pending = it.transcript.pending
        it.copy(transcript = it.transcript.with(Caption(text, isFinal = true, timeMs = it.audioMs), speaker = speaker).copy(pending = pending))
    }

    /** The live line was the wearer's own speech: it goes, and is not captioned. */
    fun dropPending() = _state.update { it.copy(transcript = it.transcript.withoutPending()) }

    fun waitingForName(waiting: Boolean) = _state.update { it.copy(waitingForName = waiting) }

    fun fail(error: CaptionError) = _state.update { it.copy(phase = SessionPhase.IDLE, error = error) }

    fun end() = _state.update { it.copy(phase = SessionPhase.IDLE, waitingForName = false) }
}
