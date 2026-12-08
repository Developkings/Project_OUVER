package org.ouver.core.voice

import org.ouver.core.history.HistoryRules
import org.ouver.core.speech.Caption

/**
 * The three voice settings (M04c). Each is separate and off until the user sets it up:
 * [hideWearer] needs the wearer's voice, [showNames] needs at least one known voice, [showChanges] needs nothing.
 */
data class VoiceSettings(val hideWearer: Boolean = false, val showChanges: Boolean = false, val showNames: Boolean = false) {
    /** True when any setting needs the speaker model to run. */
    val any: Boolean get() = hideWearer || showChanges || showNames
}

/** Who a caption line is shown as. Encoded into the history's speaker column by [encode]. */
sealed interface SpeakerLabel {
    /** A known person, shown by name in their chosen colour. */
    data class Named(val profileId: Long, val name: String, val color: Int) : SpeakerLabel

    /** An unknown voice of this conversation: 0 is Speaker A. */
    data class Letter(val index: Int) : SpeakerLabel {
        val letter: Char get() = 'A' + index
    }

    /** The wearer, when their speech is shown (hiding off) and speaker changes are marked (M04d). */
    data object Wearer : SpeakerLabel

    /**
     * A word the sound dictionary spoke for the wearer (M08). Shown in the phone's conversation only:
     * never stored in the history or sent to the display or monocle (user's choice, 2026-12-05).
     */
    data object FromDictionary : SpeakerLabel

    /**
     * Text the wearer typed and the app said aloud (M13a-5: Speak is part of Captions). Shown in the
     * phone's conversation only, like [FromDictionary].
     */
    data object Typed : SpeakerLabel

    fun encode(): String = when (this) {
        is Named -> "$NAMED$profileId:$color:$name"
        is Letter -> "$LETTER$index"
        Wearer -> WEARER
        FromDictionary -> DICTIONARY
        Typed -> TYPED
    }

    companion object {
        private const val NAMED = "n:"
        private const val LETTER = "l:"
        private const val WEARER = "w:"
        private const val DICTIONARY = "d:"
        private const val TYPED = "t:"

        /** The label a history row holds, or null for none or an unreadable value. */
        fun decode(value: String?): SpeakerLabel? {
            if (value == null) return null
            if (value == WEARER) return Wearer
            if (value == DICTIONARY) return FromDictionary
            if (value == TYPED) return Typed
            if (value.startsWith(LETTER)) {
                val i = value.removePrefix(LETTER).toIntOrNull() ?: return null
                return if (i in 0 until VoiceRules.MAX_GROUPS) Letter(i) else null
            }
            if (value.startsWith(NAMED)) {
                val parts = value.removePrefix(NAMED).split(':', limit = 3)
                if (parts.size != 3) return null
                val id = parts[0].toLongOrNull() ?: return null
                val color = parts[1].toIntOrNull() ?: return null
                return Named(id, parts[2], color)
            }
            return null
        }
    }
}

/** What happens to a final caption. */
sealed interface SpeakerDecision {
    /** The wearer said it and "hide my own speech" is on: not captioned, handed to WearerSpeech. */
    data object Wearer : SpeakerDecision

    /**
     * A partial caption while the wearer's speech is hidden: not shown anywhere. The speaker model
     * tells who spoke only when the sentence ends, so a live line could be the wearer's (M04d).
     */
    data object Hold : SpeakerDecision

    /** Shown, with [label] or with none. */
    data class Show(val label: SpeakerLabel?) : SpeakerDecision
}

/**
 * The Speaker A, B, C groups of the conversation in progress and when it was last heard. It outlives
 * a [SpeakerTracker], which is made again whenever a setting or a known voice changes (M04d).
 */
class SpeakerConversation {
    internal val groups = SpeakerGroups()
    internal var lastMs: Long? = null
}

/**
 * Turns a final caption's voice into a decision, following the user's [VoiceSettings].
 * A profile is only matched for a setting that uses it, so a voice the user chose not to name is
 * grouped like any unknown voice. [colorOf] gives a known person's caption colour.
 */
class SpeakerTracker(
    profiles: List<VoiceProfile>,
    private val settings: VoiceSettings,
    private val conversation: SpeakerConversation = SpeakerConversation(),
    private val colorOf: (VoiceProfile) -> Int = { 0 },
) {
    // The wearer is matched to hide them, or to label them as themselves when changes are marked.
    private val matcher = VoiceMatcher(
        profiles.filter { (it.isWearer && (settings.hideWearer || settings.showChanges)) || (!it.isWearer && settings.showNames) },
    )
    private val hidesWearer = settings.hideWearer && profiles.any { it.isWearer }
    private val groups = conversation.groups

    /** [nowMs] is wall-clock time; after a long pause a new conversation starts from Speaker A. */
    fun decide(caption: Caption, nowMs: Long): SpeakerDecision {
        conversation.lastMs?.let { if (nowMs - it > HistoryRules.CONVERSATION_GAP_MS) groups.reset() }
        conversation.lastMs = nowMs
        if (!caption.isFinal) return if (hidesWearer) SpeakerDecision.Hold else SpeakerDecision.Show(null)
        val voice = caption.voice
        if (voice == null || !settings.any) return SpeakerDecision.Show(null)
        return when (val m = matcher.match(voice)) {
            is VoiceMatch.Known ->
                if (m.profile.isWearer) {
                    if (settings.hideWearer) SpeakerDecision.Wearer else SpeakerDecision.Show(SpeakerLabel.Wearer)
                } else {
                    SpeakerDecision.Show(SpeakerLabel.Named(m.profile.id, m.profile.name, colorOf(m.profile)))
                }
            VoiceMatch.Unsure -> SpeakerDecision.Show(null)
            VoiceMatch.Unknown ->
                if (settings.showChanges) SpeakerDecision.Show(groups.assign(voice)?.let { SpeakerLabel.Letter(it) })
                else SpeakerDecision.Show(null)
        }
    }

    /** A new conversation: unknown voices are numbered from A again. */
    fun newConversation() {
        groups.reset()
        conversation.lastMs = null
    }
}

/**
 * Collects the wearer's or another person's enrolment sentences. Nothing is stored until [result]
 * is taken and saved by the caller; cancelling or closing the app simply drops this object.
 */
class Enrolment(private val needed: Int = VoiceRules.ENROL_VECTORS) {
    private val kept = ArrayList<FloatArray>()

    enum class Step { KEPT, TOO_SHORT, DONE }

    val count: Int get() = kept.size
    val done: Boolean get() = kept.size >= needed

    /** One finished sentence; [voice] is null when it was too short for a vector. */
    fun add(voice: FloatArray?): Step {
        if (done) return Step.DONE
        if (voice == null) return Step.TOO_SHORT
        kept += voice.copyOf()
        return if (done) Step.DONE else Step.KEPT
    }

    /** The kept vectors once enough were collected, else null. */
    fun result(): List<FloatArray>? = if (done) kept.map { it.copyOf() } else null
}
