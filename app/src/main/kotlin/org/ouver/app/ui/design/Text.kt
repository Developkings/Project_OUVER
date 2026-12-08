package org.ouver.app.ui.design

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow

/**
 * Titles, chips, button labels, dates and numbers with units: one line, never wrapped
 * (ui-quality rule 11). A label too long for the smallest phone needs a shorter text, not a wrap.
 */
@Composable
fun NoWrapText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    Text(
        text = text,
        modifier = modifier.then(OneLineIntrinsics),
        style = style,
        color = if (color == Color.Unspecified) LocalContentColor.current else color,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Visible,
    )
}

/**
 * A one-line text is never narrower than its whole line. Compose's Text reports its longest word as
 * its smallest width even with wrapping off, so [TextActionRow] and [FitOrStack] kept a title inline
 * that did not fit ("Bla keyboard CardKB", "Back to result", M13a-3).
 */
private object OneLineIntrinsics : LayoutModifier {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val p = measurable.measure(constraints)
        return layout(p.width, p.height) { p.place(0, 0) }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int): Int =
        measurable.maxIntrinsicWidth(height)
}

/**
 * Sentences and hints in a given style: they wrap at word breaks and are never cut. Titles and labels
 * stay [NoWrapText]. M12d: the Captions status sub-line, which is a sentence too long for one line
 * beside the phone's three header buttons at 360 dp.
 */
@Composable
fun WrapText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    Text(
        text = text,
        modifier = modifier,
        style = style,
        color = if (color == Color.Unspecified) LocalContentColor.current else color,
    )
}

/** True when the user has set a system font size above the default. */
@Composable
@ReadOnlyComposable
fun largeFont(): Boolean = LocalDensity.current.fontScale > 1f

/**
 * Page, state and card titles. At the system's default font size they stay on one line like
 * [NoWrapText], and a title too long for the smallest phone gets a shorter text. At a larger font
 * size no title of a few words fits 360 dp, so there a title wraps at word breaks (user, M13a-4).
 */
@Composable
fun TitleText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    if (largeFont()) {
        WrapText(text, style.copy(lineBreak = LineBreak.Heading, hyphens = Hyphens.Auto), modifier, color)
    } else {
        NoWrapText(text, style, modifier, color)
    }
}

/**
 * Button labels. At the default font size they are [NoWrapText]. At a larger font size a label of a
 * few words does not fit a 360 dp phone, so it wraps (M13a-4b: «Open app settings», «Allow
 * notification access»). It still reports its whole line as its smallest width, so [TextActionRow]
 * and [FitOrStack] stack a row of buttons before any label wraps. No centred alignment: a centred
 * paragraph is laid out across the whole free width while its box hugs the line, so a one-line
 * label was drawn outside its box (audit overflow on «Pair»); the button centres the box instead.
 */
@Composable
fun LabelText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    if (largeFont()) {
        Text(
            text = text,
            modifier = modifier.then(OneLineIntrinsics),
            style = style.copy(lineBreak = LineBreak.Heading, hyphens = Hyphens.Auto),
            color = if (color == Color.Unspecified) LocalContentColor.current else color,
        )
    } else {
        NoWrapText(text, style, modifier, color)
    }
}

/**
 * The one marked place where text may be shortened (ui-quality rule 12). For data only (a name, a
 * list cell), never for buttons, tabs or menu rows. It keeps whole words, ends with "…", and keeps
 * the full text for screen readers.
 */
@Composable
fun TruncatedText(text: String, style: TextStyle, maxLines: Int, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    // The number of characters shown; shrinks until the text fits. Reset when the text changes.
    var limit by remember(text, maxLines) { mutableIntStateOf(text.length) }
    val shown = WordCut.cut(text, limit)
    Text(
        text = shown,
        modifier = modifier.semantics { contentDescription = text },
        style = style,
        color = if (color == Color.Unspecified) LocalContentColor.current else color,
        maxLines = maxLines,
        overflow = TextOverflow.Clip,
        onTextLayout = { layout ->
            if (layout.hasVisualOverflow && limit > 0) {
                val end = layout.getLineEnd(maxLines - 1, visibleEnd = true)
                limit = minOf(limit - 1, end - 1).coerceAtLeast(0)
            }
        },
    )
}

/** Cuts text at a word boundary. Pure, so it is tested on the JVM. */
object WordCut {
    const val ELLIPSIS = "…"

    /** The text itself if it has at most [limit] characters; otherwise whole words up to [limit], then "…". */
    fun cut(text: String, limit: Int): String {
        if (text.length <= limit) return text
        if (limit <= 0) return ELLIPSIS
        val head = text.substring(0, limit)
        val space = head.lastIndexOf(' ')
        // A single word longer than the room is cut where the room ends; there is no whole word to keep.
        val kept = if (space > 0) head.substring(0, space) else head
        return kept.trimEnd(' ', ',', ';', ':', '.') + ELLIPSIS
    }
}
