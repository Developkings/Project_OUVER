package org.ouver.app.ui.design

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp

/*
 * Capture controls shared by the screens that record the user (the sound dictionary's Teach page),
 * drawn after the round 1 mockup "Teach" and the round 2 capture tokens.
 */

/** One dot per take: kept takes teal, the take being recorded amber with a halo, the rest quiet. */
@Composable
fun TakeDots(done: Int, now: Int?, total: Int, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Space.S1), verticalAlignment = Alignment.CenterVertically) {
        for (n in 1..total) {
            val color = when {
                n == now -> OuverColor.Amber
                n <= done -> OuverColor.Teal
                else -> OuverColor.Text3.copy(alpha = OuverTint.Rest)
            }
            val halo = if (n == now) {
                Modifier.background(OuverColor.Amber.copy(alpha = OuverTint.Tag), CircleShape).padding(Size.TakeDotHalo)
            } else Modifier.padding(Size.TakeDotHalo)
            Box(halo) { Box(Modifier.size(Size.TakeDot).background(color, CircleShape)) }
        }
    }
}

/**
 * The big round record button: amber with a microphone, coral with a stop square while recording.
 * Its outer ring pulses while recording, unless motion is reduced. [label] is read by TalkBack.
 */
@Composable
fun CaptureButton(recording: Boolean, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, diameter: Dp = Size.CaptureButton) {
    val motion = LocalMotion.current
    val interaction = remember { MutableInteractionSource() }
    val pulse = if (recording && motion.loops) {
        val t = rememberInfiniteTransition(label = "capture")
        t.animateFloat(OuverTint.RingOuter, OuverTint.Halo, infiniteRepeatable(tween(MotionToken.Pulse, easing = LinearEasing), RepeatMode.Reverse), label = "ring").value
    } else OuverTint.RingOuter
    val main = if (recording) OuverColor.Coral else OuverColor.Amber
    Box(
        modifier
            .size(diameter + (Size.CaptureRing + Size.CaptureRingOuter) * 2)
            .graphicsLayer { alpha = if (enabled) 1f else OuverTint.Disabled }
            .background(main.copy(alpha = pulse), CircleShape)
            .padding(Size.CaptureRingOuter)
            .background(main.copy(alpha = OuverTint.Ring), CircleShape)
            .padding(Size.CaptureRing)
            .pressScale(interaction, round = true)
            .shadow(Size.Float, CircleShape, ambientColor = main, spotColor = main)
            .background(
                if (recording) Brush.radialGradient(listOf(OuverColor.Coral, OuverColor.Coral))
                else Brush.radialGradient(listOf(OuverColor.CaptureTop, OuverColor.Amber2), center = Offset.Unspecified),
                CircleShape,
            )
            .clickable(interaction, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (recording) OuverIcons.Stop else OuverIcons.Mic,
            contentDescription = null,
            tint = if (recording) OuverColor.White else OuverColor.AmberInk,
            modifier = Modifier.size(Size.CaptureIcon),
        )
    }
}

/** Loudness bars, newest on the right; empty places stay as quiet stubs so the row never jumps. */
@Composable
fun LevelBars(levels: List<Float>, count: Int, modifier: Modifier = Modifier) {
    Row(modifier.height(Size.WaveBars), horizontalArrangement = Arrangement.spacedBy(Size.WaveBar), verticalAlignment = Alignment.CenterVertically) {
        val padded = List((count - levels.size).coerceAtLeast(0)) { 0f } + levels.takeLast(count)
        for (v in padded) {
            val quiet = v < QUIET_LEVEL
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight(v.coerceAtLeast(MIN_BAR))
                    .background(if (quiet) OuverColor.Text3.copy(alpha = OuverTint.Rest) else OuverColor.Amber, RoundedCornerShape(Radius.Bar)),
            )
        }
    }
}

/** A filled amber tag with an icon, such as "From your dictionary, 92% sure" (M08 mockup frame 4). */
@Composable
fun AccentTag(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier) {
    Row(
        modifier
            .heightIn(min = Size.TagSmall)
            .background(Brush.verticalGradient(listOf(OuverColor.AmberLight, OuverColor.Amber2)), RoundedCornerShape(percent = 50))
            .padding(horizontal = Space.S2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S1),
    ) {
        Icon(icon, null, tint = OuverColor.AmberInk, modifier = Modifier.size(Size.IconSmall))
        // A sentence-long tag wraps at a large font instead of running out of its card (M13a-5:
        // «Aus Ihrem Wörterbuch, 87 % sicher» at font 2.0 on a phone).
        LabelText(text, OuverType.Tag, Modifier.weight(1f, fill = false), color = OuverColor.AmberInk)
    }
}

/** The seconds left before a word is spoken, in an amber ring. */
@Composable
fun CountBadge(seconds: Int, modifier: Modifier = Modifier) {
    Box(
        modifier.size(Size.Avatar).border(Size.StrokeBold, OuverColor.Amber, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        NoWrapText(seconds.toString(), OuverType.Label, color = OuverColor.Amber)
    }
}

private const val QUIET_LEVEL = 0.12f
private const val MIN_BAR = 0.12f
