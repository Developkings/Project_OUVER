package org.ouver.core.predict

import org.ouver.core.protocol.Page
import org.ouver.core.protocol.PageKind
import org.ouver.core.text.DisplayProfile
import org.ouver.core.text.TextWrap

/**
 * The Ouver display's page while the user types (protocol PAGE kind 2, candidates): the newest lines
 * of the text with the word being typed, and on the last row the candidates, the shown one first.
 * In multi-tap the last row shows the letters of the key being tapped instead. Lines come wrapped by
 * [TextWrap], the one place that wraps for devices.
 */
object CandidatePage {

    fun build(state: ComposeState, profile: DisplayProfile): Page? {
        if (!profile.hasScreen) return null
        val choices = when {
            state.multiTap -> state.tapLetters
            state.candidates.size > 1 -> (state.candidates.drop(state.index) + state.candidates.take(state.index)).joinToString(" ")
            else -> ""
        }
        val choiceLine = if (choices.isEmpty()) null else TextWrap.lines(choices, profile.columns, profile.measure).firstOrNull()
        val textRows = profile.rows - if (choiceLine == null) 0 else 1
        val textLines = if (textRows > 0) TextWrap.lastPage(state.full, profile.copy(rows = textRows)) else emptyList()
        return Page(lines = textLines + listOfNotNull(choiceLine), kind = PageKind.CANDIDATES)
    }
}
