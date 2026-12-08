package org.ouver.app.voice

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
import org.ouver.core.voice.VoiceMath
import org.ouver.core.voice.VoiceProfile
import org.ouver.core.voice.VoiceRules

/** A known voice as the screens and the caption service see it. [color] is the caption colour (ARGB). */
class KnownVoice(val profile: VoiceProfile, val color: Int, val createdMs: Long) {
    val id: Long get() = profile.id
    val name: String get() = profile.name
    val isWearer: Boolean get() = profile.isWearer

    override fun toString(): String = "KnownVoice(id=$id, isWearer=$isWearer)"
}

/**
 * The wearer's and other people's voice profiles, on this phone only. Vectors never leave the
 * database except into memory for matching, are never logged, and are deleted with their profile;
 * SQLite's secure_delete overwrites the freed bytes, and the rollback journal is truncated, not kept
 * as a write-ahead log, so deleted vectors do not linger in the files.
 */
class VoiceStore(
    context: Context,
    private val clock: () -> Long = System::currentTimeMillis,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val fileName: String = VoiceDatabase.FILE_NAME,
) {
    private val app = context.applicationContext
    private val lock = Mutex()
    private var db: VoiceDatabase? = null

    private val _voices = MutableStateFlow<List<KnownVoice>>(emptyList())

    /** Every known voice, the wearer first. Empty until [loaded]. */
    val voices: StateFlow<List<KnownVoice>> = _voices.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    init {
        scope.launch {
            try {
                val dao = database().voices()
                combine(dao.profiles(), dao.vectors()) { profiles, vectors ->
                    val byProfile = vectors.groupBy({ it.profileId }, { VoiceMath.fromBytes(it.bytes) })
                    profiles.map { p ->
                        val v = byProfile[p.id].orEmpty().filterNotNull()
                        // A profile without usable vectors cannot be matched; it is still listed so it can be deleted.
                        KnownVoice(VoiceProfile(p.id, p.name, p.isWearer, v), p.color, p.createdMs)
                    }
                }.collect {
                    _voices.value = it
                    _loaded.value = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // An unreadable store means no known voices; captions run without names.
                _loaded.value = true
            }
        }
    }

    /**
     * Saves an enrolled voice. [vectors] must be [VoiceRules.ENROL_VECTORS] vectors of one length.
     * Returns the new id, or null when the input was invalid or the write failed (nothing is kept then).
     */
    suspend fun save(name: String, color: Int, isWearer: Boolean, vectors: List<FloatArray>): Long? {
        val clean = name.trim().take(MAX_NAME)
        if (!isWearer && clean.isEmpty()) return null
        if (vectors.size != VoiceRules.ENROL_VECTORS) return null
        if (vectors.any { it.isEmpty() || it.size != vectors[0].size }) return null
        return guarded {
            it.voices().save(ProfileRow(name = clean, color = color, isWearer = isWearer, createdMs = clock()), vectors.map(VoiceMath::toBytes))
        }
    }

    /** Renames a voice and sets its colour; the voice sample is kept. */
    suspend fun rename(id: Long, name: String, color: Int): Boolean {
        val clean = name.trim().take(MAX_NAME)
        if (clean.isEmpty()) return false
        return guarded { it.voices().rename(id, clean, color) > 0 } == true
    }

    /**
     * Deletes a voice and its vectors. The list updates at once, so captions running now stop
     * naming the person before the database's own change notice arrives.
     */
    suspend fun delete(id: Long): Boolean {
        val ok = guarded { it.voices().delete(id) } == true
        if (ok) _voices.update { list -> list.filter { it.id != id } }
        return ok
    }

    /** Stored vectors of one profile, or of all profiles when [profileId] is null; null when unreadable. */
    suspend fun vectorCount(profileId: Long? = null): Int? =
        guarded { if (profileId == null) it.voices().vectorCount() else it.voices().vectorCount(profileId) }

    /** The database file, for tests that check deleted bytes are gone. */
    fun file() = app.getDatabasePath(fileName)

    /** Copies the database file into the data copy (M11); false when it could not be read. */
    suspend fun copyFileTo(out: java.io.File): Boolean = guarded { org.ouver.app.datacopy.DbSnapshot.copy(it, out); true } == true

    suspend fun close() = lock.withLock {
        db?.close()
        db = null
    }

    private suspend fun <T> guarded(block: suspend (VoiceDatabase) -> T): T? = try {
        block(database())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun database(): VoiceDatabase = lock.withLock {
        db?.let { return it }
        Room.databaseBuilder(app, VoiceDatabase::class.java, fileName)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            // A file of another version is dropped rather than crashing; the user enrols again.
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
        const val MAX_NAME = 40
    }
}
