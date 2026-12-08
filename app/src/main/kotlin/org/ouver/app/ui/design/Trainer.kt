package org.ouver.app.ui.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as GeoSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp

/**
 * Pieces of the speech trainer (m09 mockups): the mouth drawing panel, the live meters, the user's
 * own vowel area, the map cells and the reached ring. Tokens only.
 */

/**
 * The traced drawings' viewport (scripts/trace-drawings.mjs CROP, in source units) and the part of
 * it a short panel shows: lips, teeth, tongue and palate, without the voice box (M09b decision 2).
 */
private const val TRACE_W = 92f
private const val TRACE_H = 138f
private val CLOSE_UP = Rect(22f, 20f, 92f, 80f)
private val WHOLE = Rect(0f, 0f, TRACE_W, TRACE_H)

/**
 * The mouth drawing of a sound on an inset panel: [drawing] is a traced vector drawable
 * (res/drawable/mouth_*.xml). A panel shorter than [Size.DrawingLarge] (phones) shows the mouth
 * close up; taller panels show mouth and throat, with the voice box. Without a drawing (0) it falls
 * back to the round 2 placeholder, so a missing file never leaves the panel empty.
 */
@Composable
fun MouthDrawing(drawing: Int, height: Dp, contentDescription: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(Radius.M)
    val panel = modifier
        .fillMaxWidth()
        .height(height)
        .clip(shape)
        .background(OuverColor.Inset)
        .border(Size.Stroke, OuverColor.Line, shape)
        .semantics { this.contentDescription = contentDescription }
    if (drawing == 0) {
        PlaceholderMouth(panel)
        return
    }
    val painter = painterResource(drawing)
    val region = if (height < Size.DrawingLarge) CLOSE_UP else WHOLE
    Canvas(panel.padding(Space.S2)) {
        // Fit the chosen region into the panel, centred, and draw the whole drawing at that scale.
        val k = minOf(size.width / region.width, size.height / region.height)
        val dx = (size.width - region.width * k) / 2 - region.left * k
        val dy = (size.height - region.height * k) / 2 - region.top * k
        translate(dx, dy) {
            with(painter) { draw(GeoSize(TRACE_W * k, TRACE_H * k)) }
        }
    }
}

/** The round 2 placeholder: an open mouth outline, the same for every sound. */
@Composable
private fun PlaceholderMouth(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val mouthW = minOf(w * 0.5f, h * 1.2f)
        val mouthH = mouthW * 0.42f
        val topLeft = Offset((w - mouthW) / 2, (h - mouthH) / 2)
        val stroke = Stroke(width = Size.StrokeBold.toPx() * 2, cap = StrokeCap.Round)
        drawOval(OuverColor.Teal.copy(alpha = OuverTint.Ring), topLeft, GeoSize(mouthW, mouthH))
        drawOval(OuverColor.Teal, topLeft, GeoSize(mouthW, mouthH), style = stroke)
        // Tongue tip, a short arc behind the teeth line.
        drawArc(
            OuverColor.Amber, 200f, 140f, false,
            Offset(topLeft.x + mouthW * 0.3f, topLeft.y + mouthH * 0.45f), GeoSize(mouthW * 0.4f, mouthH * 0.5f), style = stroke,
        )
    }
}

/** One live meter: what it measures, a bar, and the reading in a word. */
@Composable
fun MeterRow(label: String, value: String, fraction: Float, on: Boolean, modifier: Modifier = Modifier) {
    val motion = LocalMotion.current
    val shown by animateFloatAsState(fraction.coerceIn(0f, 1f), motion.tween(MotionToken.Short), label = "meter")
    val tint by animateColorAsState(if (on) OuverColor.Teal else OuverColor.Text3, motion.tween(MotionToken.Short), label = "meterTint")
    Row(modifier.fillMaxWidth().heightIn(min = Size.Hit), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
        NoWrapText(label, OuverType.LabelSmall, Modifier.widthIn(min = Size.MeterLabel), color = OuverColor.Text2)
        val pill = RoundedCornerShape(percent = 50)
        Box(Modifier.weight(1f).height(Size.ProgressHeight).clip(pill).background(OuverColor.Text1.copy(alpha = OuverTint.Track))) {
            Box(Modifier.fillMaxWidth(shown).height(Size.ProgressHeight).clip(pill).background(tint))
        }
        NoWrapText(value, OuverType.Label, Modifier.widthIn(min = Size.MeterLabel * 2), color = if (on) OuverColor.Text1 else OuverColor.Text2)
    }
}

/**
 * The user's own vowel area: each calibrated vowel as its letter where the user said it (x front
 * to back, y closed to open), the target vowel inside a dashed ring, and the user's voice now as an
 * amber dot with a short trail.
 */
@Composable
fun VowelArea(
    vowels: Map<String, Pair<Double, Double>>,
    target: String?,
    trail: List<Pair<Double, Double>>,
    closedLabel: String,
    openLabel: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val letter = OuverType.Label.copy(color = OuverColor.Text2)
    val targetLetter = OuverType.Label.copy(color = OuverColor.Text1)
    val edge = OuverType.Tag.copy(color = OuverColor.Text3)
    val shape = RoundedCornerShape(Radius.M)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(Size.VowelArea)
            .clip(shape)
            .background(OuverColor.Inset)
            .border(Size.Stroke, OuverColor.Line, shape)
            .semantics { contentDescription = description },
    ) {
        val pad = Space.S6.toPx()
        fun at(p: Pair<Double, Double>) = Offset(pad + (size.width - 2 * pad) * p.first.toFloat(), pad + (size.height - 2 * pad) * p.second.toFloat())
        drawText(measurer, closedLabel, Offset(Space.S2.toPx(), Space.S1.toPx()), edge)
        val open = measurer.measure(openLabel, edge)
        drawText(open, topLeft = Offset(Space.S2.toPx(), size.height - open.size.height - Space.S1.toPx()))
        for ((id, p) in vowels) {
            val c = at(p)
            if (id == target) {
                drawCircle(
                    OuverColor.Teal, radius = Size.Hit.toPx() / 2, center = c,
                    style = Stroke(Size.StrokeBold.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(Space.S2.toPx(), Space.S1.toPx()))),
                )
                drawCircle(OuverColor.Teal.copy(alpha = OuverTint.Ring), radius = Size.Hit.toPx() / 2, center = c)
            }
            val text = measurer.measure(id, if (id == target) targetLetter else letter)
            drawText(text, topLeft = Offset(c.x - text.size.width / 2, c.y - text.size.height / 2))
        }
        trail.forEachIndexed { i, p ->
            val alpha = (i + 1f) / trail.size
            val r = Size.VowelDot.toPx() / 2 * if (i == trail.lastIndex) 1f else 0.5f
            drawCircle(OuverColor.Amber.copy(alpha = alpha), radius = r, center = at(p))
        }
    }
}

/** How a map cell looks in each of its states (m09 phones frame 7 key). */
enum class CellLook { REACHED, FOUND, PRACTISED, OPEN, LOCKED, NOT_SCORED }

/** A cell of the reached-sound map: a syllable or a word, tappable unless locked. */
@Composable
fun MapCellChip(label: String, look: CellLook, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(Radius.S)
    val (fill, line, ink) = when (look) {
        CellLook.REACHED -> Triple(OuverColor.Teal.copy(alpha = OuverTint.Tag), OuverColor.Teal, OuverColor.Text1)
        CellLook.FOUND -> Triple(OuverColor.Amber.copy(alpha = OuverTint.Tag), OuverColor.Amber, OuverColor.AmberLight)
        CellLook.PRACTISED -> Triple(OuverColor.SoftFill, OuverColor.Text3, OuverColor.Text1)
        CellLook.OPEN -> Triple(OuverColor.ChipFill, OuverColor.Line2, OuverColor.Text1)
        CellLook.NOT_SCORED -> Triple(OuverColor.Inset, OuverColor.Line2, OuverColor.Text2)
        CellLook.LOCKED -> Triple(OuverColor.Inset, OuverColor.Line, OuverColor.Off)
    }
    val enabled = look != CellLook.LOCKED
    Box(
        modifier
            .pressScale(interaction)
            .size(Size.MapCell)
            .clip(shape)
            .background(fill)
            .border(if (selected) Size.StrokeBold * 2 else Size.Stroke, if (selected) OuverColor.Amber else line, shape)
            .clickable(interaction, ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        if (look == CellLook.LOCKED) {
            Icon(OuverIcons.Lock, contentDescription = label, tint = ink, modifier = Modifier.size(Size.IconSmall))
        } else {
            NoWrapText(label, OuverType.Label, color = ink)
        }
    }
}

/** A key entry of the map: a small swatch and its name. */
@Composable
fun MapKey(label: String, look: CellLook, modifier: Modifier = Modifier) {
    val color = when (look) {
        CellLook.REACHED -> OuverColor.Teal
        CellLook.FOUND -> OuverColor.Amber
        CellLook.PRACTISED -> OuverColor.Text3
        CellLook.OPEN -> OuverColor.Line2
        CellLook.NOT_SCORED -> OuverColor.Text2
        CellLook.LOCKED -> OuverColor.Off
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
        Box(Modifier.size(Size.Dot).background(color, CircleShape))
        // Wraps: «Sin puntuación» was cut in the phone-landscape side column (M13a-5).
        WrapText(label, OuverType.LabelSmall, color = OuverColor.Text2)
    }
}

/** The reached count as a ring: reached of total, the number in the middle. */
@Composable
fun ReachedRing(reached: Int, total: Int, description: String, modifier: Modifier = Modifier) {
    val motion = LocalMotion.current
    val fraction by animateFloatAsState(if (total == 0) 0f else reached.toFloat() / total, motion.tween(MotionToken.Medium), label = "ring")
    Box(modifier.size(Size.ReachedRing).semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = Size.RingStroke.toPx()
            val inset = stroke / 2
            val arcSize = GeoSize(size.width - stroke, size.height - stroke)
            drawArc(OuverColor.Text1.copy(alpha = OuverTint.Track), 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            drawArc(OuverColor.Teal, -90f, 360f * fraction, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        NoWrapText(reached.toString(), OuverType.StateTitle, color = OuverColor.Text1)
    }
}

/** One step of the calibration: the sound and its state word; tapping it records it (again). */
@Composable
fun CalibrationStep(sound: String, state: String, now: Boolean, done: Boolean, missing: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(Radius.S)
    val accent = when {
        now -> OuverColor.Amber
        missing -> OuverColor.Danger
        done -> OuverColor.Teal
        else -> OuverColor.Line2
    }
    Column(
        modifier
            .pressScale(interaction)
            .heightIn(min = Size.Hit + Space.S6)
            .clip(shape)
            .background(if (now) OuverColor.Amber.copy(alpha = OuverTint.AmberFill) else OuverColor.ChipFill)
            .border(if (now) Size.StrokeBold else Size.Stroke, accent, shape)
            .clickable(interaction, ripple(), role = Role.Button, onClick = onClick)
            .padding(vertical = Space.S2),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        NoWrapText(sound, OuverType.Figure, color = OuverColor.Text1)
        NoWrapText(state, OuverType.Tag, color = if (now || missing || done) accent else OuverColor.Text3)
    }
}

/** The card shown in place of the meters when the trainer cannot listen. */
@Composable
fun TrainerWarning(title: String, body: String, action: String, onAction: () -> Unit, modifier: Modifier = Modifier, accent: Color = OuverColor.Amber) {
    OuverCard(modifier.fillMaxWidth(), accent = accent) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
            OuverIcon(OuverIcons.Mic, accent, size = Size.IconSmall)
            TitleText(title, OuverType.CardTitle, color = OuverColor.Text1)
        }
        Gap(Space.S2)
        SubText(body)
        Gap(Space.S3)
        OuverButton(action, onAction, Modifier.fillMaxWidth(), kind = ButtonKind.LINE_AMBER)
    }
}
