package org.ouver.core.voice

/**
 * The text put before a caption on the Ouver display and the USB monocle, so they show who is
 * speaking as the phone does (M04d). The texts come from the app's strings: [letter] holds `%1$s`
 * for the letter ("Speaker %1$s"), [you] is the wearer's label, and [format] holds `%1$s` for the
 * label and ends with its separator ("%1$s: ").
 */
class SpeakerPrefix(private val letter: String, private val you: String, private val format: String) {

    /** The prefix for [label], or "" for a line without a speaker. */
    fun of(label: SpeakerLabel?): String {
        val name = when (label) {
            null -> return ""
            is SpeakerLabel.Named -> label.name.trim().ifEmpty { return "" }
            is SpeakerLabel.Letter -> letter.replace(SLOT, label.letter.toString())
            // The dictionary's lines are never sent out; if one were, it is still the wearer's.
            SpeakerLabel.Wearer, SpeakerLabel.FromDictionary, SpeakerLabel.Typed -> you
        }
        // replace, not String.format: a name may hold a percent sign.
        return format.replace(SLOT, name)
    }

    private companion object {
        const val SLOT = "%1\$s"
    }
}
