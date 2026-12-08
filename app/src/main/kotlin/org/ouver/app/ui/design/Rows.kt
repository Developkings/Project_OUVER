package org.ouver.app.ui.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp

/**
 * A line of text with actions at its end: a page header, a device or voice row, a card title
 * (ui-findings C, M13a-3). Titles never wrap (rule 11), so when the text and the actions do not fit
 * side by side, the [actions] move to a second line under the text, at the end. [pinned] actions
 * (small icon buttons such as Settings) stay on the first line while the text fits beside them.
 *
 * The test for "fits" is the text's smallest width: for a one-line title that is the whole title;
 * for a block of a title over a wrapping sentence it is the title, so a long sentence wraps
 * instead of pushing the actions down.
 */
@Composable
fun TextActionRow(
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    pinned: (@Composable RowScope.() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    gap: Dp = Space.S3,
    text: @Composable () -> Unit,
) {
    Layout(
        contents = listOf({ if (leading != null) leading() }, text, actionGroup(pinned, gap), actionGroup(actions, gap)),
        modifier = modifier,
    ) { (leadM, textM, pinM, actM), constraints ->
        val gapPx = gap.roundToPx()
        val lineGap = Space.S2.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val lead = leadM.firstOrNull()?.measure(loose)
        val pin = pinM.firstOrNull()?.measure(loose)
        val act = actM.firstOrNull()?.measure(loose)
        fun w(p: Placeable?) = if (p == null || p.width == 0) 0 else p.width + gapPx
        val textMeasurable = textM.firstOrNull()
        val need = textMeasurable?.minIntrinsicWidth(Constraints.Infinity) ?: 0
        val max = constraints.maxWidth
        val inline = !constraints.hasBoundedWidth || w(lead) + need + w(pin) + w(act) <= max
        // Pinned items leave the first line only when the text alone does not fit beside them
        // (German "Aufgenommen am …" ran under the voice row's trash icon).
        val pinInline = inline || w(lead) + need + w(pin) <= max
        val width = if (constraints.hasBoundedWidth) max else w(lead) + need + w(pin) + w(act)
        val textWidth = (width - w(lead) - (if (pinInline) w(pin) else 0) - if (inline) w(act) else 0).coerceAtLeast(0)
        val textP = textMeasurable?.measure(Constraints(minWidth = textWidth, maxWidth = textWidth))
        val firstH = maxOf(lead?.height ?: 0, textP?.height ?: 0, if (pinInline) pin?.height ?: 0 else 0, if (inline) act?.height ?: 0 else 0)
        val second = listOfNotNull(if (pinInline) null else pin, if (inline) null else act).filter { it.height > 0 }
        val secondH = if (second.isEmpty()) 0 else lineGap + second.maxOf { it.height }
        val height = (firstH + secondH).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) {
            fun Placeable.centre() = (firstH - this.height) / 2
            var x = 0
            lead?.let { it.place(x, it.centre()); x += w(it) }
            textP?.let { it.place(x, it.centre()) }
            // Each line is filled from its end: pinned items last, the actions before them.
            var end = width
            var end2 = width
            fun Placeable.second() = firstH + lineGap + (secondH - lineGap - this.height) / 2
            pin?.let {
                if (pinInline) { end -= it.width; it.place(end, it.centre()); end -= gapPx }
                else { end2 -= it.width; it.place(end2, it.second()); end2 -= gapPx }
            }
            act?.let {
                if (inline) it.place(end - it.width, it.centre())
                else it.place(end2 - it.width, it.second())
            }
        }
    }
}

/** A group of actions side by side; nothing when there are none. */
private fun actionGroup(content: (@Composable RowScope.() -> Unit)?, gap: Dp): @Composable () -> Unit = {
    if (content != null) Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap),
        content = content,
    )
}

/**
 * Equal columns ([ChoiceGrid]) while every item's label fits its column; otherwise one item per
 * line at full width, so a button label is never cut (M13a-3: "Back to result", "Say warning").
 * Each item fills its cell, as [ChoiceRows] items do through their weight.
 */
@Composable
internal fun <T> FitOrStack(items: List<T>, modifier: Modifier = Modifier, item: @Composable (T, Modifier) -> Unit) {
    Layout(
        content = { items.forEach { Box(propagateMinConstraints = true) { item(it, Modifier) } } },
        modifier = modifier,
    ) { measurables, constraints ->
        val gap = Space.S2.roundToPx()
        val grid = ChoiceGrid.columns(items.size).coerceAtLeast(1)
        val needs = measurables.map { it.minIntrinsicWidth(Constraints.Infinity) }
        // Unbounded (inside a horizontal scroll): each column as wide as the widest label.
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else (needs.maxOrNull() ?: 0) * grid + gap * (grid - 1)
        val gridCell = (width - gap * (grid - 1)) / grid
        val fits = needs.all { it <= gridCell }
        val columns = if (fits) grid else 1
        val cell = if (fits) gridCell else width
        val placeables = measurables.map { it.measure(Constraints.fixedWidth(cell)) }
        val rows = placeables.chunked(columns)
        val rowHeights = rows.map { row -> row.maxOf { it.height } }
        val height = rowHeights.sum() + gap * (rows.size - 1).coerceAtLeast(0)
        layout(width, height.coerceAtLeast(constraints.minHeight)) {
            var y = 0
            rows.forEachIndexed { r, row ->
                row.forEachIndexed { c, p -> p.place(c * (cell + gap), y) }
                y += rowHeights[r] + gap
            }
        }
    }
}
