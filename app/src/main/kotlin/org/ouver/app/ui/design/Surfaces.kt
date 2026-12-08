package org.ouver.app.ui.design

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp

/** The layered background of every screen: deep blue-green with a teal glow top left. */
@Composable
fun ScreenSurface(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(OuverColor.Ink1, OuverColor.Ink0)))
            .drawBehind {
                drawRect(Brush.radialGradient(listOf(OuverColor.GlowTeal, OuverColor.GlowTeal.copy(alpha = 0f)), center = Offset(size.width * 0.15f, -size.height * 0.12f), radius = size.width * 1.3f))
                drawRect(Brush.radialGradient(listOf(OuverColor.GlowAmber, OuverColor.GlowAmber.copy(alpha = 0f)), center = Offset(size.width * 1.1f, size.height * 1.08f), radius = size.width * 0.9f))
            },
        content = content,
    )
}

private val CardShape = RoundedCornerShape(Radius.L)

/** A raised card. It hugs its content; free space shows the background (rule 5). */
@Composable
fun OuverCard(modifier: Modifier = Modifier, padding: Dp = Space.S4, accent: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    // [accent] tints the card for a moment that needs the eye, such as a matched word waiting to be spoken.
    val top = accent?.copy(alpha = OuverTint.Tag)?.compositeOver(OuverColor.Ink3) ?: OuverColor.CardTop
    Column(
        modifier
            .clip(CardShape)
            .background(Brush.verticalGradient(listOf(top, OuverColor.CardBottom)))
            .border(if (accent != null) Size.StrokeBold else Size.Stroke, accent?.copy(alpha = OuverTint.LiveLine) ?: OuverColor.Line, CardShape)
            .padding(padding),
        content = content,
    )
}

/** The display-font title of a card. */
@Composable
fun CardTitle(text: String, modifier: Modifier = Modifier) = TitleText(text, OuverType.CardTitle, modifier)

/** The large title of a page. */
@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier) = TitleText(text, OuverType.PageTitle, modifier)

/** A short explanation under a title or in a card. It may wrap. */
@Composable
fun SubText(text: String, modifier: Modifier = Modifier, textAlign: TextAlign = TextAlign.Start) =
    androidx.compose.material3.Text(text, modifier, color = OuverColor.Text2, style = OuverType.BodySmall, textAlign = textAlign)

enum class BannerKind { INFO, ERROR }

/** A message inside a page, read aloud by screen readers when it appears. */
@Composable
fun Banner(text: String, kind: BannerKind, modifier: Modifier = Modifier, title: String? = null, action: (@Composable () -> Unit)? = null) {
    val accent = if (kind == BannerKind.ERROR) OuverColor.Danger else OuverColor.Teal
    val shape = RoundedCornerShape(Radius.M)
    // An error carries a faint danger fill, so it reads as an error at a glance (M13a-4).
    val fill = if (kind == BannerKind.ERROR) OuverColor.Danger.copy(alpha = OuverTint.ErrorFill).compositeOver(OuverColor.Ink2) else OuverColor.Ink2
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(fill)
            .border(Size.Stroke, accent.copy(alpha = OuverTint.LiveLine), shape)
            .padding(Space.S4)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(Space.S3),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.S3), verticalAlignment = Alignment.Top) {
            Icon(if (kind == BannerKind.ERROR) OuverIcons.Alert else OuverIcons.Info, null, tint = accent, modifier = Modifier.size(Size.Icon))
            Column(verticalArrangement = Arrangement.spacedBy(Space.S1)) {
                if (title != null) androidx.compose.material3.Text(title, color = OuverColor.Text1, style = OuverType.Label)
                androidx.compose.material3.Text(text, color = if (title != null) OuverColor.Text2 else OuverColor.Text1, style = OuverType.BodySmall)
            }
        }
        action?.invoke()
    }
}

/** A determinate progress bar; [fraction] runs from 0 to 1. */
@Composable
fun OuverProgress(fraction: Float, modifier: Modifier = Modifier) {
    val motion = LocalMotion.current
    val shown by animateFloatAsState(fraction.coerceIn(0f, 1f), motion.tween(MotionToken.Medium), label = "progress")
    val shape = RoundedCornerShape(percent = 50)
    Box(
        modifier
            .fillMaxWidth()
            .height(Size.ProgressHeight)
            .clip(shape)
            .background(OuverColor.Inset)
            .border(Size.Stroke, OuverColor.Line, shape),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(shown)
                .clip(shape)
                .background(Brush.horizontalGradient(listOf(OuverColor.Teal2, OuverColor.Teal))),
        )
    }
}

/**
 * The loading ring for work of unknown length (M13a-4). It turns while motion is allowed and
 * stands still as an arc when motion is reduced. Screen readers hear the text beside it, not the ring.
 */
@Composable
fun OuverSpinner(modifier: Modifier = Modifier, size: Dp = Size.Spinner, color: Color = OuverColor.Teal) {
    val motion = LocalMotion.current
    val turn = if (motion.loops) {
        val t = rememberInfiniteTransition(label = "spinner")
        t.animateFloat(0f, FULL_TURN, infiniteRepeatable(tween(MotionToken.Spin, easing = LinearEasing)), label = "turn").value
    } else 0f
    Canvas(modifier.size(size)) {
        val stroke = Size.SpinnerStroke.toPx()
        val inset = stroke / 2
        val arcSize = androidx.compose.ui.geometry.Size(this.size.width - stroke, this.size.height - stroke)
        drawArc(color.copy(alpha = OuverTint.Track), 0f, FULL_TURN, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
        drawArc(color, turn - QUARTER_TURN, MotionToken.SpinArc, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

private const val FULL_TURN = 360f
private const val QUARTER_TURN = 90f

/** A status line with the loading ring before it: "Saving the copy…", "Reading the apps…". */
@Composable
fun LoadingLine(text: String, modifier: Modifier = Modifier) {
    Row(modifier.semantics { liveRegion = LiveRegionMode.Polite }, horizontalArrangement = Arrangement.spacedBy(Space.S3), verticalAlignment = Alignment.CenterVertically) {
        OuverSpinner()
        androidx.compose.material3.Text(text, Modifier.weight(1f, fill = false), color = OuverColor.Text2, style = OuverType.BodySmall)
    }
}

/** An empty area while its content loads: the large ring, centred, with an optional line under it. */
@Composable
fun LoadingArea(modifier: Modifier = Modifier, text: String? = null) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.S3, Alignment.CenterVertically)) {
        OuverSpinner(size = Size.SpinnerLarge)
        if (text != null) SubText(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, textAlign = TextAlign.Center)
    }
}

/** A state dot: teal with a halo when on, grey when off. */
@Composable
fun StatusDot(on: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(Size.Dot + Space.S1)
            .background(if (on) OuverColor.Teal.copy(alpha = OuverTint.Halo) else OuverColor.Off.copy(alpha = 0f), CircleShape)
            .padding(Space.S1 / 2)
            .background(if (on) OuverColor.Teal else OuverColor.Off, CircleShape),
    )
}

/** Battery level as a small glyph plus the percentage, which never wraps. */
@Composable
fun BatteryLevel(percent: Int, modifier: Modifier = Modifier) {
    val level = percent.coerceIn(0, 100)
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S1)) {
        val shape = RoundedCornerShape(Radius.Bar)
        Box(
            Modifier
                .size(Size.Icon, Size.Icon / 2)
                .border(Size.StrokeBold, OuverColor.Text2, shape)
                .padding(Size.StrokeBold * 1.5f),
        ) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(level / 100f).background(OuverColor.Teal, shape))
        }
        NoWrapText(Units.percent(level), OuverType.LabelSmall, color = OuverColor.Text2)
    }
}

/** A preview of what the neck display shows: white text on true black. */
@Composable
fun OledPreview(who: String?, text: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(Radius.Oled)
    Column(
        modifier
            .fillMaxWidth()
            .border(Space.S1 + Size.Stroke, OuverColor.OledBezel, shape)
            .clip(shape)
            .background(OuverColor.Oled)
            .padding(horizontal = Space.S3, vertical = Space.S3),
        verticalArrangement = Arrangement.Center,
    ) {
        if (who != null) NoWrapText(who, OuverType.OledLabel, color = OuverColor.OledLabel)
        TruncatedText(text, OuverType.Oled, maxLines = 2, color = OuverColor.White)
    }
}

/** Formats numbers with units, joined by a no-break space so they never wrap apart (rule 11). */
object Units {
    const val NBSP = ' '
    /** A whole percent in the given locale's format: "87%" in English, "87 %" in French and German (M13a-5). */
    fun percent(value: Int, locale: java.util.Locale = java.util.Locale.getDefault()): String =
        java.text.NumberFormat.getPercentInstance(locale).format(value / PERCENT)
    private const val PERCENT = 100.0
    fun megabytes(value: Int, unit: String) = "$value$NBSP$unit"
}

/** A decorative icon at a token size. Screens use this, never Material's Icon. */
@Composable
fun OuverIcon(icon: ImageVector, tint: Color, modifier: Modifier = Modifier, size: Dp = Size.Icon) =
    Icon(icon, contentDescription = null, tint = tint, modifier = modifier.size(size))

