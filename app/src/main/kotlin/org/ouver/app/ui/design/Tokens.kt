package org.ouver.app.ui.design

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/*
 * Design tokens of direction B "Conversation", taken from docs/mockups/directions/b/direction-b.css.
 * This file and Type.kt are the only places that hold raw colours and sizes. Components and screens
 * use these names; when a step is missing, add a token here instead of writing a number elsewhere.
 */

/** Colours. Surfaces are a blue-green family grown from the logo teal; amber marks the wearer's own actions. */
object OuverColor {
    val Ink0 = Color(0xFF04181A)
    val Ink1 = Color(0xFF082427)
    val Ink2 = Color(0xFF0D2F32)
    val Ink3 = Color(0xFF133B3F)
    val Ink4 = Color(0xFF1B4A4E)
    val Line = Color(0x14B2ECE2)
    val Line2 = Color(0x26B2ECE2)

    val Teal = Color(0xFF41D9C3)
    val Teal2 = Color(0xFF1FB5A3)
    val TealLight = Color(0xFF5FE6D2)
    val TealGlow = Color(0xFF7CF0DC)
    val TealInk = Color(0xFF032623)
    val Amber = Color(0xFFFFB84D)
    val Amber2 = Color(0xFFFF9A2E)
    val AmberLight = Color(0xFFFFC76C)
    val AmberInk = Color(0xFF2B1700)

    /** One colour per voice. Index 0 is the wearer's own voice. */
    val VoiceMe = Amber
    val VoiceA = Color(0xFFC7B2FF)
    val VoiceB = Color(0xFF82D4FF)
    val VoiceNeutral = Color(0xFF9FD8CF)
    val VoiceC = Color(0xFF9BE0A0)
    val VoiceD = Color(0xFFFFA8CF)

    /** Caption colours a known voice can take (M04c mockup, Rename), in the order offered. */
    val VoiceChoices = listOf(VoiceC, VoiceD, VoiceB, VoiceA, Teal)

    val Text1 = Color(0xFFEDF8F6)
    val Text2 = Color(0xFFA9C6C1)
    val Text3 = Color(0xFF79A19C)
    val Off = Color(0xFF5E7F7B)
    val White = Color(0xFFFFFFFF)
    val Shadow = Color(0xCC000608)
    val Danger = Color(0xFFFF8A80)
    /** The "recording now" dot (round2 mockup `--rec`). */
    val Coral = Color(0xFFFF6F61)
    /** The word to say on a capture prompt (`.say`). */
    val PromptInk = White
    val CaptureTop = Color(0xFFFFD08A)

    /** The neck display shows white on true black, like the original app. */
    val Oled = Color(0xFF000000)
    val OledBezel = Color(0xFF0E1516)
    val OledLabel = Color(0xFF99AAAA)

    /** Background glows of the screen surface. */
    val GlowTeal = Color(0x2B41D9C3)
    val GlowAmber = Color(0x12FFB84D)

    /** Translucent fills for chips, cards and navigation over the conversation. */
    val ChipFill = Color(0xBF133B3F)
    val SoftFill = Color(0xB3133B3F)
    val GhostFill = Color(0x8C1B4A4E)
    val CardTop = Color(0xB8174246)
    val CardBottom = Color(0xD10D2F32)
    val NavFill = Color(0xDB153E42)
    val RailFill = Color(0xD10F3235)
    val Scrim = Color(0xEB04181A)
    val Inset = Color(0x9904181A)
}

/** Alpha steps used to tint a voice colour into a surface (CSS color-mix percentages). */
object OuverTint {
    const val Bubble = 0.11f
    const val BubbleLine = 0.18f
    const val LiveBubble = 0.14f
    const val LiveLine = 0.38f
    const val LiveGlow = 0.26f
    const val Tag = 0.22f
    const val Halo = 0.18f
    const val Ring = 0.12f
    const val RingOuter = 0.05f
    const val AmberFill = 0.08f
    const val AmberLine = 0.5f
    const val OldText = 0.78f
    const val Disabled = 0.38f
    const val Track = 0.1f
    /** The fill of an error banner (M13a-4), so it reads as an error before its text is read. */
    const val ErrorFill = 0.08f
    /** Not-yet-done markers and quiet waveform bars (round2 mockup `.take-dots i`, `.bars i.q`). */
    const val Rest = 0.32f
    /** The chosen model row and replacement (M12d mockup `.mr.chosen`). */
    const val Chosen = 0.08f
    const val ChosenLine = 0.4f
    /** The outline of the selected conversation in the tablet history list. */
    const val SelectedLine = 0.6f
}

/** Spacing scale (CSS --sp-*), plus the few layout steps the screens need. */
object Space {
    /** No space: a padding or gap that one size class drops. */
    val None = 0.dp
    val S1 = 4.dp
    val S2 = 8.dp
    val S3 = 12.dp
    val S4 = 16.dp
    val S5 = 20.dp
    val S6 = 24.dp
    val S8 = 32.dp
    val S10 = 40.dp
    val S12 = 48.dp
    /** Room left under content for the floating pill navigation on phones. */
    val NavClearance = 96.dp
}

/** Corner radii. Larger blocks get larger radii. */
/** Shapes the screens share. */
object OuverShape {
    /** Fully rounded ends, for pills and tags. */
    val Pill = RoundedCornerShape(percent = 50)
}

object Radius {
    val S = 12.dp
    val M = 18.dp
    val L = 24.dp
    val XL = 30.dp
    val Bubble = 22.dp
    val BubbleTail = 6.dp
    val LiveBubble = 28.dp
    val LiveTail = 8.dp
    val Icon = 14.dp
    val Oled = 10.dp
    val Bar = 2.dp
}

/** Component sizes. Touch targets are never below [Hit]. */
object Size {
    val Hit = 48.dp
    val ChipHeight = 36.dp
    val TagHeight = 20.dp
    val Icon = 20.dp
    val IconSmall = 16.dp
    val IconLarge = 24.dp
    val Avatar = 32.dp
    val AvatarLive = 40.dp
    val Round = 56.dp
    val RoundMain = 76.dp
    val ToggleWidth = 52.dp
    val ToggleHeight = 32.dp
    val ToggleKnob = 24.dp
    val DevIcon = 44.dp
    val Dot = 8.dp
    val DotSmall = 6.dp
    val PillNavHeight = 64.dp
    val RailWidth = 96.dp
    /** The widest the labelled rail grows at a large font size (M13a-5). */
    val RailWidthMax = 224.dp
    val RailIndicatorWidth = 60.dp
    val RailIndicatorHeight = 36.dp
    val EqBar = 3.dp
    val EqHeight = 18.dp
    val Caret = 3.dp
    val ProgressHeight = 10.dp
    /** The loading ring (M13a-4): inline beside a status line, or alone in an empty area. */
    val Spinner = 20.dp
    val SpinnerLarge = 36.dp
    val SpinnerStroke = 2.5.dp
    val Stroke = 1.dp
    val StrokeBold = 1.5.dp
    val SideColumn = 340.dp
    val SideColumnCompact = 244.dp
    val ContentMax = 720.dp
    /** Widest a supporter's logo is shown on About; narrower screens give it the card's width. */
    val PartnerLogoMax = 320.dp
    val SplashMark = 96.dp
    val GlowSmall = 8.dp
    val Glow = 12.dp
    val Float = 18.dp
    val RingInner = 8.dp
    val RingOuter = 17.dp
    val ButtonPadding = 20.dp
    val ChipPaddingStart = 11.dp
    val ChipPaddingEnd = 13.dp

    // Capture controls (recording test, later the dictionary): round2 mockup `.rec`, `.wave`, `.take-dots`.
    val CaptureButton = 88.dp
    val CaptureButtonWide = 100.dp
    val CaptureIcon = 34.dp
    val CaptureRing = 9.dp
    val CaptureRingOuter = 10.dp
    val TakeDot = 8.dp
    val TakeDotHalo = 3.dp
    val Wave = 52.dp
    val WaveBars = 34.dp
    val WaveBar = 2.dp
    val StripTag = 30.dp
    val TagSmall = 24.dp
    val Bead = 34.dp
    val ListRow = 52.dp
    /** Dialogs never grow wider than this on big tablets. */
    val DialogWidth = 520.dp

    // Speaking under the captions (round1 mockup `.ta`; m13a5 fused mockup).
    val TextAreaMin = 96.dp
    /** The typing row under the captions: field height and speak button (m13a5 mockup). */
    val Composer = 52.dp
    val ComposerTablet = 60.dp
    /** A radio choice (round1 mockup `.radio`), used by the caption languages page. */
    val Radio = 22.dp
    val RadioDot = 10.dp
    val Underline = 2.dp

    // Speech trainer (m09 mockup notes: drawing 132 dp, 200 dp when not scored, 300 dp on tablets).
    val Drawing = 132.dp
    val DrawingLarge = 200.dp
    val DrawingTablet = 300.dp
    val VowelArea = 168.dp
    val VowelDot = 14.dp
    val MeterLabel = 56.dp
    val MapCell = 52.dp
    val ReachedRing = 88.dp
    val RingStroke = 8.dp

    // Comparison strips (m09d.css `.lane`): phone lanes are shorter so goal, both takes and actions fit.
    val Lane = 16.dp
    val LaneTall = 24.dp
    val LaneTablet = 22.dp
    val LaneTallTablet = 30.dp
    val LaneLabel = 52.dp
    val WordCard = 64.dp
    val CheckBox = 22.dp
}

/** Type sizes (CSS --fs-*). Grown by the size-class scale, never by screen percentages. */
object TypeSize {
    val S12 = 12.sp
    val S13 = 13.sp
    val S14 = 14.sp
    val S15 = 15.sp
    val S16 = 16.sp
    val S17 = 17.sp
    val S20 = 20.sp
    val S24 = 24.sp
    val S28 = 28.sp
    val S32 = 32.sp
    val S40 = 40.sp
    val CaptionLive = 28.sp
    val CaptionLiveWide = 40.sp
    /** The word to say in a capture prompt (round2 mockup `.say`): phone, phone landscape, tablet portrait, tablet landscape. */
    val Prompt = 64.sp
    val PromptCompact = 48.sp
    val PromptMid = 96.sp
    val PromptWide = 128.sp
    /** The live caret's box, relative to the caption type so it grows with it. */
    val CaretBoxWidth = 0.3.em
    val CaretBoxHeight = 0.95.em
}

/** Motion. Every duration passes through [Motion] so reduced motion can turn it off. */
object MotionToken {
    const val Short = 160
    const val Medium = 320
    const val Long = 600
    const val EqCycle = 1100
    const val Pulse = 1400
    /** One turn of the loading ring, and the share of the ring its arc covers. */
    const val Spin = 1000
    const val SpinArc = 100f
    const val Splash = 1100
    /** How long the splash stays when motion is reduced: a still frame, not an animation. */
    const val SplashHold = 700
    const val PressScale = 0.96f
    const val PressScaleRound = 0.94f
    /** cubic-bezier(0.2, 0.8, 0.2, 1) */
    const val EaseX1 = 0.2f
    const val EaseY1 = 0.8f
    const val EaseX2 = 0.2f
    const val EaseY2 = 1f

    /** Equaliser: bar heights as a share of the row, their offsets in the cycle, and the lowest pulse. */
    val EqHeights = listOf(0.45f, 0.85f, 0.6f, 1f, 0.5f)
    val EqDelays = listOf(200, 600, 400, 900, 100)
    const val EqLow = 0.55f
    /** Live tag pulse: lowest opacity. Caret blink: share of the cycle it is visible. */
    const val PulseLow = 0.35f
    const val BlinkOn = 0.5f

    /** Splash choreography as shares of its progress: the mark, then the brand line, then the name. */
    const val SplashMarkEnd = 0.5f
    const val SplashOverStart = 0.3f
    const val SplashOverEnd = 0.7f
    const val SplashNameStart = 0.45f
    /** The mark grows from this scale to 1; the name rises by this share of its height. */
    const val SplashMarkFrom = 0.7f
    const val SplashNameRise = 0.4f
}
