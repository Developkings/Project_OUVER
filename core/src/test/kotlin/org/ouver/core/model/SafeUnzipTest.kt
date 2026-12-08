package org.ouver.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SafeUnzipTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun zipFile(bytes: ByteArray): File = tmp.newFile("in.zip").apply { writeBytes(bytes) }

    @Test
    fun unpacksNormalArchive() {
        val target = File(tmp.root, "out")
        SafeUnzip.unzip(zipFile(ZipFixtures.zip("m/" to "", "m/conf/a.txt" to "hello")), target, 1_000_000)
        assertEquals("hello", File(target, "m/conf/a.txt").readText())
    }

    @Test
    fun refusesParentPathAndWritesNothing() {
        val target = File(tmp.root, "deep/out")
        val zip = zipFile(ZipFixtures.zip("m/ok.txt" to "fine", "../escape.txt" to "bad"))
        assertRefused { SafeUnzip.unzip(zip, target, 1_000_000) }
        assertFalse(File(tmp.root, "deep/escape.txt").exists())
        // Names are checked before any write, so the good entry before the bad one is not written either.
        assertFalse(File(target, "m/ok.txt").exists())
    }

    @Test
    fun refusesNestedParentPath() {
        val zip = zipFile(ZipFixtures.zip("m/../../escape.txt" to "bad"))
        assertRefused { SafeUnzip.unzip(zip, File(tmp.root, "a/out"), 1_000_000) }
        assertFalse(File(tmp.root, "escape.txt").exists())
    }

    @Test
    fun refusesAbsoluteAndBackslashPaths() {
        val root = tmp.newFolder("r")
        for (name in listOf("/etc/passwd", "C:/x.txt", "m\\..\\..\\x.txt", "")) {
            assertRefused(name) { SafeUnzip.resolveInside(root, name) }
        }
    }

    @Test
    fun acceptsPlainNames() {
        val root = tmp.newFolder("r")
        assertEquals(File(root, "m/a..b/c.txt").canonicalFile, SafeUnzip.resolveInside(root, "m/a..b/c.txt"))
    }

    @Test
    fun stopsZipBomb() {
        val target = File(tmp.root, "out")
        assertRefused { SafeUnzip.unzip(zipFile(ZipFixtures.bomb(2_000_000)), target, 1_000_000) }
    }

    @Test
    fun refusesTooManyEntries() {
        val zip = zipFile(ZipFixtures.zip("a" to "1", "b" to "2", "c" to "3"))
        assertRefused { SafeUnzip.unzip(zip, File(tmp.root, "out"), 1_000_000, maxEntries = 2) }
    }

    private fun assertRefused(what: String = "", block: () -> Unit) {
        try {
            block()
            fail("Expected the archive to be refused: $what")
        } catch (e: UnsafeArchiveException) {
            assertTrue(true)
        }
    }
}
