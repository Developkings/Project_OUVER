package org.ouver.core.trainer

import org.ouver.core.audio.WavReader
import org.ouver.core.audio.WavWriter
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The recordings of the user's best takes (M09d), one 16 kHz mono WAV per exercise at
 * `<dir>/<language>/<exercise id>.wav`. Which takes exist is recorded in the progress file
 * ([LanguageProgress.best]); a file with no record there, or a record with no file, is dropped by
 * [ProgressStore.load]. A write goes to a temporary file first, so a cut-off write never leaves a
 * half take under the real name.
 */
class BestTakeStore(val dir: File, private val writer: (File, ByteArray) -> Unit = ProgressStore::writeAndSync) {

    fun file(language: TrainerLanguage, id: String): File {
        require(ID.matches(id)) { "bad exercise id" }
        return File(File(dir, language.code), "$id.wav")
    }

    fun exists(language: TrainerLanguage, id: String): Boolean = file(language, id).isFile

    /** Stores [samples] as the best take of [id]; false when the write failed (the old take stays). */
    fun save(language: TrainerLanguage, id: String, samples: ShortArray): Boolean {
        val target = file(language, id)
        val temp = File(target.parentFile, "$id.wav.tmp")
        return try {
            target.parentFile?.mkdirs()
            writer(temp, WavWriter.toBytes(samples))
            try {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (e: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            true
        } catch (e: Exception) {
            temp.delete()
            false
        }
    }

    /** The samples of [id]'s best take, or null when there is none or it cannot be read. */
    fun load(language: TrainerLanguage, id: String): ShortArray? = try {
        file(language, id).takeIf { it.isFile }?.inputStream()?.use { WavReader.readSamples(it) }
    } catch (e: IOException) {
        null
    }

    /** Removes every best take: the progress they belong to was set aside or replaced. */
    fun deleteAll() {
        dir.deleteRecursively()
    }

    /**
     * Keeps only the takes [progress] records and drops the records whose file is gone. Returns the
     * progress to use, which equals [progress] when nothing was missing.
     */
    fun reconcile(progress: TrainerProgress): TrainerProgress {
        // Files with no record, and temporary files left by a cut-off write.
        dir.listFiles()?.forEach { langDir ->
            val lang = TrainerLanguage.of(langDir.name)
            val kept = lang?.let { progress.of(it).best.keys }.orEmpty()
            if (lang == null || !langDir.isDirectory) { langDir.deleteRecursively(); return@forEach }
            langDir.listFiles()?.forEach { f -> if (f.name.removeSuffix(".wav") !in kept || !f.name.endsWith(".wav")) f.delete() }
        }
        var out = progress
        for ((lang, lp) in progress.languages) {
            val present = lp.best.filterKeys { exists(lang, it) }
            if (present.size != lp.best.size) out = out.with(lang, lp.copy(best = present))
        }
        return out
    }

    private companion object {
        val ID = Regex("[a-z0-9_]+")
    }
}
