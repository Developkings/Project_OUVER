package org.ouver.app.voice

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

/** A known voice: the wearer, or a person who agreed to be recorded. [color] is their caption colour (ARGB). */
@Entity(tableName = "profiles")
data class ProfileRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val color: Int,
    val isWearer: Boolean,
    val createdMs: Long,
)

/**
 * One enrolment sentence's voice vector (VoiceMath.toBytes). Biometric data: it lives only in this
 * table, is never logged, and goes with its profile (ON DELETE CASCADE, and an explicit delete).
 */
@Entity(
    tableName = "vectors",
    foreignKeys = [ForeignKey(entity = ProfileRow::class, parentColumns = ["id"], childColumns = ["profileId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("profileId")],
)
class VectorRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileId: Long,
    val bytes: ByteArray,
)

@Dao
abstract class VoiceDao {
    @Query("SELECT * FROM profiles ORDER BY isWearer DESC, createdMs, id")
    abstract fun profiles(): Flow<List<ProfileRow>>

    @Query("SELECT * FROM vectors ORDER BY profileId, id")
    abstract fun vectors(): Flow<List<VectorRow>>

    @Query("SELECT COUNT(*) FROM vectors WHERE profileId = :profileId")
    abstract suspend fun vectorCount(profileId: Long): Int

    @Query("SELECT COUNT(*) FROM vectors")
    abstract suspend fun vectorCount(): Int

    @Insert
    protected abstract suspend fun insertProfile(row: ProfileRow): Long

    @Insert
    protected abstract suspend fun insertVectors(rows: List<VectorRow>)

    @Query("UPDATE profiles SET name = :name, color = :color WHERE id = :id")
    abstract suspend fun rename(id: Long, name: String, color: Int): Int

    @Query("DELETE FROM vectors WHERE profileId = :id")
    protected abstract suspend fun deleteVectors(id: Long)

    @Query("DELETE FROM profiles WHERE id = :id")
    protected abstract suspend fun deleteProfile(id: Long): Int

    @Query("SELECT id FROM profiles WHERE isWearer = 1")
    protected abstract suspend fun wearerIds(): List<Long>

    /** Saves a profile with its vectors in one step. A new wearer replaces the old one: there is only one. */
    @Transaction
    open suspend fun save(profile: ProfileRow, vectors: List<ByteArray>): Long {
        if (profile.isWearer) for (old in wearerIds()) delete(old)
        val id = insertProfile(profile)
        insertVectors(vectors.map { VectorRow(profileId = id, bytes = it) })
        return id
    }

    /** Deletes the vectors first, so they go even if foreign keys were off. True when the profile existed. */
    @Transaction
    open suspend fun delete(id: Long): Boolean {
        deleteVectors(id)
        return deleteProfile(id) > 0
    }
}

/** Known voices, in the app's private storage only (voices.db). Version 1. */
@Database(entities = [ProfileRow::class, VectorRow::class], version = VoiceDatabase.VERSION, exportSchema = true)
abstract class VoiceDatabase : RoomDatabase() {
    abstract fun voices(): VoiceDao

    companion object {
        const val FILE_NAME = "voices.db"

        /** The schema version; the data copy refuses a file of a newer one. */
        const val VERSION = 1
    }
}
