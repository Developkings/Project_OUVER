package org.ouver.core.datacopy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.ouver.core.datacopy.DataCopyFormat.Refusal
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DataCopyFormatTest {
    @get:Rule val tmp = TemporaryFolder()

    /** A small copy: two databases' worth of bytes, a setting and a recording. */
    private fun source(): File {
        val root = tmp.newFolder("source")
        File(root, "db").mkdirs()
        File(root, "db/history.db").writeBytes(ByteArray(5000) { (it % 251).toByte() })
        File(root, "prefs").mkdirs()
        File(root, "prefs/features.json").writeText("""{"smartband":{"t":"b","v":true}}""")
        File(root, "dictionary/abc").mkdirs()
        File(root, "dictionary/abc/1-x.wav").writeBytes(ByteArray(300) { 7 })
        return root
    }

    private fun manifest(root: File, appId: String = DataCopyFormat.APP_ID, schema: Int = DataCopyFormat.SCHEMA) =
        DataCopyFormat.Manifest(appId, schema, 1_765_000_000_000, "0.1.0", mapOf("history" to 2), mapOf("dictionary" to 1), DataCopyFormat.sums(root))

    private fun bytes(m: DataCopyFormat.Manifest, root: File): ByteArray =
        ByteArrayOutputStream().also { DataCopyFormat.write(it, m, root) }.toByteArray()

    private fun refusal(data: ByteArray): Refusal? = try {
        DataCopyFormat.read(ByteArrayInputStream(data), tmp.newFolder())
        null
    } catch (e: DataCopyFormat.Refused) {
        e.reason
    }

    @Test
    fun aCopyReadsBackWithEveryFileTheSame() {
        val root = source()
        val m = manifest(root)
        val out = tmp.newFolder("out")
        val read = DataCopyFormat.read(ByteArrayInputStream(bytes(m, root)), out)
        assertEquals(m, read)
        for (path in m.files.keys) assertTrue(path, File(root, path).readBytes().contentEquals(File(out, path).readBytes()))
    }

    @Test
    fun aSchemaOneCopyMigratesToTheCurrentSchemaWithItsFilesKept() {
        // Schema 1 (M11) had no best takes; reading it gives the current schema and every file as it was.
        val root = source()
        val m = manifest(root, schema = 1)
        val out = tmp.newFolder("out1")
        val read = DataCopyFormat.read(ByteArrayInputStream(bytes(m, root)), out)
        assertEquals(DataCopyFormat.SCHEMA, read.schema)
        assertEquals(2, DataCopyFormat.SCHEMA)
        assertEquals(m.files, read.files)
        assertFalse(File(out, "trainer/best").exists())
    }

    @Test
    fun aCopyWithBestTakesReadsBack() {
        val root = source()
        File(root, "trainer/best/en").mkdirs()
        File(root, "trainer/best/en/da.wav").writeBytes(ByteArray(400) { 3 })
        val m = manifest(root)
        val out = tmp.newFolder("out2")
        DataCopyFormat.read(ByteArrayInputStream(bytes(m, root)), out)
        assertTrue(File(root, "trainer/best/en/da.wav").readBytes().contentEquals(File(out, "trainer/best/en/da.wav").readBytes()))
    }

    @Test
    fun anotherAppsFileIsRefusedBeforeItsContentsAreRead() {
        val root = source()
        assertEquals(Refusal.OTHER_APP, refusal(bytes(manifest(root, appId = "com.example.other"), root)))
    }

    @Test
    fun aNewerSchemaIsRefused() {
        val root = source()
        assertEquals(Refusal.NEWER, refusal(bytes(manifest(root, schema = DataCopyFormat.SCHEMA + 1), root)))
    }

    @Test
    fun aCutOffFileIsRefusedAsDamaged() {
        val root = source()
        val whole = bytes(manifest(root), root)
        // Cut inside the manifest and inside the entries. A cut in the zip's closing directory loses no
        // entry: every one is still read whole and matches its sum, so such a file is rightly accepted.
        val dataEnd = whole.size - 22 - 4 * 46 - DataCopyFormat.MANIFEST.length - "db/history.db".length - "prefs/features.json".length - "dictionary/abc/1-x.wav".length
        for (len in listOf(10, 60, whole.size / 3, whole.size / 2, dataEnd - 30)) {
            val r = refusal(whole.copyOf(len))
            assertTrue("cut at $len gave $r", r == Refusal.DAMAGED || r == Refusal.NOT_A_COPY)
        }
    }

    @Test
    fun aChangedByteIsRefusedAsDamaged() {
        val root = source()
        val m = manifest(root)
        // One byte of a stored recording differs from its listed sum.
        val data = bytes(m, root)
        val flipped = rezip(data) { name, b -> if (name == "dictionary/abc/1-x.wav") b.copyOf().also { it[10] = 9 } else b }
        assertEquals(Refusal.DAMAGED, refusal(flipped))
        // The recording changes after its sum was taken: writing refuses to save it as whole.
        File(root, "dictionary/abc/1-x.wav").writeBytes(ByteArray(300) { 8 })
        try {
            bytes(m, root)
            fail("a file that changed was saved")
        } catch (e: java.io.IOException) {
            assertTrue(e.message!!.contains("changed"))
        }
    }

    @Test
    fun entriesTheManifestDoesNotListOrLacksAreRefused() {
        val root = source()
        val data = bytes(manifest(root), root)
        assertEquals(Refusal.DAMAGED, refusal(rezip(data, extra = "db/extra.db" to byteArrayOf(1))))
        assertEquals(Refusal.DAMAGED, refusal(rezip(data) { name, b -> if (name == "prefs/features.json") null else b }))
    }

    @Test
    fun notAZipOrNoManifestIsNotACopy() {
        assertEquals(Refusal.NOT_A_COPY, refusal("hello, not a zip".toByteArray()))
        assertEquals(Refusal.NOT_A_COPY, refusal(ByteArray(0)))
        val root = source()
        val data = bytes(manifest(root), root)
        assertEquals(Refusal.NOT_A_COPY, refusal(rezip(data) { name, b -> if (name == DataCopyFormat.MANIFEST) null else b }))
    }

    @Test
    fun unsafePathsAreRefused() {
        for (p in listOf("../x", "db/../../x", "/db/x", "db\\x", "models/en/x", "db/", "db//x", "other/x", "db/./x")) {
            assertFalse(p, DataCopyFormat.safePath(p))
        }
        assertTrue(DataCopyFormat.safePath("dictionary/0b1c/1-ab.wav"))
        val text = "ouver-data-copy\napp=${DataCopyFormat.APP_ID}\nschema=1\ncreated=1\nfile=1 ${"0".repeat(64)} ../evil\n"
        try {
            DataCopyFormat.decode(text)
            fail("unsafe path accepted")
        } catch (e: DataCopyFormat.Refused) {
            assertEquals(Refusal.DAMAGED, e.reason)
        }
    }

    @Test
    fun aSchemaBelowTheFirstIsDamaged() {
        val m = manifest(source(), schema = 0)
        try {
            DataCopyFormat.check(m)
            fail("schema 0 accepted")
        } catch (e: DataCopyFormat.Refused) {
            assertEquals(Refusal.DAMAGED, e.reason)
        }
    }

    @Test
    fun safetyCopiesKeepTheNewestThree() {
        val names = listOf(
            SafetyCopies.name(1_000_000_000_001, SafetyCopies.Reason.LOAD),
            SafetyCopies.name(1_000_000_000_004, SafetyCopies.Reason.RESTORE),
            SafetyCopies.name(1_000_000_000_002, SafetyCopies.Reason.LOAD),
            SafetyCopies.name(1_000_000_000_003, SafetyCopies.Reason.LOAD),
            "notes.txt",
        )
        assertEquals(listOf(1_000_000_000_004L, 1_000_000_000_003, 1_000_000_000_002, 1_000_000_000_001), SafetyCopies.list(names).map { it.createdMs })
        assertEquals(SafetyCopies.Reason.RESTORE, SafetyCopies.list(names).first().reason)
        assertEquals(listOf(SafetyCopies.name(1_000_000_000_001, SafetyCopies.Reason.LOAD)), SafetyCopies.surplus(names))
    }

    /** Copies a zip entry by entry, letting [change] replace or drop (null) an entry, and adding [extra]. */
    private fun rezip(data: ByteArray, extra: Pair<String, ByteArray>? = null, change: (String, ByteArray) -> ByteArray? = { _, b -> b }): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            java.util.zip.ZipInputStream(ByteArrayInputStream(data)).use { input ->
                while (true) {
                    val e = input.nextEntry ?: break
                    val b = change(e.name, input.readBytes()) ?: continue
                    z.putNextEntry(ZipEntry(e.name)); z.write(b); z.closeEntry()
                }
            }
            if (extra != null) {
                z.putNextEntry(ZipEntry(extra.first)); z.write(extra.second); z.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
