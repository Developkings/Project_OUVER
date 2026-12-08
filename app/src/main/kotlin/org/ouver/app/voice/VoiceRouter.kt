package org.ouver.app.voice

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import org.ouver.core.speech.AudioClip
import org.ouver.core.speech.Caption
import org.ouver.core.voice.SpeakerConversation
import org.ouver.core.voice.SpeakerDecision
import org.ouver.core.voice.SpeakerTracker
import org.ouver.core.voice.VoiceSettings

/**
 * The wearer's own sentences, as audio, while "Hide my own speech" is on. They are not captioned;
 * a later feature (the reply assistant) reads them here. Only the newest few wait for a slow reader.
 */
object WearerSpeech {
    private val _clips = MutableSharedFlow<AudioClip>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val clips: Flow<AudioClip> = _clips.asSharedFlow()

    /** Sentences handed over since the app started; a count for the status dump, never the audio. */
    @Volatile
    var count = 0L
        private set

    fun emit(clip: AudioClip) {
        count++
        _clips.tryEmit(clip)
    }
}

/**
 * Applies the voice settings to captions: decides who said each final caption, sends the wearer's
 * sentences to [WearerSpeech] instead of the screen, and labels the rest. The tracker is made again
 * whenever the known voices or the settings change, so a voice deleted while captions run is never
 * named again. Used on one thread (the caption service's main thread).
 *
 * @param takeClip the audio of the sentence that ended at the given audio time (VoskSpeechEngine.takeClip).
 */
class VoiceRouter(private val takeClip: (Long) -> AudioClip?, private val wearer: (AudioClip) -> Unit = WearerSpeech::emit) {
    private var tracker: SpeakerTracker? = null

    // Kept across tracker rebuilds, so Speaker A stays A within one conversation (M04d).
    private val conversation = SpeakerConversation()

    var settings: VoiceSettings = VoiceSettings()
        private set

    fun update(voices: List<KnownVoice>, settings: VoiceSettings) {
        this.settings = settings
        val colours = voices.associate { it.id to it.color }
        tracker = if (settings.any) SpeakerTracker(voices.map { it.profile }, settings, conversation) { colours[it.id] ?: 0 } else null
    }

    /** What to do with [caption]. On [SpeakerDecision.Wearer] its audio has already gone to [WearerSpeech]. */
    fun route(caption: Caption, nowMs: Long): SpeakerDecision {
        val t = tracker ?: return SpeakerDecision.Show(null)
        val decision = t.decide(caption, nowMs)
        if (decision == SpeakerDecision.Wearer) takeClip(caption.timeMs)?.let(wearer)
        return decision
    }
}
