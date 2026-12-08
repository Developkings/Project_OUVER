package org.ouver.app.speak

import android.content.Context
import android.database.SQLException
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.ouver.core.predict.SpeakLanguage

/** A word the user spelled with multi-tap that the shipped list did not have. [language] is the SpeakLanguage name. */
@Entity(tableName = "learned", primaryKeys = ["language", "word"])
data class LearnedWord(val language: String, val word: String, val addedAtMs: Long)

@Dao
interface LearnedWordDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(row: LearnedWord)

    /** Oldest first, so the Dictionary puts the newest in front. */
    @Query("SELECT word FROM learned WHERE language = :language ORDER BY addedAtMs, word")
    suspend fun words(language: String): List<String>

    @Query("DELETE FROM learned WHERE language = :language AND word = :word")
    suspend fun delete(language: String, word: String)
}

/** Learned words, in the app's private storage only, apart from the caption history. */
@Database(entities = [LearnedWord::class], version = WordsDatabase.VERSION, exportSchema = true)
abstract class WordsDatabase : RoomDatabase() {
    abstract fun learned(): LearnedWordDao

    companion object {
        const val FILE_NAME = "words.db"

        /** The schema version; the data copy refuses a file of a newer one. */
        const val VERSION = 1
    }
}

/**
 * Reads and stores learned words. Every failure is caught: a broken store never stops typing or
 * speaking, it only means a new word is offered for this session alone. Words are never logged.
 */
class LearnedWordStore(
    context: Context,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Tests open an in-memory database here; the app uses the default file. */
    private val open: (Context) -> WordsDatabase = ::openFile,
) {
    private val app = context.applicationContext
    private val lock = Mutex()
    private var db: WordsDatabase? = null

    /** The learned words of [language], oldest first; empty when the store cannot be read. */
    suspend fun words(language: SpeakLanguage): List<String> =
        guarded { it.learned().words(language.name) } ?: emptyList()

    /** True when [word] was stored (or already was). */
    suspend fun add(language: SpeakLanguage, word: String): Boolean =
        guarded { it.learned().insert(LearnedWord(language.name, word, clock())) } != null

    suspend fun remove(language: SpeakLanguage, word: String): Boolean =
        guarded { it.learned().delete(language.name, word) } != null

    /** Copies the database file into the data copy (M11); false when it could not be read. */
    suspend fun copyFileTo(out: java.io.File): Boolean = guarded { org.ouver.app.datacopy.DbSnapshot.copy(it, out); true } == true

    /** Closes the file; the next call opens it again. For tests that restart the store. */
    suspend fun close() = lock.withLock {
        db?.close()
        db = null
    }

    private suspend fun <T> guarded(block: suspend (WordsDatabase) -> T): T? = try {
        block(database())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** Opens the file; one that is damaged beyond what Android repairs is deleted and made again. */
    private suspend fun database(): WordsDatabase = lock.withLock {
        db?.let { return it }
        val first = open(app)
        val opened = try {
            first.also { it.openHelper.writableDatabase }
        } catch (e: Exception) {
            if (e !is SQLException && e !is IllegalStateException) throw e
            // Close the failed instance before deleting its own file, so no connection is left on it.
            val name = first.openHelper.databaseName
            runCatching { first.close() }
            name?.let { app.deleteDatabase(it) }
            open(app).also { it.openHelper.writableDatabase }
        }
        db = opened
        opened
    }

    companion object {
        fun openFile(context: Context): WordsDatabase =
            Room.databaseBuilder(context, WordsDatabase::class.java, WordsDatabase.FILE_NAME)
                // A file of another version (a newer build) is dropped, never a crash.
                .fallbackToDestructiveMigration(dropAllTables = true)
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build()
    }
}
