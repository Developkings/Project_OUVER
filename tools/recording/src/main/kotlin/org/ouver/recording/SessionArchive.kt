package org.ouver.recording

import org.ouver.core.audio.WavReader
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * The export zip of the recording test: `manifest.tsv` and one WAV per take at [Take.file].
 * Several speakers and sessions can share one zip.
 */
object SessionArchive {
    const val MAX_MANIFEST_BYTES = 2L * 1024 * 1024
    const val MAX_TAKE_BYTES = 4L * 1024 * 1024

    /** Writes [takes] and their audio, read from [open], as one zip to [out]. [out] is left open. */
    fun write(out: OutputStream, takes: List<Take>, open: (Take) -> InputStream) {
        val zip = ZipOutputStream(out)
        zip.putNextEntry(ZipEntry(Manifest.FILE))
        zip.write(Manifest.write(takes).toByteArray(Charsets.UTF_8))
        zip.closeEntry()
        for (t in takes) {
            zip.putNextEntry(ZipEntry(t.file))
            open(t).use { it.copyTo(zip) }
            zip.closeEntry()
        }
        zip.finish()
    }

    /** An opened export zip. Close it when done. */
    class Archive internal constructor(private val zip: ZipFile, val takes: List<Take>) : AutoCloseable {
        /** The take's samples; throws [RecordingFormatException] or a WAV error when its file is damaged. */
        fun samples(take: Take): ShortArray {
            val entry = zip.getEntry(take.file) ?: throw RecordingFormatException("Missing ${take.file}")
            if (entry.size > MAX_TAKE_BYTES) throw RecordingFormatException("${take.file} is too large")
            return zip.getInputStream(entry).use { WavReader.readSamples(it.buffered()) }
        }

        override fun close() = zip.close()
    }

    /**
     * Opens an export zip and checks its manifest. Entries are looked up only by the names the manifest
     * builds from numbers, so no name inside the zip is ever used as a path.
     */
    fun read(file: File): Archive {
        val zip = try {
            ZipFile(file)
        } catch (e: java.util.zip.ZipException) {
            throw RecordingFormatException("Not a zip file: ${file.name}")
        }
        try {
            val entry = zip.getEntry(Manifest.FILE) ?: throw RecordingFormatException("No ${Manifest.FILE} in ${file.name}")
            if (entry.size > MAX_MANIFEST_BYTES) throw RecordingFormatException("${Manifest.FILE} is too large")
            val text = zip.getInputStream(entry).use { String(it.readNBytes(MAX_MANIFEST_BYTES.toInt() + 1), Charsets.UTF_8) }
            val takes = Manifest.parse(text)
            takes.firstOrNull { zip.getEntry(it.file) == null }?.let { throw RecordingFormatException("Missing ${it.file}") }
            return Archive(zip, takes)
        } catch (e: Exception) {
            zip.close()
            throw e
        }
    }
}
