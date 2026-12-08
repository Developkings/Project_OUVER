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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.core.history.HistoryRules

/**
 * The caption history on a real file: kept across a restart of the store, cleared, added to again,
 * and started empty (with a notice) when the file is damaged or of another version.
 */
@RunWith(AndroidJUnit4::class)
class HistoryStoreTest {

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

    private fun store() = HistoryStore(context, clock = { now }, scope = scope)

    private suspend fun HistoryStore.waitForCount(n: Int) {
        var last: Int? = null
        try {
            withTimeout(TIMEOUT_MS) {
                while (count().also { last = it } != n) delay(STEP_MS)
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("waited for $n captions, last count $last", e)
        }
    }

    private suspend fun HistoryStore.texts(query: String = "") =
        conversations(query).first().flatMap { c -> c.lines.map { it.text } }

    @Test
    fun keptAcrossARestartThenClearedThenAddedAgain() = runBlocking {
        val first = store()
        first.add("Olá, tudo bem?", "pt-BR")
        now += 1_000
        first.add("Are you coming on Saturday?", "en-US")
        first.waitForCount(2)
        first.close()

        val second = store()
        assertEquals(listOf("Olá, tudo bem?", "Are you coming on Saturday?"), second.texts())
        assertEquals(listOf("Are you coming on Saturday?"), second.texts("saturday"))
        // A search with LIKE's own wildcards finds them as typed, not as patterns.
        assertEquals(emptyList<String>(), second.texts("%"))

        assertTrue(second.clear())
        assertEquals(emptyList<String>(), second.texts())
        now += 1_000
        second.add("Back again", "en-US")
        second.waitForCount(1)
        assertEquals(listOf("Back again"), second.texts())
        assertNull(second.problem.value)
        second.close()
    }

    @Test
    fun linesOlderThanSevenDaysAreDeleted() = runBlocking {
        val s = store()
        s.add("old", "en-US")
        s.waitForCount(1)
        now += HistoryRules.KEEP_MS + 1
        s.add("new", "en-US")
        // The count is 1 before this write as well as after it, so wait for the text itself.
        var last: List<String> = emptyList()
        try {
            withTimeout(TIMEOUT_MS) { while (s.texts().also { last = it } != listOf("new")) delay(STEP_MS) }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("old line not deleted: $last", e)
        }
        s.close()
    }

    @Test
    fun aDamagedFileStartsEmptyAndSaysSo() = runBlocking {
        context.getDatabasePath(HistoryDatabase.FILE_NAME).apply { parentFile?.mkdirs() }.writeBytes(ByteArray(GARBAGE_BYTES) { 0x5A })
        val s = store()
        assertEquals(emptyList<String>(), s.texts())
        assertEquals(HistoryProblem.RESET, s.problem.value)
        s.add("after the reset", "en-US")
        s.waitForCount(1)
        s.close()
    }

    @Test
    fun aFileOfANewerVersionStartsEmptyAndSaysSo() = runBlocking {
        val path = context.getDatabasePath(HistoryDatabase.FILE_NAME).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            db.execSQL("CREATE TABLE captions (id INTEGER PRIMARY KEY, other TEXT)")
            db.execSQL("INSERT INTO captions (other) VALUES ('from a later app version')")
            db.version = FUTURE_VERSION
        }
        val s = store()
        assertEquals(emptyList<String>(), s.texts())
        assertEquals(HistoryProblem.RESET, s.problem.value)
        s.add("works again", "en-US")
        s.waitForCount(1)
        s.close()
    }

    @Test
    fun aRefusedWriteIsReportedAndDoesNotCrash() = runBlocking {
        var opened: HistoryDatabase? = null
        val s = HistoryStore(context, clock = { now }, scope = scope) { ctx, callback ->
            HistoryStore.openFile(ctx, callback).also { opened = it }
        }
        s.add("first", "en-US")
        s.waitForCount(1)
        // Storage that refuses the write. A trigger is part of the schema, so it also stops Room's own
        // writer connection (a per-connection limit such as max_page_count does not reach it).
        opened!!.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER refuse BEFORE INSERT ON captions BEGIN SELECT RAISE(ABORT, 'refused'); END",
        )
        s.add("second", "en-US")
        try {
            withTimeout(TIMEOUT_MS) { s.problem.first { it == HistoryProblem.WRITE_FAILED } }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("no write failure reported; problem ${s.problem.value}, count ${s.count()}", e)
        }
        // Captions already kept are still there, and the store still answers.
        assertEquals(listOf("first"), s.texts())
        s.close()
    }

    private companion object {
        const val START_MS = 1_780_000_000_000L
        const val TIMEOUT_MS = 10_000L
        const val STEP_MS = 20L
        const val GARBAGE_BYTES = 8_192
        const val FUTURE_VERSION = 99
    }
}
