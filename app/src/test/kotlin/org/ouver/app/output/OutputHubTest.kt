package org.ouver.app.output

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.ouver.core.output.CaptionOutput
import org.ouver.core.output.Shown
import java.util.Collections

class OutputHubTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun stop() = scope.cancel()

    private class Recorder : CaptionOutput {
        val seen: MutableList<String> = Collections.synchronizedList(mutableListOf())
        override suspend fun show(shown: Shown) {
            seen += shown.text
        }
    }

    private suspend fun waitFor(check: () -> Boolean) = withTimeout(TIMEOUT_MS) {
        while (!check()) delay(STEP_MS)
    }

    @Test
    fun displayAndMonocleBothGetEveryCaption() = runBlocking {
        val display = Recorder()
        val monocle = Recorder()
        val hub = OutputHub(display, monocle, Recorder(), MutableStateFlow(false), scope)
        hub.offer(Shown("one", isFinal = true))
        waitFor { display.seen.isNotEmpty() && monocle.seen.isNotEmpty() }
        assertEquals(listOf("one"), display.seen.toList())
        assertEquals(listOf("one"), monocle.seen.toList())
    }

    @Test
    fun aStuckOutputDoesNotHoldUpTheOthers() = runBlocking {
        val never = CompletableDeferred<Unit>()
        val stuck = object : CaptionOutput {
            override suspend fun show(shown: Shown) = never.await()
        }
        val monocle = Recorder()
        val hub = OutputHub(stuck, monocle, Recorder(), MutableStateFlow(false), scope)
        hub.offer(Shown("a", isFinal = true))
        hub.offer(Shown("b", isFinal = true))
        waitFor { monocle.seen.contains("b") }
        assertTrue(monocle.seen.contains("b"))
    }

    @Test
    fun smartbandFollowsItsSwitch() = runBlocking {
        val band = Recorder()
        val on = MutableStateFlow(false)
        val hub = OutputHub(Recorder(), Recorder(), band, on, scope)
        hub.offer(Shown("off", isFinal = true))
        delay(SETTLE_MS)
        assertTrue("the band got a caption while off", band.seen.isEmpty())
        on.value = true
        waitFor {
            hub.offer(Shown("on", isFinal = true))
            "on" in band.seen
        }
        on.value = false
        delay(SETTLE_MS)
        val count = band.seen.size
        hub.offer(Shown("off again", isFinal = true))
        delay(SETTLE_MS)
        assertEquals("the band got a caption after it was switched off", count, band.seen.size)
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
        const val STEP_MS = 20L
        const val SETTLE_MS = 300L
    }
}
