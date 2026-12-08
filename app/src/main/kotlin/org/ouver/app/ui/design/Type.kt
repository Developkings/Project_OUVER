package org.ouver.app.ui.design

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import org.ouver.app.R

/*
 * The two fonts are bundled as variable font files (res/font, SIL OFL 1.1, see THIRD_PARTY.md):
 * no downloadable fonts and no network. Each weight is one instance of the variable file.
 */

/** Optical size used for display text: titles run from 17 to 40 sp. */
private const val DISPLAY_OPSZ = 32f

@OptIn(ExperimentalTextApi::class)
private fun display(weight: Int) = Font(
    R.font.bricolage_grotesque,
    FontWeight(weight),
    variationSettings = FontVariation.Settings(
        FontVariation.weight(weight),
        FontVariation.Setting("opsz", DISPLAY_OPSZ),
    ),
)

@OptIn(ExperimentalTextApi::class)
private fun body(weight: Int) = Font(
    R.font.atkinson_hyperlegible_next,
    FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** Bricolage Grotesque: titles and big figures only (ui-quality rule 13). */
val DisplayFamily = FontFamily(display(500), display(600), display(700), display(800))

/** Atkinson Hyperlegible Next: all other text. */
val BodyFamily = FontFamily(body(400), body(500), body(600), body(700), body(800))

/** Text styles by role. Body text is never under 14 sp on phones; nothing is under 12 sp. */
object OuverType {
    val PageTitle = TextStyle(fontFamily = DisplayFamily, fontWeight = FontWeight.Bold, fontSize = TypeSize.S32, letterSpacing = (-0.025).em)
    val StateTitle = TextStyle(fontFamily = DisplayFamily, fontWeight = FontWeight.Bold, fontSize = TypeSize.S24, letterSpacing = (-0.02).em)
    val CardTitle = TextStyle(fontFamily = DisplayFamily, fontWeight = FontWeight.Bold, fontSize = TypeSize.S17, letterSpacing = (-0.01).em)
    val Figure = TextStyle(fontFamily = DisplayFamily, fontWeight = FontWeight.ExtraBold, fontSize = TypeSize.S17)
    val AvatarLetter = TextStyle(fontFamily = DisplayFamily, fontWeight = FontWeight.ExtraBold, fontSize = TypeSize.S14)
    val SplashName = TextStyle(fontFamily = DisplayFamily, fontWeight = FontWeight.ExtraBold, fontSize = TypeSize.S40 * 1.6f, letterSpacing = (-0.03).em)
    val SplashOver = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.Bold, fontSize = TypeSize.S12, letterSpacing = 0.32.em)

    val Body = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.Normal, fontSize = TypeSize.S16, lineHeight = TypeSize.S16 * 1.38f)
    val BodySmall = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.Normal, fontSize = TypeSize.S14, lineHeight = TypeSize.S14 * 1.35f)
    val Label = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.Bold, fontSize = TypeSize.S15)
    val LabelSmall = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.SemiBold, fontSize = TypeSize.S13)
    val NavLabel = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.Bold, fontSize = TypeSize.S14)
    val RailLabel = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.Bold, fontSize = TypeSize.S13)
    val Tag = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.Bold, fontSize = TypeSize.S12)
    val Who = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.Bold, fontSize = TypeSize.S13)
    val Said = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.Normal, fontSize = TypeSize.S17, lineHeight = TypeSize.S17 * 1.38f)
    /** Said text where a tablet gives it room, such as History's reading pane. */
    val SaidWide = Said.copy(fontSize = TypeSize.S20, lineHeight = TypeSize.S20 * 1.38f)
    val SaidLive = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.SemiBold, fontSize = TypeSize.CaptionLive, lineHeight = TypeSize.CaptionLive * 1.22f, letterSpacing = (-0.005).em)
    val SaidLiveWide = SaidLive.copy(fontSize = TypeSize.CaptionLiveWide, lineHeight = TypeSize.CaptionLiveWide * 1.18f)
    val Oled = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.SemiBold, fontSize = TypeSize.S17, lineHeight = TypeSize.S17 * 1.2f)
    val OledLabel = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.Bold, fontSize = TypeSize.S12)
    /** Text being composed on the Speak screen, and its larger tablet size. */
    val Compose = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.SemiBold, fontSize = TypeSize.S20, lineHeight = TypeSize.S20 * 1.38f)
    val Quote = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.Normal, fontSize = TypeSize.S15, lineHeight = TypeSize.S15 * 1.35f)
    val LabelLarge = TextStyle(fontFamily = BodyFamily, fontWeight = FontWeight.Bold, fontSize = TypeSize.S17)
    /** The word to say on a capture prompt; callers pick the size by size class and word length. */
    val Prompt = TextStyle(fontFamily = DisplayFamily, fontWeight = FontWeight.ExtraBold, fontSize = TypeSize.Prompt, lineHeight = TypeSize.Prompt, letterSpacing = (-0.03).em)
}
