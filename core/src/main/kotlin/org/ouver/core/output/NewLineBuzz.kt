package org.ouver.core.output

import org.ouver.core.voice.SpeakerLabel

/**
 * Decides when the phone buzzes for a new caption (Settings, "Vibrate", M13a-5). The service asks
 * only while the screen is off, so the wearer feels a new line without looking.
 *
 * It buzzes once when someone else's line starts, never while that line grows word by word. Lines
 * from the wearer (their own speech, a dictionary word or typed text) never buzz. After a buzz, new
 * lines stay quiet for [quietMs], so a quick exchange does not turn into constant vibration.
 */
class NewLineBuzz(private val quietMs: Long = QUIET_MS) {
    private var lineOpen = false
    private var lastBuzz = Long.MIN_VALUE

    /**
     * Reports one shown caption at [nowMs] and returns true when it may buzz. Every caption passes
     * here, even when no buzz is wanted, so a line already running when the screen goes off stays quiet.
     */
    fun onCaption(text: String, isFinal: Boolean, label: SpeakerLabel?, nowMs: Long): Boolean {
        if (text.isBlank()) {
            if (isFinal) lineOpen = false
            return false
        }
        val starts = !lineOpen
        lineOpen = !isFinal
        if (!starts || label.isWearers()) return false
        if (lastBuzz != Long.MIN_VALUE && nowMs - lastBuzz < quietMs) return false
        lastBuzz = nowMs
        return true
    }

    /** A new session starts with no line open and no recent buzz. */
    fun reset() {
        lineOpen = false
        lastBuzz = Long.MIN_VALUE
    }

    private fun SpeakerLabel?.isWearers() =
        this == SpeakerLabel.Wearer || this == SpeakerLabel.FromDictionary || this == SpeakerLabel.Typed

    companion object {
        /** A quick exchange buzzes once; a new speaker after a pause is felt again. */
        const val QUIET_MS = 3_000L
    }
}
