package org.ouver.core.model

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.ouver.core.speech.Language
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CancellationException

class ModelInstallerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val goodZip = ZipFixtures.zip(
        "vosk-model-test/" to "",
        "vosk-model-test/conf/model.conf" to "--sample-frequency=16000",
        "vosk-model-test/am/final.mdl" to "model bytes",
    )

    private fun spec(bytes: ByteArray, sha: String = ZipFixtures.sha256(bytes), size: Long = bytes.size.toLong()) =
        ModelSpec(Language.ENGLISH, "https://example.invalid/model.zip", size, sha, "vosk-model-test")

    private fun installer(bytes: ByteArray, free: Long = Long.MAX_VALUE) =
        ModelInstaller(tmp.root, { ByteArrayInputStream(bytes) }, { free })

    /** Nothing but installed models may stay behind: no staging files, no half folders. */
    private fun assertNoLeftovers(installer: ModelInstaller) {
        assertFalse(File(tmp.root, ".staging/en-us").exists())
        assertFalse(installer.modelDir(Language.ENGLISH).exists())
        assertFalse(installer.isInstalled(Language.ENGLISH))
    }

    @Test
    fun installsVerifiedModel() = runBlocking {
        val installer = installer(goodZip)
        val progress = mutableListOf<Float>()
        val result = installer.install(spec(goodZip)) { progress += it }
        assertTrue(result is InstallResult.Installed)
        assertTrue(installer.isInstalled(Language.ENGLISH))
        assertEquals("model bytes", File(installer.modelDir(Language.ENGLISH), "am/final.mdl").readText())
        assertFalse(File(tmp.root, ".staging/en-us").exists())
        assertEquals(1f, progress.last())
    }

    @Test
    fun wrongHashIsRefusedAndRemoved() = runBlocking {
        val installer = installer(goodZip)
        val result = installer.install(spec(goodZip, sha = "0".repeat(64)))
        assertEquals(InstallResult.Failed(InstallError.HASH_MISMATCH), result)
        assertNoLeftovers(installer)
    }

    @Test
    fun wrongSizeIsRefusedAndRemoved() = runBlocking {
        val shorter = installer(goodZip)
        assertEquals(
            InstallResult.Failed(InstallError.SIZE_MISMATCH),
            shorter.install(spec(goodZip, size = goodZip.size + 10L)),
        )
        assertNoLeftovers(shorter)
        assertEquals(
            InstallResult.Failed(InstallError.SIZE_MISMATCH),
            shorter.install(spec(goodZip, size = goodZip.size - 10L)),
        )
        assertNoLeftovers(shorter)
    }

    @Test
    fun zipWithParentPathIsRefusedAndRemoved() = runBlocking {
        val evil = ZipFixtures.zip("vosk-model-test/a.txt" to "x", "../../evil.txt" to "bad")
        val installer = installer(evil)
        assertEquals(InstallResult.Failed(InstallError.UNSAFE_ARCHIVE), installer.install(spec(evil)))
        assertNoLeftovers(installer)
        assertFalse(File(tmp.root, "evil.txt").exists())
        assertFalse(File(tmp.root.parentFile, "evil.txt").exists())
    }

    @Test
    fun archiveWithoutModelFolderIsRefused() = runBlocking {
        val other = ZipFixtures.zip("something-else/a.txt" to "x")
        val installer = installer(other)
        assertEquals(InstallResult.Failed(InstallError.BAD_ARCHIVE), installer.install(spec(other)))
        assertNoLeftovers(installer)
    }

    @Test
    fun damagedArchiveIsRefused() = runBlocking {
        val junk = "this is not a zip file".toByteArray()
        val installer = installer(junk)
        assertEquals(InstallResult.Failed(InstallError.BAD_ARCHIVE), installer.install(spec(junk)))
        assertNoLeftovers(installer)
    }

    @Test
    fun brokenDownloadIsReportedAndRemoved() = runBlocking {
        val breaking = object : InputStream() {
            var sent = 0
            override fun read(): Int {
                if (sent++ > 100) throw IOException("connection reset")
                return 1
            }
        }
        val installer = ModelInstaller(tmp.root, { breaking }, { Long.MAX_VALUE })
        assertEquals(InstallResult.Failed(InstallError.NETWORK), installer.install(spec(goodZip)))
        assertNoLeftovers(installer)
    }

    @Test
    fun unreachableServerIsReported() = runBlocking {
        val installer = ModelInstaller(tmp.root, { throw IOException("no route") }, { Long.MAX_VALUE })
        assertEquals(InstallResult.Failed(InstallError.NETWORK), installer.install(spec(goodZip)))
        assertNoLeftovers(installer)
    }

    @Test
    fun notEnoughSpaceIsRefusedBeforeDownloading() = runBlocking {
        var opened = false
        val installer = ModelInstaller(tmp.root, { opened = true; ByteArrayInputStream(goodZip) }, { 10L })
        assertEquals(InstallResult.Failed(InstallError.NO_SPACE), installer.install(spec(goodZip)))
        assertFalse(opened)
        assertNoLeftovers(installer)
    }

    @Test
    fun failedUpdateKeepsTheInstalledModel() = runBlocking {
        val installer = installer(goodZip)
        installer.install(spec(goodZip))
        val result = installer.install(spec(goodZip, sha = "f".repeat(64)))
        assertEquals(InstallResult.Failed(InstallError.HASH_MISMATCH), result)
        assertTrue(installer.isInstalled(Language.ENGLISH))
    }

    @Test
    fun deleteThenInstallAgain() = runBlocking {
        val installer = installer(goodZip)
        installer.install(spec(goodZip))
        installer.modelDir(Language.ENGLISH).deleteRecursively()
        assertFalse(installer.isInstalled(Language.ENGLISH))
        assertTrue(installer.install(spec(goodZip)) is InstallResult.Installed)
        assertTrue(installer.isInstalled(Language.ENGLISH))
    }

    @Test
    fun cancelledDownloadLeavesNothing() = runBlocking {
        val reading = CompletableDeferred<Unit>()
        val endless = object : InputStream() {
            override fun read(): Int = 0
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                reading.complete(Unit)
                Thread.sleep(1)
                return 1
            }
        }
        val installer = ModelInstaller(tmp.root, { endless }, { Long.MAX_VALUE })
        val job = async(Dispatchers.IO) { installer.install(spec(goodZip, size = 1_000_000_000L)) }
        reading.await()
        job.cancel()
        try {
            job.await()
        } catch (e: CancellationException) {
            // expected
        }
        assertNoLeftovers(installer)
    }

    @Test
    fun leftoversOfAnInterruptedInstallAreRemoved() {
        val installer = installer(goodZip)
        File(tmp.root, ".staging/en-us").mkdirs()
        File(installer.modelDir(Language.FRENCH), "half.bin").apply { parentFile.mkdirs(); writeText("x") }
        installer.removeLeftovers()
        assertFalse(File(tmp.root, ".staging").exists())
        assertFalse(installer.modelDir(Language.FRENCH).exists())
    }

    // The speaker model (M04c) installs through the same checks, into its own folder.
    private val speakerZip = ZipFixtures.zip("vosk-model-spk-test/" to "", "vosk-model-spk-test/final.ext.raw" to "spk bytes")

    private fun speakerSpec(bytes: ByteArray, sha: String = ZipFixtures.sha256(bytes)) =
        ModelSpec(null, "https://example.invalid/spk.zip", bytes.size.toLong(), sha, "vosk-model-spk-test", folder = "speaker")

    @Test
    fun speakerModelInstallsBesideTheLanguageModels() = runBlocking {
        val installer = installer(speakerZip)
        assertTrue(installer.install(speakerSpec(speakerZip)) is InstallResult.Installed)
        assertTrue(installer.isInstalled("speaker"))
        assertEquals("spk bytes", File(installer.modelDir("speaker"), "final.ext.raw").readText())
        assertFalse(installer.isInstalled(Language.ENGLISH))
    }

    @Test
    fun speakerModelWithWrongHashIsRefusedAndRemoved() = runBlocking {
        val installer = installer(speakerZip)
        assertEquals(InstallResult.Failed(InstallError.HASH_MISMATCH), installer.install(speakerSpec(speakerZip, sha = "0".repeat(64))))
        assertFalse(installer.modelDir("speaker").exists())
        assertFalse(File(tmp.root, ".staging/speaker").exists())
    }

    @Test
    fun damagedSpeakerModelIsRefusedAndRemoved() = runBlocking {
        val junk = "not a zip".toByteArray()
        val installer = installer(junk)
        assertEquals(InstallResult.Failed(InstallError.BAD_ARCHIVE), installer.install(speakerSpec(junk)))
        assertFalse(installer.modelDir("speaker").exists())
        assertFalse(File(tmp.root, ".staging/speaker").exists())
    }

    @Test
    fun halfInstalledSpeakerModelIsRemovedAsLeftover() {
        val installer = installer(speakerZip)
        File(installer.modelDir("speaker"), "half.bin").apply { parentFile.mkdirs(); writeText("x") }
        installer.removeLeftovers()
        assertFalse(installer.modelDir("speaker").exists())
    }

    @Test
    fun theRealSpeakerModelIsPinnedBySizeAndHash() {
        val spk = ModelCatalog.speaker
        assertEquals("speaker", spk.folder)
        assertEquals(64, spk.sha256.length)
        assertTrue(spk.url.startsWith("https://alphacephei.com/vosk/models/"))
        assertTrue(spk.sizeBytes in 10_000_000L..20_000_000L)
        assertTrue("speaker" in ModelCatalog.folders)
    }
}
