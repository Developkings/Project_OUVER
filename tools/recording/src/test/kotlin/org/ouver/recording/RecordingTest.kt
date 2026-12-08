package org.ouver.recording

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.ouver.core.audio.WavReader
import org.ouver.core.audio.WavWriter
import org.ouver.core.speech.Language
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RecordingTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun take(prompt: String, index: Int, n: Int, speaker: Int = 1, heard: String? = prompt) =
        Take(speaker, 1, Language.ENGLISH, index, prompt, PromptKind.WORD, n, 500, heard)

    private inline fun <reified E : Throwable> expect(message: String, block: () -> Unit) {
        try {
            block()
            fail("no ${E::class.simpleName}")
        } catch (e: Throwable) {
            if (e !is E) throw e
            assertTrue("'${e.message}' lacks '$message'", (e.message ?: "").contains(message))
        }
    }

    // ---- Prompt lists ----

    @Test
    fun promptListParses() {
        val list = PromptList.parse("# English\n\nword: water\nsyllable: ba\n  word:  thank you  \n")
        assertEquals(listOf(Prompt("water", PromptKind.WORD), Prompt("ba", PromptKind.SYLLABLE), Prompt("thank you", PromptKind.WORD)), list)
    }

    @Test
    fun promptListRefusesBadLines() {
        expect<RecordingFormatException>("Line 1") { PromptList.parse("water") }
        expect<RecordingFormatException>("unknown kind") { PromptList.parse("noun: water") }
        expect<RecordingFormatException>("listed twice") { PromptList.parse("word: a\nword: a") }
        expect<RecordingFormatException>("1 to 40") { PromptList.parse("word: " + "x".repeat(41)) }
        expect<RecordingFormatException>("empty") { PromptList.parse("# nothing\n") }
    }

    @Test
    fun committedPromptListsParse() {
        // Each prompt list in tests/ follows SPEC.md §4: about 20 words and 10 syllables.
        for (language in listOf(Language.ENGLISH, Language.PORTUGUESE)) {
            val file = File(repoRoot(), "tests/" + PromptList.fileName(language))
            val list = PromptList.parse(file.readText())
            assertEquals("$file words", 20, list.count { it.kind == PromptKind.WORD })
            assertEquals("$file syllables", 10, list.count { it.kind == PromptKind.SYLLABLE })
        }
    }

    // ---- Manifest ----

    @Test
    fun manifestRoundTripsIncludingPendingAndTabs() {
        val takes = listOf(take("water", 1, 1), take("water", 1, 2, heard = null), take("fish", 2, 1, heard = "fi\tsh\nx"))
        val back = Manifest.parse(Manifest.write(takes))
        assertEquals(takes.take(2), back.take(2))
        assertNull(back[1].heard)
        assertEquals("fi sh x", back[2].heard)
        assertEquals("takes/s01/session1/02-1.wav", back[2].file)
    }

    @Test
    fun manifestRefusesForeignNewerAndDamagedFiles() {
        val good = Manifest.write(listOf(take("water", 1, 1)))
        expect<RecordingFormatException>("Not an Ouver") { Manifest.parse(good.replace(Manifest.APP_ID, "other-app")) }
        expect<RecordingFormatException>("newer") { Manifest.parse(good.replace("\t1\n", "\t2\n")) }
        expect<RecordingFormatException>("columns") { Manifest.parse(good.replace("heard", "said")) }
        expect<RecordingFormatException>("Line 3") { Manifest.parse(good.replace("\twater\t", "\twater\textra\t")) }
        expect<RecordingFormatException>("unknown language") { Manifest.parse(good.replace("\ten-us\t", "\txx\t")) }
        expect<RecordingFormatException>("take must be") { Manifest.parse(good.replace("\tword\t1\t", "\tword\t0\t")) }
        expect<RecordingFormatException>("recognised") { Manifest.parse(good.replace("\tyes\t", "\tmaybe\t")) }
        expect<RecordingFormatException>("listed twice") { Manifest.parse(good + good.lines()[2] + "\n") }
        expect<RecordingFormatException>("Empty") { Manifest.parse("") }
    }

    @Test
    fun manifestPathsCannotLeaveTheArchive() {
        // A prompt like "../../x" is only a label: the file name is built from numbers.
        val t = take("../../evil", 1, 1)
        assertEquals("takes/s01/session1/01-1.wav", t.file)
    }

    // ---- Archive ----

    @Test
    fun archiveRoundTripsAudio() {
        val takes = listOf(take("water", 1, 1), take("water", 1, 2))
        val audio = takes.associate { it.key to ShortArray(800) { i -> (i * it.take).toShort() } }
        val zip = tmp.newFile("s.zip")
        zip.outputStream().use { out -> SessionArchive.write(out, takes) { ByteArrayInputStream(WavWriter.toBytes(audio.getValue(it.key))) } }
        SessionArchive.read(zip).use { a ->
            assertEquals(takes, a.takes)
            for (t in takes) assertArrayEquals(audio.getValue(t.key), a.samples(t))
        }
    }

    @Test
    fun archiveRefusesMissingAndDamagedEntries() {
        val notZip = tmp.newFile("n.zip").also { it.writeText("hello") }
        expect<RecordingFormatException>("Not a zip") { SessionArchive.read(notZip) }

        val noManifest = zipOf("other.txt" to "x".toByteArray())
        expect<RecordingFormatException>("No manifest") { SessionArchive.read(noManifest) }

        val t = take("water", 1, 1)
        val missingWav = zipOf(Manifest.FILE to Manifest.write(listOf(t)).toByteArray())
        expect<RecordingFormatException>("Missing takes/s01") { SessionArchive.read(missingWav) }

        val badWav = zipOf(Manifest.FILE to Manifest.write(listOf(t)).toByteArray(), t.file to "RIFFxxxx".toByteArray())
        SessionArchive.read(badWav).use { a -> expect<java.io.IOException>("") { a.samples(t) } }
    }

    @Test
    fun wavWriterOutputReadsBack() {
        val s = ShortArray(321) { (it * 97 - 15_000).toShort() }
        assertArrayEquals(s, WavReader.readSamples(ByteArrayInputStream(WavWriter.toBytes(s))))
        expect<org.ouver.core.audio.WavFormatException>("Too long") {
            WavReader.readSamples(ByteArrayInputStream(WavWriter.toBytes(s)), maxSamples = 100)
        }
    }

    private fun zipOf(vararg entries: Pair<String, ByteArray>): File {
        val f = tmp.newFile()
        ZipOutputStream(f.outputStream()).use { z ->
            for ((name, bytes) in entries) {
                z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry()
            }
        }
        return f
    }

    companion object {
        fun repoRoot(): File {
            var dir: File? = File("").absoluteFile
            while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
            return dir ?: error("repository root not found")
        }
    }
}
