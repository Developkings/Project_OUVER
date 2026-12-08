package org.ouver.app.history

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.AppGraph

/**
 * M04b Done when 5, in steps that e2e/m04b-features.sh runs one by one, with `am force-stop` of the
 * app between them, so the history is read back by a new process. Run alone (no `step` argument)
 * every step is skipped.
 */
@RunWith(AndroidJUnit4::class)
class HistoryRestartTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val step = InstrumentationRegistry.getArguments().getString("step")
    private val history get() = AppGraph.history(context)

    private suspend fun texts() = history.conversations().first().flatMap { c -> c.lines.map { it.text } }

    @Test
    fun write() = runBlocking {
        assumeTrue(step == "write")
        assertEquals(true, history.clear())
        history.add(LINE, "en-US")
        withTimeout(TIMEOUT_MS) { while (history.count() != 1) delay(STEP_MS) }
    }

    @Test
    fun readThenClear() = runBlocking {
        assumeTrue(step == "read")
        assertEquals(listOf(LINE), texts())
        assertEquals(true, history.clear())
        assertEquals(emptyList<String>(), texts())
    }

    @Test
    fun stillEmpty() = runBlocking {
        assumeTrue(step == "empty")
        assertEquals(emptyList<String>(), texts())
    }

    /** Writes captions without pause until the script force-stops the app, so it dies mid-write. */
    @Test
    fun writeUntilKilled() = runBlocking {
        assumeTrue(step == "flood")
        assertEquals(true, history.clear())
        val until = System.currentTimeMillis() + FLOOD_MS
        var n = 0
        while (System.currentTimeMillis() < until) {
            history.add("$LINE ${n++}", "en-US")
            delay(1)
        }
    }

    /** After the kill the file opens as it is, with no reset, and takes new captions. */
    @Test
    fun usableAfterKill() = runBlocking {
        assumeTrue(step == "afterKill")
        val before = history.count() ?: error("the history did not open")
        assertTrue("nothing was written before the kill", before > 0)
        assertNull("the file was reset after the kill", history.problem.value)
        history.add(LINE, "en-US")
        withTimeout(TIMEOUT_MS) { while (history.count() != before + 1) delay(STEP_MS) }
        assertEquals(true, history.clear())
    }

    private companion object {
        /** Longer than the script waits before it force-stops the app. */
        const val FLOOD_MS = 60_000L
        const val LINE = "Meet at the station at five, São Bento"
        const val TIMEOUT_MS = 10_000L
        const val STEP_MS = 20L
    }
}
