package org.ouver.app.history

import android.content.Context
import android.database.SQLException
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.ouver.core.history.Conversation
import org.ouver.core.history.HistoryLine
import org.ouver.core.history.HistoryRules

/** Problems the screens tell the user about. Each maps to one message in strings.xml. */
enum class HistoryProblem {
    /** A caption could not be saved (disk full, storage refused). Captions keep running. */
    WRITE_FAILED,

    /** The history file was damaged or of an unknown version, so it was deleted and started empty. */
    RESET,
}

/**
 * Settled captions kept on this phone for [HistoryRules.KEEP_MS], then deleted. Nothing leaves the
 * phone and no caption text is logged. Every failure is caught here and reported in [problem]: a
 * broken history never stops captions.
 */
class HistoryStore(
    context: Context,
    private val clock: () -> Long = System::currentTimeMillis,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    /** Tests open an in-memory database here; the app uses the default. */
    private val open: (Context, RoomDatabase.Callback) -> HistoryDatabase = ::openFile,
) {
    private val app = context.applicationContext
    private val lock = Mutex()
    private var db: HistoryDatabase? = null

    private val _problem = MutableStateFlow<HistoryProblem?>(null)
    val problem: StateFlow<HistoryProblem?> = _problem.asStateFlow()

    fun dismissProblem() {
        _problem.value = null
    }

    /**
     * Saves a settled caption, with its encoded speaker label or none. Returns at once; a failure shows
     * as [HistoryProblem.WRITE_FAILED].
     */
    fun add(text: String, language: String, speaker: String? = null) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val now = clock()
        scope.launch {
            val ok = guarded {
                val dao = it.captions()
                dao.insert(CaptionRow(timeMs = now, text = clean, language = language, speaker = speaker))
                dao.deleteOlderThan(HistoryRules.cutoff(now))
            }
            if (!ok) _problem.value = HistoryProblem.WRITE_FAILED
        }
    }

    /** The kept conversations, oldest first, limited to lines holding [query] when it is not blank. */
    fun conversations(query: String = ""): Flow<List<Conversation>> = flow {
        val dao = database().captions()
        val pattern = HistoryRules.likePattern(query)
        emitAll(if (pattern == null) dao.all() else dao.matching(pattern))
    }.map { rows ->
        HistoryRules.conversations(rows.map { HistoryLine(it.id, it.timeMs, it.text, it.speaker) })
    }.catch { e ->
        if (e is CancellationException) throw e
        emit(emptyList())
    }

    /** Deletes lines older than 7 days; run at start, as well as after each new line. */
    suspend fun prune(): Boolean = guarded { it.captions().deleteOlderThan(HistoryRules.cutoff(clock())) }

    /** Deletes every kept caption. True when it worked. */
    suspend fun clear(): Boolean = guarded { it.captions().clear() }

    suspend fun count(): Int? {
        var n: Int? = null
        guarded { n = it.captions().count() }
        return n
    }

    /** Copies the database file into the data copy (M11); false when it could not be read. */
    suspend fun copyFileTo(out: java.io.File): Boolean = guarded { org.ouver.app.datacopy.DbSnapshot.copy(it, out) }

    /** Closes the file; the next call opens it again. For tests that restart the store. */
    suspend fun close() = lock.withLock {
        db?.close()
        db = null
    }

    /** Runs [block] on the database; false when it threw. */
    private suspend fun guarded(block: suspend (HistoryDatabase) -> Unit): Boolean = try {
        block(database())
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /**
     * The open database. Opening reads the file at once, so a damaged file or one of an unknown version
     * fails here; it is then deleted and made again, and the user is told the history was reset.
     */
    private suspend fun database(): HistoryDatabase = lock.withLock {
        db?.let { return it }
        val existed = app.getDatabasePath(HistoryDatabase.FILE_NAME).exists()
        val watch = object : RoomDatabase.Callback() {
            // A file that was there but is created anew was unreadable: Android deletes a damaged file
            // on open. A file of another version is emptied by the destructive fallback.
            override fun onCreate(db: SupportSQLiteDatabase) {
                if (existed) _problem.value = HistoryProblem.RESET
            }

            override fun onDestructiveMigration(db: SupportSQLiteDatabase) {
                _problem.value = HistoryProblem.RESET
            }
        }
        val opened = try {
            open(app, watch).also { it.openHelper.writableDatabase }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            if (e !is SQLException && e !is IllegalStateException) throw e
            // Still unreadable (a damaged header Android did not catch): start again with an empty file.
            app.deleteDatabase(HistoryDatabase.FILE_NAME)
            _problem.value = HistoryProblem.RESET
            open(app, watch).also { it.openHelper.writableDatabase }
        }
        db = opened
        opened
    }

    companion object {
        fun openFile(context: Context, callback: RoomDatabase.Callback): HistoryDatabase =
            Room.databaseBuilder(context, HistoryDatabase::class.java, HistoryDatabase.FILE_NAME)
                .addMigrations(HistoryDatabase.MIGRATION_1_2)
                // Any other version on disk is dropped, never a crash (see HistoryDatabase).
                .fallbackToDestructiveMigration(dropAllTables = true)
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .addCallback(callback)
                .build()
    }
}
