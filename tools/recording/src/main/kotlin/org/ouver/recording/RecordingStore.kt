package org.ouver.recording

import org.ouver.core.audio.WavWriter
import org.ouver.core.speech.Language
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The kept takes of the recording test on the phone: [Manifest.FILE] and one WAV per take under [root],
 * laid out exactly as in the export zip. Every write goes to a temporary file first and is then moved
 * into place, so a write cut off by a full disk or a closed app never leaves a damaged take list.
 * Takes are only added or updated, never deleted: the only way out is the user's own export.
 */
class RecordingStore(private val root: File) {

    private var takes: List<Take> = emptyList()

    /** Where an unreadable take list was moved aside by [load], or null. */
    var damagedCopy: File? = null
        private set

    /**
     * Reads the take list. An unreadable one is moved aside, never overwritten, and the store starts
     * empty; [damagedCopy] then names the kept file. Takes whose WAV is missing are dropped from the list.
     */
    @Synchronized
    fun load(): List<Take> {
        val manifest = File(root, Manifest.FILE)
        takes = if (!manifest.isFile) emptyList() else try {
            Manifest.parse(manifest.readText()).filter { File(root, it.file).isFile }
        } catch (e: IOException) {
            val aside = File(root, "manifest-damaged-${System.currentTimeMillis()}.tsv")
            if (!manifest.renameTo(aside)) throw IOException("cannot move the damaged take list aside", e)
            damagedCopy = aside
            emptyList()
        }
        return takes
    }

    @Synchronized
    fun takes(): List<Take> = takes

    /** Takes the speech engine has not run on yet. */
    @Synchronized
    fun pending(): List<Take> = takes.filter { it.heard == null }

    fun file(take: Take) = File(root, take.file)

    /** Bytes of all kept takes, as an estimate of the export size. */
    @Synchronized
    fun sizeBytes(): Long = takes.sumOf { file(it).length() }

    /**
     * Saves [samples] as [take]. A take with the same speaker, session, prompt and number is replaced.
     * On failure nothing changes, and the error is thrown.
     */
    @Synchronized
    fun keep(take: Take, samples: ShortArray) {
        val wav = file(take)
        val dir = wav.parentFile
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot create ${dir.name}")
        writeAtomically(wav) { it.outputStream().use { out -> WavWriter.write(out, samples) } }
        val updated = takes.filter { it.key != take.key } + take
        try {
            saveManifest(updated)
        } catch (e: IOException) {
            // The take list never named this file, so removing it restores the state before the call.
            if (takes.none { it.key == take.key }) wav.delete()
            throw e
        }
        takes = updated
    }

    /** Records what the speech engine heard in the take with [key]. Returns false if there is no such take. */
    @Synchronized
    fun setHeard(key: String, heard: String): Boolean {
        if (takes.none { it.key == key }) return false
        val updated = takes.map { if (it.key == key) it.copy(heard = heard) else it }
        saveManifest(updated)
        takes = updated
        return true
    }

    /**
     * Writes every kept take as one zip in [dir], named [name], and returns it. Earlier exports in [dir]
     * are removed first, so old copies do not pile up. A failed export leaves no file behind.
     */
    fun export(dir: File, name: String): File {
        val snapshot = takes()
        if (snapshot.isEmpty()) throw IOException("no takes to export")
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot create ${dir.name}")
        dir.listFiles { f -> f.name.endsWith(".zip") || f.name.endsWith(".tmp") }?.forEach { it.delete() }
        val out = File(dir, name)
        writeAtomically(out) { tmp -> tmp.outputStream().buffered().use { SessionArchive.write(it, snapshot) { t -> file(t).inputStream() } } }
        return out
    }

    private fun saveManifest(list: List<Take>) {
        writeAtomically(File(root, Manifest.FILE)) { it.writeText(Manifest.write(list)) }
    }

    private fun writeAtomically(target: File, write: (File) -> Unit) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        try {
            write(tmp)
            try {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (e: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: Exception) {
            tmp.delete()
            throw if (e is IOException) e else IOException(e.message, e)
        }
    }
}

/** Which prompt and take come next in a session. */
object SessionProgress {
    const val TAKES_PER_PROMPT = 5

    /** The prompt (index from 1) and take number to record next, or null when the session is complete. */
    data class Position(val index: Int, val take: Int)

    /** [takes] of one speaker and session; prompts are recorded in list order, five takes each. */
    fun next(prompts: List<Prompt>, takes: List<Take>): Position? {
        for (i in prompts.indices) {
            val done = takes.count { it.index == i + 1 }
            if (done < TAKES_PER_PROMPT) return Position(i + 1, done + 1)
        }
        return null
    }

    /** Kept takes of the prompt at [index], at most [TAKES_PER_PROMPT]. */
    fun taken(takes: List<Take>, index: Int): Int = minOf(TAKES_PER_PROMPT, takes.count { it.index == index })
}

/** The speaker, session and language being recorded. A session has one language. */
data class SessionChoice(val speaker: Int, val session: Int, val language: Language) {

    fun takesOf(all: List<Take>) = all.filter { it.speaker == speaker && it.session == session }

    /** Switches to [language]; a session that already holds takes in another language makes way for a new one. */
    fun withLanguage(all: List<Take>, language: Language): SessionChoice {
        if (language == this.language) return this
        val mine = takesOf(all)
        return if (mine.isEmpty()) copy(language = language) else SessionChoice(speaker, nextSession(all, speaker), language)
    }

    /** [session] of the current speaker, in the language its takes were recorded in. */
    fun withSession(all: List<Take>, session: Int): SessionChoice {
        val lang = all.firstOrNull { it.speaker == speaker && it.session == session }?.language ?: language
        return copy(session = session, language = lang)
    }

    /** [speaker]'s latest session, or session 1 for a speaker with no takes. */
    fun withSpeaker(all: List<Take>, speaker: Int): SessionChoice {
        val last = all.lastOrNull { it.speaker == speaker } ?: return SessionChoice(speaker, 1, language)
        return SessionChoice(speaker, last.session, last.language)
    }

    companion object {
        /** Where the last kept take was, so reopening the tool carries on there. */
        fun resume(all: List<Take>, fallback: Language): SessionChoice =
            all.lastOrNull()?.let { SessionChoice(it.speaker, it.session, it.language) } ?: SessionChoice(1, 1, fallback)

        fun speakers(all: List<Take>): List<Int> = all.map { it.speaker }.distinct().sorted()

        fun nextSpeaker(all: List<Take>): Int = minOf(Take.MAX_SPEAKER, (all.maxOfOrNull { it.speaker } ?: 0) + 1)

        fun sessions(all: List<Take>, speaker: Int): List<Int> = all.filter { it.speaker == speaker }.map { it.session }.distinct().sorted()

        fun nextSession(all: List<Take>, speaker: Int): Int =
            minOf(Take.MAX_SESSION, (all.filter { it.speaker == speaker }.maxOfOrNull { it.session } ?: 0) + 1)
    }
}
