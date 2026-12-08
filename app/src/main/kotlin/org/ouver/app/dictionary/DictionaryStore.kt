package org.ouver.app.dictionary

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.ouver.core.audio.WavReader
import org.ouver.core.audio.WavWriter
import org.ouver.core.dictionary.DictionaryRules
import org.ouver.core.predict.SpeakLanguage
import org.ouver.core.speech.AudioSource
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

/** One recording of a taught word, as the screens see it. */
class DictTake(val file: File, val durationMs: Long)

/** A taught word or phrase with its recordings. The text is the user's own: never logged. */
class DictEntry(val id: Long, val text: String, val language: SpeakLanguage, val takes: List<DictTake>, val createdMs: Long) {
    override fun toString(): String = "DictEntry(id=$id, takes=${takes.size})"
}

/** A take of an entry being corrected: one already stored, or one just recorded. */
sealed interface EditTake {
    data class Keep(val file: File) : EditTake
    class New(val samples: ShortArray) : EditTake
}

/** What a save did. Nothing is kept unless it is [Saved]. */
sealed interface SaveResult {
    data class Saved(val id: Long) : SaveResult

    /** The same word in the same language is already taught. */
    data object Duplicate : SaveResult

    /** Empty or too long text, or the wrong number of takes. */
    data object Invalid : SaveResult

    /** The entry was deleted meanwhile. */
    data object Gone : SaveResult

    /** A write failed; the store is as it was before. */
    data object Failed : SaveResult
}

/**
 * The sound dictionary on this phone only: rows in dictionary.db and each entry's recordings as WAV
 * files in its own folder under [root]. A save writes the audio first and keeps it only when the rows
 * commit, so a failed or interrupted save leaves no half entry; whatever such a save left behind is
 * removed at the next start. Deleting an entry deletes its recordings. Writes run one at a time.
 */
class DictionaryStore(
    context: Context,
    private val clock: () -> Long = System::currentTimeMillis,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val fileName: String = DictionaryDatabase.FILE_NAME,
    val root: File = File(context.applicationContext.filesDir, DIR),
    /** Tests plant a failing write here. */
    private val writeWav: (File, ShortArray) -> Unit = ::writeWavFile,
) {
    private val app = context.applicationContext
    private val dbLock = Mutex()
    private val writeLock = Mutex()
    private var db: DictionaryDatabase? = null

    private val _entries = MutableStateFlow<List<DictEntry>>(emptyList())

    /** Every taught word, by text. Empty until [loaded]. */
    val entries: StateFlow<List<DictEntry>> = _entries.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    init {
        scope.launch {
            try {
                writeLock.withLock { cleanUp() }
                val dao = database().dictionary()
                combine(dao.entries(), dao.takes()) { entries, takes ->
                    val byEntry = takes.groupBy { it.entryId }
                    entries.map { e ->
                        val dir = File(root, e.folder)
                        // A take whose file is gone cannot be played or matched; the entry still lists the rest.
                        val kept = byEntry[e.id].orEmpty().map { DictTake(File(dir, it.file), it.durationMs) }.filter { it.file.isFile }
                        DictEntry(e.id, e.text, SpeakLanguage.fromName(e.language), kept, e.createdMs)
                    }
                }.collect {
                    _entries.value = it
                    _loaded.value = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // An unreadable store means no words; captions run without the dictionary.
                _loaded.value = true
            }
        }
    }

    /** Teaches a new word with 3 to 5 takes (trimmed 16 kHz audio). */
    suspend fun add(text: String, language: SpeakLanguage, takes: List<ShortArray>): SaveResult = writeLock.withLock {
        val clean = text.trim()
        if (!DictionaryRules.validText(clean) || !validCount(takes.size) || takes.any { it.isEmpty() }) return SaveResult.Invalid
        withContext(Dispatchers.IO) {
            val dao = try {
                database().dictionary()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                return@withContext SaveResult.Failed
            }
            val folder = UUID.randomUUID().toString()
            val dir = File(root, folder)
            try {
                if (dao.sameText(clean, language.name, except = 0) > 0) return@withContext SaveResult.Duplicate
                val rows = writeTakes(dir, takes)
                val id = dao.add(EntryRow(text = clean, language = language.name, folder = folder, createdMs = clock()), rows) {
                    requireFiles(dir, rows)
                }
                SaveResult.Saved(id)
            } catch (e: CancellationException) {
                dir.deleteRecursively()
                throw e
            } catch (e: Exception) {
                dir.deleteRecursively()
                SaveResult.Failed
            }
        }
    }

    /** Corrects a word: new text or language, and its takes kept, recorded again, added or removed. */
    suspend fun update(id: Long, text: String, language: SpeakLanguage, takes: List<EditTake>): SaveResult = writeLock.withLock {
        val clean = text.trim()
        if (!DictionaryRules.validText(clean) || !validCount(takes.size)) return SaveResult.Invalid
        withContext(Dispatchers.IO) {
            val written = ArrayList<File>()
            try {
                val dao = database().dictionary()
                val entry = dao.entry(id) ?: return@withContext SaveResult.Gone
                if (dao.sameText(clean, language.name, except = id) > 0) return@withContext SaveResult.Duplicate
                val dir = File(root, entry.folder)
                val old = dao.takesOf(id).associateBy { it.file }
                val rows = takes.mapIndexed { i, t ->
                    when (t) {
                        is EditTake.Keep -> {
                            val row = old[t.file.name]
                            if (row == null || t.file.parentFile != dir) return@withContext SaveResult.Invalid
                            row.copy(id = 0, position = i)
                        }
                        is EditTake.New -> {
                            if (t.samples.isEmpty()) return@withContext SaveResult.Invalid
                            val f = newTakeFile(dir, i)
                            written += f
                            writeWav(f, t.samples)
                            TakeRow(entryId = id, position = i, file = f.name, durationMs = DictionaryRules.durationMs(t.samples))
                        }
                    }
                }
                if (!dao.replace(id, clean, language.name, rows) { requireFiles(dir, rows) }) {
                    written.forEach { it.delete() }
                    return@withContext SaveResult.Gone
                }
                // The takes no longer used go now; a delete that fails is retried at the next start.
                val keep = rows.mapTo(HashSet()) { it.file }
                dir.listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
                SaveResult.Saved(id)
            } catch (e: CancellationException) {
                written.forEach { it.delete() }
                throw e
            } catch (e: Exception) {
                written.forEach { it.delete() }
                SaveResult.Failed
            }
        }
    }

    /**
     * Deletes a word and its recordings. The list updates at once, so live matching stops using the
     * word before the database's own change notice arrives.
     */
    suspend fun delete(id: Long): Boolean = writeLock.withLock {
        withContext(Dispatchers.IO) {
            try {
                val dao = database().dictionary()
                val entry = dao.entry(id) ?: return@withContext false
                if (!dao.delete(id)) return@withContext false
                // If the folder cannot be removed now, the next start removes it as an orphan.
                File(root, entry.folder).deleteRecursively()
                _entries.update { list -> list.filter { it.id != id } }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
        }
    }

    /** A stored take's audio, or null when the file is missing or damaged. */
    fun read(take: DictTake): ShortArray? = try {
        FileInputStream(take.file).use { WavReader.readSamples(it, MAX_TAKE_SAMPLES) }
    } catch (e: IOException) {
        null
    }

    /** Recording files on disk, for tests that check none are left behind. */
    fun files(): List<File> = root.walkTopDown().filter { it.isFile }.toList()

    /**
     * Copies the database file and the recordings into the data copy (M11). Saves and deletes wait
     * meanwhile, so the recordings copied are exactly the ones the rows name. False when it failed.
     */
    suspend fun copyTo(dbOut: File, recordingsOut: File): Boolean = try {
        writeLock.withLock {
            org.ouver.app.datacopy.DbSnapshot.copy(database(), dbOut) {
                if (root.isDirectory) root.copyRecursively(recordingsOut, overwrite = true) else recordingsOut.mkdirs()
            }
        }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    suspend fun close() = dbLock.withLock {
        db?.close()
        db = null
    }

    private fun validCount(n: Int) = n in DictionaryRules.MIN_TAKES..DictionaryRules.MAX_TAKES

    private fun writeTakes(dir: File, takes: List<ShortArray>): List<TakeRow> {
        if (!dir.mkdirs() && !dir.isDirectory) throw IOException("cannot make the entry folder")
        return takes.mapIndexed { i, samples ->
            val f = newTakeFile(dir, i)
            writeWav(f, samples)
            TakeRow(entryId = 0, position = i, file = f.name, durationMs = DictionaryRules.durationMs(samples))
        }
    }

    private fun newTakeFile(dir: File, position: Int) = File(dir, "${position + 1}-${UUID.randomUUID().toString().take(8)}.wav")

    private fun requireFiles(dir: File, rows: List<TakeRow>) {
        for (r in rows) if (!File(dir, r.file).isFile) throw IOException("a take file is missing")
    }

    /** Removes folders and files no entry refers to: what an interrupted save or delete left behind. */
    private suspend fun cleanUp() {
        val dao = database().dictionary()
        val entries = dao.allEntries()
        val files = dao.allTakes().groupBy({ it.entryId }, { it.file })
        val folders = entries.associate { it.folder to files[it.id].orEmpty().toHashSet() }
        root.listFiles()?.forEach { dir ->
            val keep = folders[dir.name]
            if (keep == null || !dir.isDirectory) {
                dir.deleteRecursively()
            } else {
                dir.listFiles()?.filter { it.name !in keep }?.forEach { it.deleteRecursively() }
            }
        }
    }

    private suspend fun database(): DictionaryDatabase = dbLock.withLock {
        db?.let { return it }
        Room.databaseBuilder(app, DictionaryDatabase::class.java, fileName)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            // A file of another version is dropped rather than crashing; its recordings go at the next clean-up.
            .fallbackToDestructiveMigration(dropAllTables = true)
            .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
            .addCallback(object : RoomDatabase.Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    db.query("PRAGMA secure_delete = ON").close()
                }
            })
            .build()
            .also {
                it.openHelper.writableDatabase
                db = it
            }
    }

    companion object {
        /** The recordings folder under the app's files; the data copy saves and loads it. */
        const val DIR = "dictionary"

        /** A little more than the longest take, so a stored take is never cut. */
        private const val MAX_TAKE_SAMPLES = ((DictionaryRules.MAX_TAKE_MS + 1_000) * AudioSource.SAMPLE_RATE_HZ / 1_000).toInt()

        /** Writes the WAV and flushes it to the disk before the rows that point to it are kept. */
        fun writeWavFile(file: File, samples: ShortArray) {
            FileOutputStream(file).use { out ->
                WavWriter.write(out, samples)
                out.fd.sync()
            }
        }
    }
}
