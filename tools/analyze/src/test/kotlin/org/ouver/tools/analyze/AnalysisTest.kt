package org.ouver.tools.analyze

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.ouver.core.audio.WavWriter
import org.ouver.core.speech.Language
import org.ouver.recording.PromptKind
import org.ouver.recording.SessionArchive
import org.ouver.recording.Take
import java.io.ByteArrayInputStream
import kotlin.math.PI
import kotlin.math.sin

class AnalysisTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun take(prompt: String, index: Int, n: Int, speaker: Int = 1, heard: String? = prompt) =
        Take(speaker, 1, Language.ENGLISH, index, prompt, PromptKind.WORD, n, 500, heard)

    @Test
    fun analysisCountsTheThreeMeasures() {
        // Speaker 1: "up" rises, "down" falls, three takes each at different speeds. Vosk heard "down" once as "town".
        val takes = mutableListOf<Take>()
        val audio = HashMap<String, ShortArray>()
        for (n in 1..3) {
            val up = take("up", 1, n, heard = "up")
            val down = take("down", 2, n, heard = if (n == 2) "town" else "Down ")
            takes += up; takes += down
            audio[up.key] = sweep(400.0, 1_400.0, 0.4 + 0.05 * n)
            audio[down.key] = sweep(1_400.0, 400.0, 0.4 + 0.05 * n)
        }
        val pending = take("up", 1, 4, heard = null)
        takes += pending
        audio[pending.key] = sweep(400.0, 1_400.0, 0.5)
        val zip = tmp.newFile("a.zip")
        zip.outputStream().use { out -> SessionArchive.write(out, takes) { ByteArrayInputStream(WavWriter.toBytes(audio.getValue(it.key))) } }

        val result = SessionArchive.read(zip).use { Analysis.run(it) }
        val s = result.single()
        val up = s.words.first { it.prompt == "up" }
        val down = s.words.first { it.prompt == "down" }
        assertEquals(listOf("up", "down"), s.words.map { it.prompt })
        assertEquals(3, up.recognisedCount)
        assertEquals(3, up.agreeCount)
        assertEquals(2, down.agreeCount)
        assertEquals(2, down.heardAsPromptCount)
        assertEquals(4, up.dtwCorrect)
        assertEquals(3, down.dtwCorrect)

        val md = Analysis.toMarkdown("a.zip", result)
        assertTrue(md, md.contains("| Speaker 01 | 7 | 5 of 6 (83%) | 5 of 6 (83%) | 7 of 7 (100%) |"))
        assertTrue(md, md.contains("down · town · down"))
        assertTrue(md, md.contains("*pending*"))
    }

    @Test
    fun markdownEscapesPipes() {
        val r = Analysis.SpeakerResult(1, listOf(Analysis.WordResult(1, "a|b", PromptKind.WORD, listOf(Analysis.TakeResult(take("a|b", 1, 1, heard = "x|y"), null)))))
        val md = Analysis.toMarkdown("z.zip", listOf(r))
        assertTrue(md, md.contains("a\\|b") && md.contains("x\\|y") && md.contains("(none)"))
    }

    private fun sweep(fromHz: Double, toHz: Double, seconds: Double): ShortArray {
        val n = (seconds * 16_000).toInt()
        var phase = 0.0
        return ShortArray(n + 3_200) { i ->
            val k = i - 1_600
            if (k < 0 || k >= n) 0 else {
                phase += 2 * PI * (fromHz + (toHz - fromHz) * k / n) / 16_000
                (0.5 * sin(PI * k / n) * sin(phase) * 32_000).toInt().toShort()
            }
        }
    }
}
