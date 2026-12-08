package org.ouver.app.datacopy

import androidx.room.RoomDatabase
import java.io.File

/**
 * Copies an open Room database's file for the data copy, while the database stays in use.
 *
 * A write-ahead log is folded into the file first. Then a transaction holds the write lock (Android
 * begins it as EXCLUSIVE), so no write can commit while the file is copied; nothing is changed and
 * the transaction is ended without a commit. Whatever the log still holds (a reader kept the fold
 * from finishing) is copied beside [out] as "-wal", and loading folds it in before the file is used.
 * [alsoHeld] runs under the same lock, for files that must match the rows (dictionary recordings).
 */
internal object DbSnapshot {
    fun copy(room: RoomDatabase, out: File, alsoHeld: () -> Unit = {}) {
        val db = room.openHelper.writableDatabase
        db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        db.beginTransaction()
        try {
            val file = File(requireNotNull(db.path) { "in-memory database" })
            out.parentFile?.mkdirs()
            file.copyTo(out, overwrite = true)
            val wal = File(file.path + WAL)
            val outWal = File(out.path + WAL)
            if (wal.isFile && wal.length() > 0) wal.copyTo(outWal, overwrite = true) else outWal.delete()
            alsoHeld()
        } finally {
            db.endTransaction()
        }
    }

    const val WAL = "-wal"

    /** The files SQLite keeps beside a database: they must go when the database file is replaced. */
    val SIDE_FILES = listOf("-wal", "-shm", "-journal")
}
