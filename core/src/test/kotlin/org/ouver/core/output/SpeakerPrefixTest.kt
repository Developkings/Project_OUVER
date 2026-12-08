package org.ouver.core.output

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.ouver.core.text.DisplayProfile
import org.ouver.core.text.Measure
import org.ouver.core.text.TextWrap
import org.ouver.core.voice.SpeakerLabel
import org.ouver.core.voice.SpeakerPrefix

/**
 * M04d Done when 3: the Ouver display and the USB monocle get the speaker's name or letter before the
 * caption, joined in core before wrapping, so devices never wrap.
 */
class SpeakerPrefixTest {

    /** The app's English strings, as the caption service passes them. */
    private val prefixes = SpeakerPrefix(letter = "Speaker %1\$s", you = "You", format = "%1\$s: ")

    private val profiles = listOf(
        DisplayProfile(21, 4), // Ouver display, 128×64 OLED
        MonocleFormat.PROFILE, // USB monocle, bytes
        DisplayProfile(32, 6), // a wider display
    )

    private val accented = "A Conceição já está à porta, não é?"

    @Test
    fun knownVoicesGetTheirNameAndUnknownOnesTheirLetter() {
        assertEquals("Ana: ", prefixes.of(SpeakerLabel.Named(1, "Ana", 0)))
        assertEquals("Speaker A: ", prefixes.of(SpeakerLabel.Letter(0)))
        assertEquals("Speaker C: ", prefixes.of(SpeakerLabel.Letter(2)))
        assertEquals("You: ", prefixes.of(SpeakerLabel.Wearer))
        assertEquals("You: ", prefixes.of(SpeakerLabel.Typed))
        assertEquals("", prefixes.of(null))
        // Every label survives the history's speaker column (M13a-5 added Typed).
        for (label in listOf(SpeakerLabel.Named(3, "Zé", 7), SpeakerLabel.Letter(1), SpeakerLabel.Wearer, SpeakerLabel.FromDictionary, SpeakerLabel.Typed)) {
            assertEquals(label, SpeakerLabel.decode(label.encode()))
        }
        // A name holding format characters is shown as typed.
        assertEquals("50% Zé: ", prefixes.of(SpeakerLabel.Named(2, "50% Zé", 0)))
    }

    @Test
    fun displayPagesStartWithTheLabelAndWrapWithIt() {
        for (label in listOf<SpeakerLabel>(SpeakerLabel.Named(1, "Grandma Marta", 0), SpeakerLabel.Letter(1))) {
            val shown = Shown(accented, isFinal = true, prefix = prefixes.of(label))
            val name = prefixes.of(label)
            for (profile in profiles.filter { it.measure == Measure.CHARACTERS }) {
                val page = CaptionPages.pageFor(shown.line, profile)!!
                assertEquals(TextWrap.lastPage("$name$accented", profile), page.lines)
                assertTrue("$profile: ${page.lines}", page.lines.first().startsWith(name.substringBefore(' ')))
                page.lines.forEach { assertTrue("$profile: '$it' too wide", it.length <= profile.columns) }
                // Every word, accented ones included, is whole on some line.
                ("$name$accented").split(' ').forEach { w -> assertTrue("$profile lost '$w'", page.lines.any { w in it }) }
            }
        }
    }

    @Test
    fun theMonocleGetsTheLabelBeforeTheWordsWithinItsByteLines() {
        val bytes = MonocleFormat.forText(Shown("Já são três horas", isFinal = true, prefix = prefixes.of(SpeakerLabel.Letter(0))).line)
        val text = String(bytes, Charsets.UTF_8)
        assertTrue(text, text.startsWith("Speaker A: Já são"))
        assertEquals(0x0A.toByte(), bytes.last())
        // Each padded line is exactly 21 bytes, so the firmware's cuts never split "três".
        val body = bytes.copyOf(bytes.size - 1)
        val first = String(body.copyOfRange(0, MonocleFormat.LINE_BYTES), Charsets.UTF_8).trimEnd()
        assertEquals("Speaker A: Já são", first)
        assertEquals("três horas", String(body.copyOfRange(MonocleFormat.LINE_BYTES, body.size), Charsets.UTF_8))

        val named = String(MonocleFormat.forText(Shown("olá", isFinal = true, prefix = prefixes.of(SpeakerLabel.Named(1, "Ana", 0))).line), Charsets.UTF_8)
        assertEquals("Ana: olá\n", named)
    }

    @Test
    fun aLineWithoutASpeakerIsSentAsBefore() {
        val plain = Shown("um dois", isFinal = false)
        assertEquals("um dois", plain.line)
        assertEquals(MonocleFormat.forText("um dois").toList(), MonocleFormat.forText(plain.line).toList())
    }
}
