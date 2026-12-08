package org.ouver.app.history

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.core.voice.SpeakerLabel

/**
 * M04c: the history gains a speaker column (database version 2). A version 1 file, written exactly
 * as M04b's Room schema made it (app/schemas/.../1.json), must open with every line kept.
 */
@RunWith(AndroidJUnit4::class)
class HistoryMigrationTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var now = START_MS

    @Before
    fun fresh() {
        context.deleteDatabase(HistoryDatabase.FILE_NAME)
    }

    @After
    fun stop() {
        scope.cancel()
        context.deleteDatabase(HistoryDatabase.FILE_NAME)
    }

    @Test
    fun aVersionOneFileMigratesWithoutLosingLines() = runBlocking {
        val path = context.getDatabasePath(HistoryDatabase.FILE_NAME).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            db.execSQL("CREATE TABLE IF NOT EXISTS `captions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timeMs` INTEGER NOT NULL, `text` TEXT NOT NULL, `language` TEXT NOT NULL)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_captions_timeMs` ON `captions` (`timeMs`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '$V1_HASH')")
            OLD_LINES.forEachIndexed { i, text ->
                db.execSQL("INSERT INTO captions (timeMs, text, language) VALUES (?, ?, 'en-US')", arrayOf<Any>(START_MS - (OLD_LINES.size - i) * STEP_MS, text))
            }
            db.version = 1
        }

        val s = HistoryStore(context, clock = { now }, scope = scope)
        val lines = s.conversations().first().flatMap { it.lines }
        assertNull("the store reset instead of migrating", s.problem.value)
        assertEquals(OLD_LINES, lines.map { it.text })
        assertEquals(listOf<String?>(null, null, null), lines.map { it.speaker })

        // New lines keep their speaker.
        now += STEP_MS
        s.add("Speaker B said this", "en-US", SpeakerLabel.Letter(1).encode())
        val after = withTimeout(TIMEOUT_MS) {
            var all = s.conversations().first().flatMap { it.lines }
            while (all.size < OLD_LINES.size + 1) {
                delay(POLL_MS)
                all = s.conversations().first().flatMap { it.lines }
            }
            all
        }
        assertEquals(OLD_LINES + "Speaker B said this", after.map { it.text })
        assertEquals(SpeakerLabel.Letter(1), SpeakerLabel.decode(after.last().speaker))
        s.close()
    }

    private companion object {
        /** Room's identity hash of the version 1 schema (app/schemas/org.ouver.app.history.HistoryDatabase/1.json). */
        const val V1_HASH = "2fd9774253f1811a729c5fc959dd8c87"
        val OLD_LINES = listOf("First line from M04b", "Second line", "Third line")
        const val START_MS = 1_780_000_000_000L
        const val STEP_MS = 1_000L
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 20L
    }
}
