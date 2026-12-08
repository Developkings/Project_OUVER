package org.ouver.app.datacopy

import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.ouver.app.AppGraph
import org.ouver.app.dictionary.DictionaryDatabase
import org.ouver.app.dictionary.DictionarySettings
import org.ouver.app.dictionary.DictionaryStore
import org.ouver.app.history.HistoryDatabase
import org.ouver.app.service.CaptionService
import org.ouver.app.settings.FeatureSettings
import org.ouver.app.speak.SpeakSettings
import org.ouver.app.speak.WordsDatabase
import org.ouver.app.trainer.TrainerSettings
import org.ouver.app.voice.VoiceDatabase
import org.ouver.core.audio.WavReader
import org.ouver.core.datacopy.DataCopyFormat
import org.ouver.core.datacopy.DataCopyFormat.Refusal
import org.ouver.core.datacopy.SafetyCopies
import org.ouver.core.trainer.ProgressCodec
import org.ouver.core.trainer.ProgressStore
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** What a copy holds, as the screen shows it before saving and before loading. */
data class CopyCounts(
    val dictionary: Int,
    val trainer: Int,
    val words: Int,
    val voices: Int,
    val history: Int,
)

/**
 * Saving and loading the one data copy file (M11), and the safety copies made before every load.
 *
 * A copy holds the four databases (caption history, voices, learned words, dictionary), the
 * dictionary recordings, the trainer progress and the app's settings. Downloaded language models and
 * the list of paired devices stay out: models are downloaded again, and a pairing belongs to the phone.
 *
 * Loading is all or nothing. The file is first read into a staging folder and every part is checked
 * there: an older database is migrated by Room, an older progress file by its codec, and a newer or
 * damaged one refuses the whole file. Only after the user confirms is a safety copy saved; then a
 * journal is written and each live file is moved aside before the staged one takes its place. Any
 * failure moves the old files back. If the app is closed mid-way, [recover] finishes the job at the
 * next start by moving the old files back, so the data is always either all old or all new.
 */
class DataCopy(
    context: Context,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val app = context.applicationContext
    private val root = File(app.filesDir, DIR)
    private val staging = File(root, "staging")
    private val rollback = File(root, "rollback")
    private val journal = File(root, "load.journal")
    val safetyDir = File(root, "safety")

    /**
     * Test hook: called before each step of a swap with the step's number. A test throws here to plant
     * a failure (an [Exception] is rolled back at once) or a closed app (an [Error] skips the rollback,
     * as a killed process would, and leaves the journal for [recover]).
     */
    internal var beforeStep: (Int) -> Unit = {}

    /** One database part: its file, its Room class and version, the migrations to bring older files up. */
    private class DbPart(
        val key: String,
        val fileName: String,
        val type: Class<out RoomDatabase>,
        val version: Int,
        val migrations: Array<Migration>,
        val countSql: String,
    )

    private val dbParts = listOf(
        DbPart("history", HistoryDatabase.FILE_NAME, HistoryDatabase::class.java, HistoryDatabase.VERSION, arrayOf(HistoryDatabase.MIGRATION_1_2), "SELECT COUNT(*) FROM captions"),
        DbPart("voices", VoiceDatabase.FILE_NAME, VoiceDatabase::class.java, VoiceDatabase.VERSION, emptyArray(), "SELECT COUNT(*) FROM profiles"),
        DbPart("words", WordsDatabase.FILE_NAME, WordsDatabase::class.java, WordsDatabase.VERSION, emptyArray(), "SELECT COUNT(*) FROM learned"),
        DbPart("dictionary", DictionaryDatabase.FILE_NAME, DictionaryDatabase::class.java, DictionaryDatabase.VERSION, emptyArray(), "SELECT COUNT(*) FROM entries"),
    )

    // Fixed paths, not the stores' own: recover() runs before any store may be made.
    private val liveRecordings get() = File(app.filesDir, DictionaryStore.DIR)
    private val liveProgress get() = File(File(app.filesDir, TRAINER_DIR), ProgressStore.FILE_NAME)
    /** The trainer's best takes (M09d, copy schema 2), next to the progress that records them. */
    private val liveBest get() = File(File(app.filesDir, TRAINER_DIR), ProgressStore.BEST_DIR)

    /** Loads and saves run one at a time. */
    private val lock = Mutex()

    sealed interface Saved {
        data class Ok(val counts: CopyCounts) : Saved
        /** A part could not be read, or the file could not be written (storage full, picker revoked). */
        data class Failed(val reason: String) : Saved
    }

    sealed interface Inspected {
        /** The file is whole and can be loaded; nothing on the phone has changed yet. */
        data class Ready(val createdMs: Long, val appVersion: String, val schema: Int, val counts: CopyCounts) : Inspected
        data class Refused(val reason: Refusal) : Inspected
    }

    enum class LoadFailure { NOT_READY, NO_SPACE, SAFETY_COPY_FAILED, WRITE_FAILED }

    sealed interface Loaded {
        data object Ok : Loaded
        /** Nothing changed: the data on the phone is as it was before. */
        data class Failed(val reason: LoadFailure) : Loaded
    }

    // ---- Saving ----

    /** Writes a copy of everything to [out]. [out] is not closed here. */
    suspend fun save(out: OutputStream): Saved = lock.withLock { withContext(Dispatchers.IO) { saveLocked(out) } }

    private suspend fun saveLocked(out: OutputStream): Saved {
        val work = File(root, "export-${clock()}")
        work.deleteRecursively()
        return try {
            gather(work)
            val counts = counts(work)
            val manifest = DataCopyFormat.Manifest(
                appId = DataCopyFormat.APP_ID,
                schema = DataCopyFormat.SCHEMA,
                createdMs = clock(),
                appVersion = appVersion(),
                parts = dbParts.associate { it.key to it.version } + (PART_TRAINER to ProgressCodec.SCHEMA),
                counts = counts.asMap(),
                files = DataCopyFormat.sums(work),
            )
            DataCopyFormat.write(out, manifest, work)
            Saved.Ok(counts)
        } catch (e: IOException) {
            Saved.Failed(e.message ?: "write failed")
        } catch (e: IllegalStateException) {
            Saved.Failed(e.message ?: "read failed")
        } finally {
            work.deleteRecursively()
        }
    }

    /** Copies every live part into [work] in the copy's layout, each database as one plain file. */
    private suspend fun gather(work: File) {
        val db = File(work, "db")
        db.mkdirs()
        check(AppGraph.history(app).copyFileTo(File(db, HistoryDatabase.FILE_NAME))) { "history unreadable" }
        check(AppGraph.voices(app).copyFileTo(File(db, VoiceDatabase.FILE_NAME))) { "voices unreadable" }
        check(AppGraph.words(app).copyFileTo(File(db, WordsDatabase.FILE_NAME))) { "learned words unreadable" }
        check(AppGraph.dictionary(app).copyTo(File(db, DictionaryDatabase.FILE_NAME), File(work, "dictionary"))) { "dictionary unreadable" }
        for (part in dbParts) fold(File(db, part.fileName))
        val progress = liveProgress
        if (progress.isFile) progress.copyTo(File(work, "trainer/${ProgressStore.FILE_NAME}"))
        // Only finished takes: a temporary file of a write in progress is never part of a copy.
        liveBest.listFiles()?.filter { it.isDirectory }?.forEach { lang ->
            lang.listFiles()?.filter { BEST_FILE.matches("${lang.name}/${it.name}") }?.forEach { take ->
                take.copyTo(File(work, "trainer/${ProgressStore.BEST_DIR}/${lang.name}/${take.name}"))
            }
        }
        val prefs = File(work, "prefs")
        prefs.mkdirs()
        for (name in PREFS) File(prefs, "$name.json").writeText(PrefsCodec.encode(app.getSharedPreferences(name, Context.MODE_PRIVATE).all))
    }

    // ---- Loading ----

    /**
     * Reads [input] into the staging folder and checks every part. Nothing outside the staging folder
     * changes, whatever the file holds; a refused file leaves no staging behind.
     */
    suspend fun inspect(input: () -> InputStream): Inspected = lock.withLock {
        withContext(Dispatchers.IO) {
            staging.deleteRecursively()
            try {
                staging.mkdirs()
                val manifest = input().use { DataCopyFormat.read(it, staging) }
                prepare(manifest)
                Inspected.Ready(manifest.createdMs, manifest.appVersion, manifest.schema, counts(staging))
            } catch (e: DataCopyFormat.Refused) {
                staging.deleteRecursively()
                Inspected.Refused(e.reason)
            } catch (e: IOException) {
                // The picked file could not be read at all (gone, or access withdrawn).
                staging.deleteRecursively()
                Inspected.Refused(Refusal.NOT_A_COPY)
            }
        }
    }

    /** Drops a checked file the user chose not to load. */
    suspend fun discard() = lock.withLock { withContext(Dispatchers.IO) { staging.deleteRecursively() } }

    /**
     * Brings each staged part to the form this build uses, or refuses the file: databases are checked,
     * migrated and folded into one file each; the trainer progress is decoded and migrated; settings
     * must parse. Every database and settings file must be there.
     */
    private fun prepare(manifest: DataCopyFormat.Manifest) {
        for (part in dbParts) {
            val f = File(staging, "db/${part.fileName}")
            if (!f.isFile) throw DataCopyFormat.Refused(Refusal.DAMAGED, "missing ${part.key}")
            if ((manifest.parts[part.key] ?: 0) > part.version) throw DataCopyFormat.Refused(Refusal.NEWER, part.key)
            prepareDb(f, part)
        }
        val progress = File(staging, "trainer/${ProgressStore.FILE_NAME}")
        if (progress.isFile) {
            when (val d = ProgressCodec.decode(progress.readText(Charsets.UTF_8))) {
                is ProgressCodec.Decoded.Newer -> throw DataCopyFormat.Refused(Refusal.NEWER, "trainer")
                is ProgressCodec.Decoded.Damaged -> throw DataCopyFormat.Refused(Refusal.DAMAGED, "trainer")
                is ProgressCodec.Decoded.Ok -> if (d.migratedFrom != null) progress.writeText(ProgressCodec.encode(d.progress), Charsets.UTF_8)
            }
        }
        // Best takes: each must sit at <language>/<exercise id>.wav and be a speech-format WAV. A take
        // the progress does not record is dropped by the progress store when it next loads.
        val best = File(staging, "trainer/${ProgressStore.BEST_DIR}")
        best.walkTopDown().filter { it.isFile }.forEach { f ->
            if (!BEST_FILE.matches(f.relativeTo(best).invariantSeparatorsPath)) throw DataCopyFormat.Refused(Refusal.DAMAGED, "best take path")
            try {
                f.inputStream().use { WavReader.readHeader(it) }
            } catch (e: IOException) {
                throw DataCopyFormat.Refused(Refusal.DAMAGED, "best take")
            }
        }
        for (name in PREFS) {
            val f = File(staging, "prefs/$name.json")
            if (!f.isFile) throw DataCopyFormat.Refused(Refusal.DAMAGED, "missing settings")
            try {
                PrefsCodec.decode(f.readText(Charsets.UTF_8))
            } catch (e: IllegalArgumentException) {
                throw DataCopyFormat.Refused(Refusal.DAMAGED, "settings")
            }
        }
    }

    private fun prepareDb(f: File, part: DbPart) {
        val version = try {
            openRaw(f).use { db ->
                db.rawQuery("PRAGMA quick_check", null).use { c -> if (!c.moveToFirst() || c.getString(0) != "ok") throw DataCopyFormat.Refused(Refusal.DAMAGED, part.key) }
                db.version
            }
        } catch (e: DataCopyFormat.Refused) {
            throw e
        } catch (e: Exception) {
            throw DataCopyFormat.Refused(Refusal.DAMAGED, part.key)
        }
        if (version > part.version) throw DataCopyFormat.Refused(Refusal.NEWER, part.key)
        if (version < 1) throw DataCopyFormat.Refused(Refusal.DAMAGED, part.key)
        // Room checks the tables against this build's schema and runs the migrations of an older file.
        // There is no destructive fallback here: a file Room cannot open as it is refuses the copy.
        try {
            val room = Room.databaseBuilder(app, part.type, f.absolutePath).addMigrations(*part.migrations).build()
            try {
                room.openHelper.writableDatabase
            } finally {
                room.close()
            }
        } catch (e: Exception) {
            throw DataCopyFormat.Refused(Refusal.DAMAGED, part.key)
        }
        fold(f)
    }

    /**
     * Loads the checked file: a safety copy of the current data first, then the swap. Nothing changes
     * when there is no room for both, or when the safety copy cannot be saved.
     */
    suspend fun load(reason: SafetyCopies.Reason = SafetyCopies.Reason.LOAD): Loaded = lock.withLock {
        withContext(Dispatchers.IO) {
            if (!File(staging, "db").isDirectory) return@withContext Loaded.Failed(LoadFailure.NOT_READY)
            val live = liveItems()
            val liveBytes = live.sumOf { size(it.live) } + PREFS.sumOf { size(prefsFile(it)) }
            val needed = size(staging) + liveBytes + SPACE_MARGIN
            if (root.usableSpace < needed) return@withContext Loaded.Failed(LoadFailure.NO_SPACE)
            // With no data yet (a new phone) there is nothing to keep, so no safety copy is made.
            if (live.any { it.live.exists() && it.staged != null }) {
                if (!saveSafetyCopy(reason)) return@withContext Loaded.Failed(LoadFailure.SAFETY_COPY_FAILED)
            }
            CaptionService.stop(app)
            AppGraph.closeStores()
            try {
                swap(live)
                Loaded.Ok
            } catch (e: Exception) {
                undo(live)
                Loaded.Failed(LoadFailure.WRITE_FAILED)
            }
        }
    }

    /** One file or folder the load replaces; [staged] null means it is removed (a database side file). */
    private class Item(val live: File, val staged: File?)

    private fun liveItems(): List<Item> {
        val items = ArrayList<Item>()
        for (part in dbParts) {
            val live = app.getDatabasePath(part.fileName)
            items += Item(live, File(staging, "db/${part.fileName}"))
            for (side in DbSnapshot.SIDE_FILES) items += Item(File(live.path + side), null)
        }
        items += Item(liveRecordings, File(staging, "dictionary"))
        items += Item(liveProgress, File(staging, "trainer/${ProgressStore.FILE_NAME}"))
        // Last, so the rollback numbers of the items above stay as a version 1 build wrote them. A
        // copy without best takes (schema 1) removes the old ones: its progress records none.
        items += Item(liveBest, File(staging, "trainer/${ProgressStore.BEST_DIR}"))
        return items
    }

    private fun swap(items: List<Item>) {
        rollback.deleteRecursively()
        rollback.mkdirs()
        // The old settings are written down before anything moves, so a rollback can put them back.
        for (name in PREFS) File(rollback, "prefs-$name.json").writeText(PrefsCodec.encode(app.getSharedPreferences(name, Context.MODE_PRIVATE).all))
        writeJournal(PHASE_SWAP)
        items.forEachIndexed { i, item ->
            beforeStep(i)
            if (item.live.exists()) move(item.live, File(rollback, "$i"))
            val staged = item.staged
            if (staged != null && staged.exists()) {
                item.live.parentFile?.mkdirs()
                move(staged, item.live)
            }
        }
        beforeStep(items.size)
        for (name in PREFS) {
            val values = PrefsCodec.decode(File(staging, "prefs/$name.json").readText(Charsets.UTF_8))
            if (!PrefsCodec.replace(app.getSharedPreferences(name, Context.MODE_PRIVATE), values)) throw IOException("settings not written")
        }
        beforeStep(items.size + 1)
        writeJournal(PHASE_DONE)
        finish()
    }

    /**
     * Puts the old data back after a failed or cut-off swap. Each item is either still in place (never
     * moved), moved aside (in the rollback folder) or replaced by the staged one (staged file gone).
     */
    private fun undo(items: List<Item>) {
        items.forEachIndexed { i, item ->
            val saved = File(rollback, "$i")
            if (saved.exists()) {
                item.live.deleteRecursively()
                move(saved, item.live)
            } else if (item.staged != null && !item.staged.exists() && item.live.exists()) {
                // The staged one was moved in where nothing was before.
                item.live.deleteRecursively()
            }
        }
        for (name in PREFS) {
            val f = File(rollback, "prefs-$name.json")
            if (f.isFile) PrefsCodec.replace(app.getSharedPreferences(name, Context.MODE_PRIVATE), PrefsCodec.decode(f.readText(Charsets.UTF_8)))
        }
        finish()
    }

    private fun finish() {
        rollback.deleteRecursively()
        staging.deleteRecursively()
        journal.delete()
    }

    /**
     * Runs once at app start, before any store opens: a load cut off by a closed app is undone (or, if
     * it had already finished, tidied), and work folders left by an interrupted save or check go.
     */
    fun recover() {
        if (journal.isFile) {
            if (journal.readText().trim() == PHASE_DONE) finish() else undo(liveItems())
        }
        staging.deleteRecursively()
        rollback.deleteRecursively()
        root.listFiles()?.filter { it.name.startsWith("export-") }?.forEach { it.deleteRecursively() }
    }

    // ---- Safety copies ----

    fun safetyCopies(): List<SafetyCopies.Entry> = SafetyCopies.list(safetyDir.list()?.toList().orEmpty())

    /** Checks a safety copy for restoring, exactly as a picked file is checked. */
    suspend fun inspectSafety(entry: SafetyCopies.Entry): Inspected = inspect { File(safetyDir, entry.name).inputStream() }

    private suspend fun saveSafetyCopy(reason: SafetyCopies.Reason): Boolean {
        safetyDir.mkdirs()
        val target = File(safetyDir, SafetyCopies.name(clock(), reason))
        val temp = File(safetyDir, "${target.name}.part")
        val ok = try {
            FileOutputStream(temp).use { out ->
                val saved = saveLocked(out)
                out.flush()
                out.fd.sync()
                saved is Saved.Ok
            }
        } catch (e: IOException) {
            false
        }
        if (!ok || !temp.renameTo(target)) {
            temp.delete()
            return false
        }
        SafetyCopies.surplus(safetyDir.list()?.toList().orEmpty()).forEach { File(safetyDir, it).delete() }
        return true
    }

    // ---- Helpers ----

    /** What a copy saved now would hold: the screen shows it before saving. */
    suspend fun liveCounts(): CopyCounts = withContext(Dispatchers.IO) { counts({ app.getDatabasePath(it.fileName) }, liveProgress) }

    /** Bytes of the user's own data on the phone (databases, recordings, progress, settings), models left out. */
    suspend fun dataBytes(): Long = withContext(Dispatchers.IO) { liveItems().sumOf { size(it.live) } + PREFS.sumOf { size(prefsFile(it)) } }

    /** The size of a safety copy's file, for its row. */
    fun safetyBytes(entry: SafetyCopies.Entry): Long = File(safetyDir, entry.name).length()

    /** Counts what the review shows, read from a folder in the copy's layout. */
    private fun counts(dir: File): CopyCounts = counts({ File(dir, "db/${it.fileName}") }, File(dir, "trainer/${ProgressStore.FILE_NAME}"))

    private fun counts(dbFile: (DbPart) -> File, progress: File): CopyCounts {
        fun count(part: DbPart): Int = try {
            // A database that does not exist yet (nothing saved there) counts as empty, and is not made here.
            val f = dbFile(part)
            if (!f.isFile) 0 else openRaw(f, readOnly = true).use { db -> db.rawQuery(part.countSql, null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 } }
        } catch (e: Exception) {
            0
        }
        val trainer = if (progress.isFile) {
            (ProgressCodec.decode(progress.readText(Charsets.UTF_8)) as? ProgressCodec.Decoded.Ok)?.progress?.languages?.values?.sumOf { it.reached.size } ?: 0
        } else 0
        val by = dbParts.associateBy { it.key }
        return CopyCounts(
            dictionary = count(by.getValue("dictionary")),
            trainer = trainer,
            words = count(by.getValue("words")),
            voices = count(by.getValue("voices")),
            history = count(by.getValue("history")),
        )
    }

    /** Folds a staged or gathered database's log into its file, leaving one plain file. */
    private fun fold(f: File) {
        openRaw(f).use { db -> db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() } }
        openRaw(f).use { db -> db.rawQuery("PRAGMA journal_mode=DELETE", null).use { it.moveToFirst() } }
        for (side in DbSnapshot.SIDE_FILES) File(f.path + side).delete()
    }

    /** Opens a database file directly. The error handler does nothing, so a damaged file is never deleted. */
    private fun openRaw(f: File, readOnly: Boolean = false): SQLiteDatabase =
        SQLiteDatabase.openDatabase(f.path, null, if (readOnly) SQLiteDatabase.OPEN_READONLY else SQLiteDatabase.OPEN_READWRITE, DatabaseErrorHandler { })

    private fun move(from: File, to: File) {
        to.parentFile?.mkdirs()
        if (!from.renameTo(to)) throw IOException("could not move ${from.name}")
    }

    private fun writeJournal(phase: String) {
        root.mkdirs()
        FileOutputStream(journal).use { out ->
            out.write(phase.toByteArray())
            out.fd.sync()
        }
    }

    private fun prefsFile(name: String) = File(app.dataDir, "shared_prefs/$name.xml")

    private fun size(f: File): Long = if (!f.exists()) 0 else f.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun appVersion(): String = try {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
    } catch (e: Exception) {
        ""
    }

    private fun CopyCounts.asMap() = mapOf("dictionary" to dictionary, "trainer" to trainer, "words" to words, "voices" to voices, "history" to history)

    companion object {
        const val DIR = "datacopy"
        const val TRAINER_DIR = "trainer"
        const val PART_TRAINER = "trainer"
        const val MIME = "application/zip"

        /** Every settings file in a copy. The paired devices ("devices") stay with the phone. */
        val PREFS = listOf(FeatureSettings.PREFS, DictionarySettings.PREFS, SpeakSettings.PREFS, TrainerSettings.PREFS)

        private const val PHASE_SWAP = "swapping"
        private const val PHASE_DONE = "done"
        private const val SPACE_MARGIN = 8L * 1024 * 1024
        /** A best take's path inside the best-take folder: language code, then the exercise id. */
        private val BEST_FILE = Regex("[a-z]{2}/[a-z0-9_]+\\.wav")
    }
}
