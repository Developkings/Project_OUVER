package org.ouver.app.dictionary

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * One taught word or phrase. [language] is a SpeakLanguage name. [folder] is the entry's folder under
 * the dictionary's audio folder; it is chosen before the row exists, so the audio can be written first.
 */
@Entity(tableName = "entries", indices = [Index("folder", unique = true)])
data class EntryRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val language: String,
    val folder: String,
    val createdMs: Long,
)

/** One recording of an entry: a WAV file in the entry's folder. Goes with its entry. */
@Entity(
    tableName = "takes",
    foreignKeys = [ForeignKey(entity = EntryRow::class, parentColumns = ["id"], childColumns = ["entryId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("entryId")],
)
data class TakeRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entryId: Long,
    val position: Int,
    val file: String,
    val durationMs: Long,
)

@Dao
abstract class DictionaryDao {
    @Query("SELECT * FROM entries ORDER BY text COLLATE NOCASE, id")
    abstract fun entries(): Flow<List<EntryRow>>

    @Query("SELECT * FROM takes ORDER BY entryId, position")
    abstract fun takes(): Flow<List<TakeRow>>

    @Query("SELECT * FROM entries")
    abstract suspend fun allEntries(): List<EntryRow>

    @Query("SELECT * FROM takes")
    abstract suspend fun allTakes(): List<TakeRow>

    @Query("SELECT * FROM entries WHERE id = :id")
    abstract suspend fun entry(id: Long): EntryRow?

    @Query("SELECT * FROM takes WHERE entryId = :id ORDER BY position")
    abstract suspend fun takesOf(id: Long): List<TakeRow>

    /** Entries with this text (any case, trimmed by the caller) in this language, other than [except]. */
    @Query("SELECT COUNT(*) FROM entries WHERE text = :text COLLATE NOCASE AND language = :language AND id != :except")
    abstract suspend fun sameText(text: String, language: String, except: Long): Int

    @Insert
    protected abstract suspend fun insertEntry(row: EntryRow): Long

    @Insert
    protected abstract suspend fun insertTakes(rows: List<TakeRow>)

    @Query("UPDATE entries SET text = :text, language = :language WHERE id = :id")
    protected abstract suspend fun updateEntry(id: Long, text: String, language: String): Int

    @Query("DELETE FROM takes WHERE entryId = :id")
    protected abstract suspend fun deleteTakes(id: Long)

    @Query("DELETE FROM entries WHERE id = :id")
    protected abstract suspend fun deleteEntry(id: Long): Int

    /**
     * Adds an entry with its takes in one step. [check] runs inside the transaction, after the rows
     * are written and before they are kept; a throw there keeps nothing.
     */
    @Transaction
    open suspend fun add(entry: EntryRow, takes: List<TakeRow>, check: suspend (Long) -> Unit): Long {
        val id = insertEntry(entry)
        insertTakes(takes.map { it.copy(entryId = id) })
        check(id)
        return id
    }

    /** Replaces an entry's text, language and takes in one step. False when the entry is gone. */
    @Transaction
    open suspend fun replace(id: Long, text: String, language: String, takes: List<TakeRow>, check: suspend (Long) -> Unit): Boolean {
        if (updateEntry(id, text, language) == 0) return false
        deleteTakes(id)
        insertTakes(takes.map { it.copy(entryId = id) })
        check(id)
        return true
    }

    /** Deletes the takes first, so they go even if foreign keys were off. True when the entry existed. */
    @Transaction
    open suspend fun delete(id: Long): Boolean {
        deleteTakes(id)
        return deleteEntry(id) > 0
    }
}

/** The sound dictionary, in the app's private storage only (dictionary.db). Version 1. */
@Database(entities = [EntryRow::class, TakeRow::class], version = DictionaryDatabase.VERSION, exportSchema = true)
abstract class DictionaryDatabase : RoomDatabase() {
    abstract fun dictionary(): DictionaryDao

    companion object {
        const val FILE_NAME = "dictionary.db"

        /** The schema version; the data copy refuses a file of a newer one. */
        const val VERSION = 1
    }
}
