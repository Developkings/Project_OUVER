package org.ouver.app.ui.design

import androidx.compose.animation.core.InfiniteTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.Dp

/** How a caption line is drawn: older lines dim, the wearer's own on the right, the live one largest. */
enum class LineStyle { OLD, NORMAL, ME, LIVE }

/**
 * Who said a line: their colour, and a letter for the avatar. Without a letter the avatar shows
 * [icon], or the captions mark when that is null too.
 */
data class Speaker(val name: String?, val color: Color, val letter: String? = null, val icon: ImageVector? = null)

private const val BUBBLE_SHARE = 0.86f
private const val CARET_ID = "caret"

/** One line of the conversation. [wide] uses the larger live type of tablets in landscape. */
@Composable
fun ConversationLine(
    speaker: Speaker,
    said: String,
    style: LineStyle,
    modifier: Modifier = Modifier,
    liveTag: String? = null,
    wide: Boolean = false,
    /** Characters of [said] to mark in amber: the user's name in "Call me" mode (M04b mockup, frame 3). */
    mark: IntRange? = null,
) {
    val live = style == LineStyle.LIVE
    val me = style == LineStyle.ME
    val v = speaker.color
    val tail = if (live) Radius.LiveTail else Radius.BubbleTail
    val round = if (live) Radius.LiveBubble else Radius.Bubble
    val shape = if (me) RoundedCornerShape(round, tail, round, round) else RoundedCornerShape(tail, round, round, round)
    val fill = if (live) {
        v.copy(alpha = OuverTint.LiveBubble).compositeOver(OuverColor.Ink3)
    } else {
        v.copy(alpha = OuverTint.Bubble).compositeOver(OuverColor.Ink2)
    }
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Space.S3, if (me) Alignment.End else Alignment.Start),
        verticalAlignment = Alignment.Top,
    ) {
        if (!me) Avatar(speaker, live)
        Column(
            Modifier
                .weight(BUBBLE_SHARE, fill = false)
                .clip(shape)
                .background(fill)
                .then(if (live) Modifier.background(Brush.radialGradient(listOf(v.copy(alpha = OuverTint.LiveGlow), v.copy(alpha = 0f)))) else Modifier)
                .border(Size.Stroke, v.copy(alpha = if (live) OuverTint.LiveLine else OuverTint.BubbleLine), shape)
                .padding(horizontal = if (live) Space.S5 else Space.S4, vertical = if (live) Space.S4 else Space.S3),
        ) {
            if (speaker.name != null || liveTag != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalAlignment = Alignment.CenterVertically) {
                    speaker.name?.let { NoWrapText(it, OuverType.Who, color = v) }
                    if (liveTag != null) LiveTag(liveTag, v)
                }
                Gap(Space.S1)
            }
            when {
                live -> LiveText(said, v, if (wide) OuverType.SaidLiveWide else OuverType.SaidLive, mark)
                else -> Text(
                    marked(said, mark),
                    style = OuverType.Said,
                    color = if (style == LineStyle.OLD) OuverColor.Text1.copy(alpha = OuverTint.OldText) else OuverColor.Text1,
                )
            }
        }
        if (me) Avatar(speaker, live = false)
    }
}

/** The live line ends in a blinking caret, so the reader sees the words are still coming. */
@Composable
private fun LiveText(said: String, color: Color, style: androidx.compose.ui.text.TextStyle, mark: IntRange?) {
    val text = buildAnnotatedString {
        append(marked(said, mark))
        appendInlineContent(CARET_ID, "|")
    }
    val caret = mapOf(
        CARET_ID to InlineTextContent(Placeholder(TypeSize.CaretBoxWidth, TypeSize.CaretBoxHeight, PlaceholderVerticalAlign.TextCenter)) {
            val alpha = blink()
            Box(Modifier.fillMaxHeight().padding(start = Size.Caret / 2).width(Size.Caret).alpha(alpha).background(color, RoundedCornerShape(Radius.Bar)))
        },
    )
    Text(text, style = style, color = OuverColor.White, inlineContent = caret)
}

/** [said] with the characters in [mark] in bold amber; a range outside the text is ignored. */
private fun marked(said: String, mark: IntRange?): androidx.compose.ui.text.AnnotatedString = buildAnnotatedString {
    append(said)
    if (mark != null && mark.first >= 0 && mark.last < said.length && !mark.isEmpty()) {
        addStyle(
            androidx.compose.ui.text.SpanStyle(color = OuverColor.Amber, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
            mark.first,
            mark.last + 1,
        )
    }
}

/** 1 or 0, switching every half cycle; always 1 with reduced motion. */
@Composable
private fun blink(): Float {
    val motion = LocalMotion.current
    if (!motion.loops) return 1f
    val t = rememberInfiniteTransition(label = "caret")
    val v by t.animateFloat(1f, 0f, infiniteRepeatable(tween(MotionToken.EqCycle, easing = { if (it < MotionToken.BlinkOn) 0f else 1f }), RepeatMode.Restart), label = "blink")
    return v
}

/** A speaker's round avatar outside a caption line: a known voice in a list (M04c Voices). */
@Composable
fun SpeakerAvatar(speaker: Speaker) = Avatar(speaker, live = false)

@Composable
private fun Avatar(speaker: Speaker, live: Boolean) {
    val d: Dp = if (live) Size.AvatarLive else Size.Avatar
    Box(
        Modifier
            .size(d + Space.S2)
            .background(speaker.color.copy(alpha = OuverTint.Halo), CircleShape)
            .padding(Space.S1)
            .background(speaker.color, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        val letter = speaker.letter
        if (letter != null) {
            NoWrapText(letter, if (live) OuverType.AvatarLetter.copy(fontSize = TypeSize.S17) else OuverType.AvatarLetter, color = OuverColor.Ink0)
        } else {
            Icon(speaker.icon ?: OuverIcons.Captions, null, tint = OuverColor.Ink0, modifier = Modifier.size(Size.IconSmall))
        }
    }
}

/** A small "now" pill with a pulsing dot. */
@Composable
fun LiveTag(text: String, color: Color, modifier: Modifier = Modifier) {
    val motion = LocalMotion.current
    val pulse = if (motion.loops) {
        val t = rememberInfiniteTransition(label = "pulse")
        val a by t.animateFloat(1f, MotionToken.PulseLow, infiniteRepeatable(tween(MotionToken.Pulse / 2), RepeatMode.Reverse), label = "pulse")
        a
    } else 1f
    Row(
        modifier
            .heightIn(min = Size.TagHeight)
            .clip(RoundedCornerShape(percent = 50))
            .background(color.copy(alpha = OuverTint.Tag))
            .padding(horizontal = Space.S2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S1),
    ) {
        Box(Modifier.size(Size.DotSmall).alpha(pulse).background(color, CircleShape))
        NoWrapText(text, OuverType.Tag, color = color)
    }
}


/** The listening equaliser: the one constant motion cue. Still bars with reduced motion or when [active] is false. */
@Composable
fun Equalizer(active: Boolean, modifier: Modifier = Modifier, color: Color = OuverColor.Teal) {
    val motion = LocalMotion.current
    val transition: InfiniteTransition? = if (motion.loops && active) rememberInfiniteTransition(label = "eq") else null
    Row(modifier.height(Size.EqHeight), horizontalArrangement = Arrangement.spacedBy(Size.Caret - Size.Stroke / 2), verticalAlignment = Alignment.CenterVertically) {
        MotionToken.EqHeights.forEachIndexed { i, h ->
            val scale = transition?.let {
                val s by it.animateFloat(MotionToken.EqLow, 1f, infiniteRepeatable(tween(MotionToken.EqCycle, easing = motion.easing), RepeatMode.Reverse, StartOffset(MotionToken.EqDelays[i])), label = "bar$i")
                s
            } ?: 1f
            Box(
                Modifier
                    .width(Size.EqBar)
                    .fillMaxHeight(h)
                    .graphicsLayer { scaleY = scale }
                    .background(if (active) color else OuverColor.Off, RoundedCornerShape(Radius.Bar)),
            )
        }
    }
}

/** Keeps a bubble from growing past a readable line length on wide screens. */
fun Modifier.readableWidth(): Modifier = widthIn(max = Size.ContentMax)
