package org.ouver.core.model

import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/** An archive entry would land outside the target folder, or the archive is too large to unpack. */
class UnsafeArchiveException(message: String) : IOException(message)

/**
 * Unpacks a zip file without trusting it.
 *
 * Every entry is checked before anything is written: a name that is absolute, holds a `..` part or a
 * backslash, or resolves outside the target folder refuses the whole archive. Sizes are counted while
 * unpacking, not taken from the headers, so a zip bomb stops at [maxTotalBytes].
 */
object SafeUnzip {

    fun unzip(zip: File, target: File, maxTotalBytes: Long, maxEntries: Int = 10_000) {
        require(maxTotalBytes > 0 && maxEntries > 0) { "limits must be positive" }
        val root = target.canonicalFile
        if (!root.isDirectory && !root.mkdirs()) throw IOException("Cannot create the target folder")
        ZipFile(zip).use { archive ->
            val entries = archive.entries().toList()
            if (entries.size > maxEntries) throw UnsafeArchiveException("Too many entries")
            // Check all names first, so a bad entry late in the archive leaves nothing written.
            val destinations = entries.map { it to resolveInside(root, it.name) }
            var total = 0L
            val buffer = ByteArray(64 * 1024)
            for ((entry, dest) in destinations) {
                if (entry.isDirectory) {
                    if (!dest.isDirectory && !dest.mkdirs()) throw IOException("Cannot create a folder")
                    continue
                }
                dest.parentFile?.let { if (!it.isDirectory && !it.mkdirs()) throw IOException("Cannot create a folder") }
                archive.getInputStream(entry).use { input ->
                    dest.outputStream().use { output ->
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            if (total > maxTotalBytes) throw UnsafeArchiveException("Archive unpacks too large")
                            output.write(buffer, 0, n)
                        }
                    }
                }
            }
        }
    }

    /** The file an entry named [name] would create under [root], or an exception if it escapes. */
    fun resolveInside(root: File, name: String): File {
        if (name.isEmpty() || name.contains('\\') || name.contains('\u0000')) {
            throw UnsafeArchiveException("Entry name not allowed")
        }
        if (name.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(name)) {
            throw UnsafeArchiveException("Absolute entry path")
        }
        if (name.split('/').any { it == ".." }) throw UnsafeArchiveException("Entry path leaves the folder")
        val rootPath = root.canonicalPath
        val dest = File(root, name).canonicalFile
        if (dest.path != rootPath && !dest.path.startsWith(rootPath + File.separator)) {
            throw UnsafeArchiveException("Entry path leaves the folder")
        }
        return dest
    }
}
