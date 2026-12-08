package org.ouver.tools.analyze

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AnalyzeTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val log = mutableListOf<String>()

    @Test
    fun badArgumentsPrintUsage() {
        assertEquals(2, analyze(emptyList(), log::add))
        assertEquals(2, analyze(listOf("a.zip", "--out"), log::add))
        assertTrue(log.all { it == USAGE })
    }

    @Test
    fun missingOrDamagedZipWritesNoReport() {
        val out = File(tmp.root, "report.md")
        assertEquals(1, analyze(listOf(File(tmp.root, "none.zip").path, "--out", out.path), log::add))
        val damaged = tmp.newFile("bad.zip").also { it.writeText("not a zip") }
        assertEquals(1, analyze(listOf(damaged.path, "--out", out.path), log::add))
        assertFalse(out.exists())
        assertFalse(File(tmp.root, "report.md.tmp").exists())
    }

    @Test
    fun sampleSessionGivesTheThreeMeasures() {
        val sample = File(repoRoot(), "tests/fixtures/sample-session.zip")
        val out = File(tmp.root, "report.md")
        out.writeText("old report")
        assertEquals(0, analyze(listOf(sample.path, "--out", out.path), log::add))
        val md = out.readText()
        for (measure in listOf("Heard, take by take", "Takes agree", "DTW leave-one-out")) assertTrue(measure, md.contains(measure))
        assertTrue(md.contains("## Speaker 01") && md.contains("## Speaker 03"))
        // The legend explains *pending*; no table row may show it.
        assertFalse("a fixture take was never recognised", md.lines().any { it.startsWith("|") && it.contains("*pending*") })
    }

    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        return dir ?: error("repository root not found")
    }
}
