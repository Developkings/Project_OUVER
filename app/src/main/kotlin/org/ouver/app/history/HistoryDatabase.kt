package org.ouver.app.history

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** One settled caption. [timeMs] is wall-clock time; [language] is the BCP 47 tag of the model that heard it. */
@Entity(tableName = "captions", indices = [Index("timeMs")])
data class CaptionRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timeMs: Long,
    val text: String,
    val language: String,
    /** Who said it, as SpeakerLabel.encode gives it (M04c, version 2); null when no voice setting labelled it. */
    val speaker: String? = null,
)

@Dao
interface CaptionDao {
    @Insert
    suspend fun insert(row: CaptionRow): Long

    @Query("SELECT * FROM captions ORDER BY timeMs, id")
    fun all(): Flow<List<CaptionRow>>

    /** [pattern] comes from HistoryRules.likePattern, which escapes with a backslash. */
    @Query("SELECT * FROM captions WHERE text LIKE :pattern ESCAPE '\\' ORDER BY timeMs, id")
    fun matching(pattern: String): Flow<List<CaptionRow>>

    @Query("SELECT COUNT(*) FROM captions")
    suspend fun count(): Int

    @Query("DELETE FROM captions WHERE timeMs < :cutoffMs")
    suspend fun deleteOlderThan(cutoffMs: Long): Int

    @Query("DELETE FROM captions")
    suspend fun clear()
}

/**
 * The caption history, in the app's private storage only. Version 2 added the speaker column; version
 * 1 files migrate with [MIGRATION_1_2] and keep their lines. A file of any other version (a newer
 * build) is dropped and made again rather than crashing: history is a convenience, kept for 7 days,
 * and losing it is better than an app that will not start.
 */
@Database(entities = [CaptionRow::class], version = HistoryDatabase.VERSION, exportSchema = true)
abstract class HistoryDatabase : RoomDatabase() {
    abstract fun captions(): CaptionDao

    companion object {
        const val FILE_NAME = "history.db"

        /** The schema version; the data copy migrates older files and refuses newer ones. */
        const val VERSION = 2

        /** Version 1 had no speaker: its lines keep a null speaker. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE captions ADD COLUMN speaker TEXT")
            }
        }
    }
}
