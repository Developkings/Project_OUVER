package org.ouver.app.ui.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as GeoSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import org.ouver.core.trainer.StripPoint

/**
 * The comparison view's pieces (m09d mockups, m09d.css): one take as four lanes on an aligned time
 * axis (loudness, voice, hiss, vowel; never pitch), the goal strip, and the practice-word card.
 * Tokens only.
 */

/** Lane heights: the loudness lane is taller; tablets draw every lane taller. */
private fun laneHeights(tall: Boolean): List<Dp> =
    if (tall) listOf(Size.LaneTallTablet, Size.LaneTablet, Size.LaneTablet, Size.LaneTablet)
    else listOf(Size.LaneTall, Size.Lane, Size.Lane, Size.Lane)

/**
 * Each lane is at least as tall as its name's line, so a large system font grows the lane instead
 * of cutting the name (M13a-4b). At the default font every name fits its lane token, so nothing moves.
 */
@Composable
private fun fitNames(heights: List<Dp>, names: List<String>, measurer: TextMeasurer): List<Dp> {
    val density = LocalDensity.current
    return heights.mapIndexed { i, h ->
        val line = names.getOrNull(i)?.let { with(density) { measurer.measure(it, OuverType.Tag).size.height.toDp() } }
        if (line != null && line > h) line else h
    }
}

/** The lane names on the left, each centred on its lane. */
@Composable
private fun LaneNames(names: List<String>, heights: List<Dp>) {
    Column(Modifier.widthIn(min = Size.LaneLabel), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
        names.forEachIndexed { i, name ->
            Box(Modifier.height(heights[i]), contentAlignment = Alignment.CenterStart) {
                NoWrapText(name, OuverType.Tag, color = OuverColor.Text3)
            }
        }
    }
}

/** The header of a strip card: a dot in the take's colour, its name, and when it was made. */
@Composable
private fun StripHeader(title: String, time: String?, dot: Color, hollow: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
        Box(
            Modifier.size(Size.Dot).then(
                if (hollow) Modifier.border(Size.StrokeBold, dot, CircleShape) else Modifier.background(dot, CircleShape),
            ),
        )
        NoWrapText(title, OuverType.Label, Modifier.weight(1f), color = OuverColor.Text1)
        if (time != null) NoWrapText(time, OuverType.LabelSmall, color = OuverColor.Text3)
    }
}

/**
 * One take as its four lanes. [points] are on the shared axis; [vowelAt] is the step where the
 * vowel starts and [vowelLetter] the vowel it sits nearest on the user's own map (none when the vowel
 * could not be placed). [mark] is the stretch where the two takes differ most, drawn as the amber
 * box; [markLabel] tags it on the first strip only.
 */
@Composable
fun TakeLanes(
    title: String,
    time: String?,
    dot: Color,
    points: List<StripPoint>,
    vowelAt: Int?,
    vowelLetter: String?,
    mark: IntRange?,
    markLabel: String?,
    laneNames: List<String>,
    tall: Boolean,
    description: String,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val heights = fitNames(laneHeights(tall), laneNames, measurer)
    OuverCard(modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = description }, padding = Space.S3) {
        StripHeader(title, time, dot)
        Gap(Space.S2)
        Row(horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
            LaneNames(laneNames, heights)
            Canvas(Modifier.weight(1f).height(heights.fold(Space.S1 * (heights.size - 1)) { a, b -> a + b })) {
                val tops = laneTops(heights)
                val hs = heights.map { it.toPx() }
                lanes(tops, hs)
                val n = points.size
                if (n == 0) return@Canvas
                val step = size.width / n
                // Loudness: a filled area from the bottom of its lane.
                val loud = Path().apply {
                    moveTo(0f, tops[0] + hs[0])
                    points.forEachIndexed { i, p -> lineTo((i + 0.5f) * step, tops[0] + hs[0] * (1f - p.loud.toFloat())) }
                    lineTo(size.width, tops[0] + hs[0])
                    close()
                }
                drawPath(loud, dot.copy(alpha = OuverTint.LiveLine))
                // Voice: bars where it is on.
                runs(points.map { it.voiced }).forEach { r ->
                    val inset = hs[1] / 4
                    drawRoundRect(dot, Offset(r.first * step, tops[1] + inset), GeoSize((r.last - r.first + 1) * step, hs[1] - 2 * inset), CornerRadius(inset))
                }
                // Hiss: a filled area like loudness, in amber.
                val hiss = Path().apply {
                    moveTo(0f, tops[2] + hs[2])
                    points.forEachIndexed { i, p -> lineTo((i + 0.5f) * step, tops[2] + hs[2] * (1f - p.hiss.toFloat())) }
                    lineTo(size.width, tops[2] + hs[2])
                    close()
                }
                drawPath(hiss, OuverColor.Amber.copy(alpha = OuverTint.AmberLine))
                if (vowelAt != null && vowelLetter != null) badge(measurer, vowelLetter, (vowelAt + 0.5f) * step, tops[3], hs[3], dot, filled = true)
                if (mark != null && !mark.isEmpty()) markBox(measurer, mark.first * step, (mark.last + 1) * step, markLabel)
            }
        }
    }
}

/**
 * The goal: what the trainer listens for in this sound, as dashed zones on the same kind of axis
 * (it is not a recording). [voiceZone] and [hissZone] are steps of an axis [length] long.
 */
@Composable
fun GoalStrip(
    title: String,
    subtitle: String,
    laneNames: List<String>,
    voiceText: String,
    voiceZone: IntRange,
    hissText: String?,
    hissZone: IntRange,
    vowelAt: Int,
    vowelLetter: String?,
    length: Int,
    tall: Boolean,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val heights = fitNames(laneHeights(tall).drop(1), laneNames, measurer)
    OuverCard(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, padding = Space.S3) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
            Box(Modifier.size(Size.Dot).border(Size.StrokeBold, OuverColor.Teal, CircleShape))
            NoWrapText(title, OuverType.Label, color = OuverColor.Text1)
            NoWrapText(subtitle, OuverType.LabelSmall, Modifier.weight(1f).padding(start = Space.S2), color = OuverColor.Text3)
        }
        Gap(Space.S2)
        Row(horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
            LaneNames(laneNames, heights)
            Canvas(Modifier.weight(1f).height(heights.fold(Space.S1 * (heights.size - 1)) { a, b -> a + b })) {
                val tops = laneTops(heights)
                val hs = heights.map { it.toPx() }
                lanes(tops, hs)
                val step = size.width / maxOf(1, length)
                zone(measurer, voiceZone, step, tops[0], hs[0], voiceText, OuverColor.Teal)
                if (hissText != null) zone(measurer, hissZone, step, tops[1], hs[1], hissText, OuverColor.Amber)
                if (vowelLetter != null) badge(measurer, vowelLetter, (vowelAt + 0.5f) * step, tops[2], hs[2], OuverColor.Teal, filled = false)
            }
        }
    }
}

/** The top of each lane, in px, with the lane gap between them. */
private fun DrawScope.laneTops(heights: List<Dp>): List<Float> {
    var y = 0f
    return heights.map { h -> y.also { y += h.toPx() + Space.S1.toPx() } }
}

/** The empty lanes: a faint track behind each. */
private fun DrawScope.lanes(tops: List<Float>, hs: List<Float>) {
    tops.forEachIndexed { i, top ->
        drawRoundRect(OuverColor.Text1.copy(alpha = OuverTint.Track), Offset(0f, top), GeoSize(size.width, hs[i]), CornerRadius(Radius.S.toPx() / 2))
    }
}

/** The vowel as a small round badge with its letter; dashed and hollow on the goal strip. */
private fun DrawScope.badge(measurer: TextMeasurer, letter: String, x: Float, top: Float, h: Float, color: Color, filled: Boolean) {
    val r = h / 2
    val cx = x.coerceIn(r, size.width - r)
    val c = Offset(cx, top + r)
    if (filled) {
        drawCircle(color, r, c)
    } else {
        drawCircle(color, r, c, style = Stroke(Size.StrokeBold.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(Space.S1.toPx(), Space.S1.toPx() / 2))))
    }
    val text = measurer.measure(letter, OuverType.Tag.copy(color = if (filled) OuverColor.TealInk else color))
    drawText(text, topLeft = Offset(cx - text.size.width / 2, c.y - text.size.height / 2))
}

/** A dashed goal zone with its words, starting at the zone. */
private fun DrawScope.zone(measurer: TextMeasurer, zone: IntRange, step: Float, top: Float, h: Float, text: String, color: Color) {
    val label = measurer.measure(text, OuverType.Tag.copy(color = OuverColor.Text2))
    if (!zone.isEmpty()) {
        val x = zone.first * step
        val w = (zone.last - zone.first + 1) * step
        val r = CornerRadius(Radius.S.toPx() / 2)
        drawRoundRect(color.copy(alpha = OuverTint.Ring), Offset(x, top), GeoSize(w, h), r)
        drawRoundRect(color, Offset(x, top), GeoSize(w, h), r, style = Stroke(Size.StrokeBold.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(Space.S1.toPx(), Space.S1.toPx() / 2))))
    }
    // The words stay inside the lane, starting at the zone where they fit.
    val tx = (if (zone.isEmpty()) 0f else zone.first * step + Space.S1.toPx()).coerceAtMost(maxOf(0f, size.width - label.size.width))
    drawText(label, topLeft = Offset(tx, top + (h - label.size.height) / 2))
}

/** The amber box over the stretch that differs most, across all lanes, with its tag on top. */
private fun DrawScope.markBox(measurer: TextMeasurer, x0: Float, x1: Float, label: String?) {
    val r = CornerRadius(Radius.S.toPx() / 2)
    drawRoundRect(OuverColor.Amber.copy(alpha = OuverTint.AmberFill), Offset(x0, 0f), GeoSize(x1 - x0, size.height), r)
    drawRoundRect(OuverColor.Amber, Offset(x0, 0f), GeoSize(x1 - x0, size.height), r, style = Stroke(Size.StrokeBold.toPx()))
    if (label == null) return
    val text = measurer.measure(label, OuverType.Tag.copy(color = OuverColor.AmberInk))
    val pad = Space.S1.toPx()
    val w = text.size.width + 2 * pad
    val x = x0.coerceAtMost(maxOf(0f, size.width - w))
    drawRoundRect(OuverColor.Amber, Offset(x, 0f), GeoSize(w, text.size.height.toFloat()), CornerRadius(text.size.height / 2f))
    drawText(text, topLeft = Offset(x + pad, 0f))
}

/** The index runs where [on] is true. */
private fun runs(on: List<Boolean>): List<IntRange> {
    val out = ArrayList<IntRange>()
    var start = -1
    on.forEachIndexed { i, v ->
        if (v && start < 0) start = i
        if (!v && start >= 0) { out += start until i; start = -1 }
    }
    if (start >= 0) out += start until on.size
    return out
}

/**
 * A practice word: the word, what is scored ("p" or "not scored"), and a check box. Tapping it
 * chooses or unchooses the word.
 */
@Composable
fun WordCard(word: String, detail: String, chosen: Boolean, scored: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(Radius.M)
    Row(
        modifier
            .pressScale(interaction)
            .heightIn(min = Size.WordCard)
            .clip(shape)
            .background(if (chosen) OuverColor.Teal.copy(alpha = OuverTint.Ring) else OuverColor.ChipFill)
            .border(if (chosen) Size.StrokeBold else Size.Stroke, if (chosen) OuverColor.Teal else OuverColor.Line2, shape)
            .clickable(interaction, ripple(), role = Role.Checkbox, onClick = onClick)
            .semantics { selected = chosen }
            .padding(horizontal = Space.S3, vertical = Space.S2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S3),
    ) {
        val box = RoundedCornerShape(Radius.S / 2)
        Box(
            Modifier.size(Size.CheckBox).clip(box)
                .background(if (chosen) OuverColor.Teal else Color.Transparent)
                .border(Size.StrokeBold, if (chosen) OuverColor.Teal else OuverColor.Text3, box),
            contentAlignment = Alignment.Center,
        ) {
            if (chosen) Icon(OuverIcons.Check, contentDescription = null, tint = OuverColor.TealInk, modifier = Modifier.size(Size.IconSmall))
        }
        Column(Modifier.weight(1f)) {
            NoWrapText(word, OuverType.CardTitle, color = OuverColor.Text1)
            // Wraps at any font size: «senza punteggio» was cut in a three-column landscape grid (M13a-5).
            WrapText(detail, OuverType.LabelSmall, color = if (scored) OuverColor.Text3 else OuverColor.AmberLight)
        }
    }
}
