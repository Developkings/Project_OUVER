package org.ouver.core.speech

import org.ouver.core.voice.SpeakerLabel

/**
 * What the captions screen shows: settled lines plus the line still being heard.
 * [speakers] runs beside [lines]: who said each line, or null for no label (voices off, or unsure).
 * Immutable, so a state holder can publish each version safely.
 */
data class Transcript(
    val lines: List<String> = emptyList(),
    val pending: String = "",
    val speakers: List<SpeakerLabel?> = emptyList(),
) {

    /** Who said line [index], or null. */
    fun speakerOf(index: Int): SpeakerLabel? = speakers.getOrNull(index)

    /** Returns the transcript after [caption]. Only the newest [maxLines] settled lines are kept. */
    fun with(caption: Caption, maxLines: Int = DEFAULT_MAX_LINES, speaker: SpeakerLabel? = null): Transcript {
        require(maxLines > 0) { "maxLines must be positive" }
        val text = caption.text.trim()
        if (!caption.isFinal) return copy(pending = text)
        // The engine sends an empty final result after silence: it only clears the pending line.
        if (text.isEmpty()) return copy(pending = "")
        // Pad first, so a transcript made before speakers existed keeps its lines aligned.
        val padded = speakers + List((lines.size - speakers.size).coerceAtLeast(0)) { null }
        return Transcript(
            lines = (lines + text).takeLast(maxLines),
            pending = "",
            speakers = (padded.take(lines.size) + speaker).takeLast(maxLines),
        )
    }

    /** Drops the line still being heard: its sentence turned out to be the wearer's own. */
    fun withoutPending(): Transcript = copy(pending = "")

    companion object {
        const val DEFAULT_MAX_LINES = 200
    }
}
