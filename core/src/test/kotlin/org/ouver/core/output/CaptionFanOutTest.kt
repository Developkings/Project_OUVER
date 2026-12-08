package org.ouver.core.output

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.ouver.core.protocol.PageKind
import org.ouver.core.text.DisplayProfile

@OptIn(ExperimentalCoroutinesApi::class)
class CaptionFanOutTest {

    private class Recording : CaptionOutput {
        val seen = ArrayList<String>()
        override suspend fun show(shown: Shown) {
            seen.add(shown.text)
        }
    }

    @Test
    fun twoOutputsBothGetCaptions() = runTest {
        val a = Recording()
        val b = Recording()
        val fan = CaptionFanOut(backgroundScope)
        fan.add(a)
        fan.add(b)
        fan.offer(Shown("olá", true))
        runCurrent()
        assertEquals(listOf("olá"), a.seen)
        assertEquals(listOf("olá"), b.seen)
    }

    @Test
    fun failingOutputDoesNotStopTheOthers() = runTest {
        val good = Recording()
        val failures = ArrayList<String>()
        val bad = object : CaptionOutput {
            override suspend fun show(shown: Shown) = throw java.io.IOException("unplugged")
        }
        val fan = CaptionFanOut(backgroundScope) { _, e -> failures.add(e.message!!) }
        fan.add(bad)
        fan.add(good)
        fan.offer(Shown("um", false))
        runCurrent()
        fan.offer(Shown("dois", true))
        runCurrent()
        assertEquals(listOf("um", "dois"), good.seen)
        assertEquals(listOf("unplugged", "unplugged"), failures)
    }

    @Test
    fun slowOutputSkipsToTheNewestAndDoesNotHoldUpAFastOne() = runTest {
        val gate = CompletableDeferred<Unit>()
        val slowSeen = ArrayList<String>()
        val slow = object : CaptionOutput {
            override suspend fun show(shown: Shown) {
                slowSeen.add(shown.text)
                if (slowSeen.size == 1) gate.await()
            }
        }
        val fast = Recording()
        val fan = CaptionFanOut(backgroundScope)
        fan.add(slow)
        fan.add(fast)
        for (t in listOf("a", "ab", "abc", "abcd")) {
            fan.offer(Shown(t, false))
            runCurrent()
        }
        assertEquals(listOf("a", "ab", "abc", "abcd"), fast.seen)
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf("a", "abcd"), slowSeen)
    }

    @Test
    fun newOutputGetsTheCurrentCaptionAndRemovedGetsNothing() = runTest {
        val fan = CaptionFanOut(backgroundScope)
        fan.offer(Shown("já dito", true))
        val late = Recording()
        fan.add(late)
        runCurrent()
        assertEquals(listOf("já dito"), late.seen)
        fan.remove(late)
        fan.offer(Shown("depois", true))
        runCurrent()
        assertEquals(listOf("já dito"), late.seen)
        assertEquals(emptyList<CaptionOutput>(), fan.outputs())
    }

    @Test
    fun captionPageIsTheLastScreenful() {
        val page = CaptionPages.pageFor("um dois três quatro cinco seis", DisplayProfile(10, 2))!!
        assertEquals(listOf("quatro", "cinco seis"), page.lines)
        assertEquals(PageKind.CAPTION, page.kind)
        assertNull(CaptionPages.pageFor("x", DisplayProfile(0, 0)))
    }
}
