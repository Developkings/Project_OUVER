package org.ouver.tools.analyze

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DictionaryEvalTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val log = mutableListOf<String>()

    private val fixture: File by lazy {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        File(dir ?: error("repository root not found"), "tests/fixtures/dictionary.zip")
    }

    @Test
    fun badArgumentsPrintUsage() {
        assertEquals(2, dictionary(emptyList(), log::add))
        assertEquals(2, dictionary(listOf("a.zip", "b.zip"), log::add))
        assertTrue(log.all { it == DICTIONARY_USAGE })
    }

    @Test
    fun missingDamagedOrIncompleteFixtureIsRefused() {
        assertEquals(1, dictionary(listOf(File(tmp.root, "none.zip").path), log::add))
        val damaged = tmp.newFile("bad.zip").also { it.writeText("not a zip") }
        assertEquals(1, dictionary(listOf(damaged.path), log::add))
        // A manifest row whose WAV is missing.
        val incomplete = File(tmp.root, "incomplete.zip")
        ZipOutputStream(incomplete.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("manifest.tsv"))
            z.write("user\tword\trole\ttake\tfile\ntest\twater\tteach\t1\tgone.wav\n".toByteArray())
            z.closeEntry()
        }
        assertEquals(1, dictionary(listOf(incomplete.path), log::add))
    }

    @Test
    fun fixtureMeetsTheTargetsWithTheShippedLimits() {
        assertEquals(0, dictionary(listOf(fixture.path), log::add))
        val s = DictionaryEval.score(DictionaryEval.read(fixture), "test")
        assertEquals(100, s.held)
        assertEquals(50, s.oov)
        assertTrue(s.matchRate >= DICTIONARY_TARGET && s.rejectRate >= DICTIONARY_TARGET)
    }

    @Test
    fun aLimitFarTooLooseFailsTheRejectionTarget() {
        // Planted fault: with no real limit, untaught words are taken for taught ones.
        val s = DictionaryEval.score(DictionaryEval.read(fixture), "test", alpha = 100.0, margin = 1.0)
        assertFalse(s.passes)
        assertTrue(s.rejectRate < DICTIONARY_TARGET)
    }
}
