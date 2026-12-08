package org.ouver.core.model

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.ouver.core.speech.Language
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipException

/**
 * Where a model comes from and what its download must look like. A language model has a [language];
 * the speaker model has none and is named by [folder] alone.
 */
data class ModelSpec(
    val language: Language?,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
    /** The single folder at the top of the archive that holds the model. */
    val rootFolder: String,
    /** The folder under the models root it is installed to: the language tag for language models. */
    val folder: String = requireNotNull(language?.tag) { "A model without a language needs a folder" },
    /** Which of a language's models this is; only English and Dutch have a more accurate one. */
    val variant: ModelVariant = ModelVariant.STANDARD,
    /** Its licence forbids commercial use (CC-BY-NC-SA); the Caption languages page marks it. */
    val nonCommercial: Boolean = false,
)

/** A language's model choice. The standard model keeps the language tag as its folder, as before M12d. */
enum class ModelVariant(val key: String) {
    STANDARD("standard"),
    ACCURATE("accurate");

    fun folder(language: Language): String = if (this == STANDARD) language.tag else "${language.tag}-lgraph"

    companion object {
        fun fromKey(key: String?): ModelVariant? = entries.firstOrNull { it.key == key }
    }
}

/** Opens a download. The app uses HTTPS; tests use files or bytes in memory. */
fun interface Fetcher {
    @Throws(IOException::class)
    fun open(url: String): InputStream
}

/** Why an install failed. The app turns each one into a message for the user. */
enum class InstallError {
    /** The download broke off or could not start. */
    NETWORK,

    /** Not enough free storage for the download and its unpacked files. */
    NO_SPACE,

    /** Writing to storage failed. */
    STORAGE,

    /** The download has a different size than expected. */
    SIZE_MISMATCH,

    /** The download's SHA-256 differs from the expected one. */
    HASH_MISMATCH,

    /** The archive tried to write outside its folder or unpacks too large. */
    UNSAFE_ARCHIVE,

    /** The archive is damaged or does not hold the expected model folder. */
    BAD_ARCHIVE,
}

sealed interface InstallResult {
    data class Installed(val dir: File) : InstallResult
    data class Failed(val error: InstallError) : InstallResult
}

/**
 * Downloads, checks and unpacks speech models into [root] (app-specific storage).
 *
 * Work happens in `root/.staging`; a model folder appears under its language tag only when every
 * check passed, and a marker file written last tells a complete model from a half-moved one.
 * Whatever goes wrong, including cancellation, the staging files are removed.
 */
class ModelInstaller(
    private val root: File,
    private val fetcher: Fetcher,
    private val freeBytes: () -> Long = { root.usableSpace },
) {
    private val staging = File(root, ".staging")

    fun modelDir(language: Language): File = modelDir(language.tag)

    fun isInstalled(language: Language): Boolean = isInstalled(language.tag)

    /** The folder of the model installed under [folder] (see [ModelSpec.folder]). */
    fun modelDir(folder: String): File = File(root, folder)

    fun isInstalled(folder: String): Boolean = File(modelDir(folder), MARKER).isFile

    /** Removes leftovers of an install that was interrupted, for example by the app being closed. */
    fun removeLeftovers() {
        staging.deleteRecursively()
        ModelCatalog.folders.filter { !isInstalled(it) }.forEach { modelDir(it).deleteRecursively() }
    }

    /**
     * Deletes the model installed under [folder]. The marker goes first, so a delete cut off half way
     * leaves a leftover that the next start removes, never a model that looks complete.
     */
    fun remove(folder: String): Boolean {
        val dir = modelDir(folder)
        File(dir, MARKER).delete()
        return dir.deleteRecursively()
    }

    /**
     * Installs [spec]. Blocking: call it from a background dispatcher.
     * [onProgress] receives the fraction downloaded, from 0 to 1.
     */
    suspend fun install(spec: ModelSpec, onProgress: (Float) -> Unit = {}): InstallResult {
        val work = File(staging, spec.folder)
        var installed = false
        try {
            work.deleteRecursively()
            if (!work.mkdirs()) return InstallResult.Failed(InstallError.STORAGE)
            // The zip and its unpacked files exist together for a moment.
            if (freeBytes() < spec.sizeBytes * SPACE_FACTOR) return InstallResult.Failed(InstallError.NO_SPACE)

            val zip = File(work, "model.zip")
            download(spec, zip, onProgress)?.let { return InstallResult.Failed(it) }

            val unpacked = File(work, "unpacked")
            try {
                SafeUnzip.unzip(zip, unpacked, maxTotalBytes = spec.sizeBytes * UNPACK_FACTOR)
            } catch (e: UnsafeArchiveException) {
                return InstallResult.Failed(InstallError.UNSAFE_ARCHIVE)
            } catch (e: ZipException) {
                return InstallResult.Failed(InstallError.BAD_ARCHIVE)
            } catch (e: IOException) {
                return InstallResult.Failed(InstallError.STORAGE)
            }
            currentCoroutineContext().ensureActive()
            zip.delete()

            val model = File(unpacked, spec.rootFolder)
            if (!model.isDirectory) return InstallResult.Failed(InstallError.BAD_ARCHIVE)

            val dest = modelDir(spec.folder)
            dest.deleteRecursively()
            if (!model.renameTo(dest)) return InstallResult.Failed(InstallError.STORAGE)
            try {
                File(dest, MARKER).writeText(spec.sha256)
            } catch (e: IOException) {
                dest.deleteRecursively()
                return InstallResult.Failed(InstallError.STORAGE)
            }
            installed = true
            onProgress(1f)
            return InstallResult.Installed(dest)
        } finally {
            work.deleteRecursively()
            if (!installed && !isInstalled(spec.folder)) modelDir(spec.folder).deleteRecursively()
        }
    }

    /** Downloads into [zip] while hashing. Returns null when size and hash match. */
    private suspend fun download(spec: ModelSpec, zip: File, onProgress: (Float) -> Unit): InstallError? {
        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
        val input = try {
            fetcher.open(spec.url)
        } catch (e: IOException) {
            return InstallError.NETWORK
        }
        input.use { stream ->
            val output = try {
                zip.outputStream()
            } catch (e: IOException) {
                return InstallError.STORAGE
            }
            output.use { out ->
                val buffer = ByteArray(64 * 1024)
                var lastReport = -1
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = try {
                        stream.read(buffer)
                    } catch (e: IOException) {
                        return InstallError.NETWORK
                    }
                    if (n < 0) break
                    count += n
                    // Stop at once if the server sends more than expected.
                    if (count > spec.sizeBytes) return InstallError.SIZE_MISMATCH
                    digest.update(buffer, 0, n)
                    try {
                        out.write(buffer, 0, n)
                    } catch (e: IOException) {
                        return InstallError.STORAGE
                    }
                    val percent = (count * 100 / spec.sizeBytes).toInt()
                    if (percent != lastReport) {
                        lastReport = percent
                        onProgress(count.toFloat() / spec.sizeBytes)
                    }
                }
            }
        }
        if (count != spec.sizeBytes) return InstallError.SIZE_MISMATCH
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        if (!hash.equals(spec.sha256, ignoreCase = true)) return InstallError.HASH_MISMATCH
        return null
    }

    companion object {
        const val MARKER = ".installed"
        const val SPACE_FACTOR = 4L
        const val UNPACK_FACTOR = 4L
    }
}
