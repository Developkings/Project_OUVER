package org.ouver.app.output

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.ouver.core.output.MonocleFormat
import org.ouver.core.output.Shown
import java.io.IOException

class MonocleLinkTest {

    /** A port that records writes and can be "unplugged". */
    private class FakePort : SerialPort {
        val writes = mutableListOf<ByteArray>()
        var unplugged = false
        var closed = false
        override fun write(bytes: ByteArray) {
            if (unplugged) throw IOException("gone")
            writes += bytes
        }
        override fun close() {
            closed = true
        }
    }

    @Test
    fun writesTheMonocleFormatOnceForARepeat() = runBlocking {
        val link = MonocleLink()
        val port = FakePort()
        link.attach(port)
        assertEquals(MonocleState.CONNECTED, link.state.value)
        link.show(Shown("hello there", isFinal = false))
        link.show(Shown("hello there", isFinal = true))
        assertEquals(1, port.writes.size)
        assertArrayEquals(MonocleFormat.forText("hello there"), port.writes[0])
    }

    /** M04d: the speaker's label goes before the words, as the phone shows it. */
    @Test
    fun writesTheSpeakersLabelBeforeTheWords() = runBlocking {
        val link = MonocleLink()
        val port = FakePort()
        link.attach(port)
        link.show(Shown("olá", isFinal = true, prefix = "Ana: "))
        assertArrayEquals("Ana: olá\n".toByteArray(Charsets.UTF_8), port.writes.single())
    }

    @Test
    fun unpluggedMidSendDetachesWithoutCrashing() = runBlocking {
        val link = MonocleLink()
        val port = FakePort()
        link.attach(port)
        link.show(Shown("first", isFinal = true))
        port.unplugged = true
        link.show(Shown("second", isFinal = true))
        assertEquals(MonocleState.NONE, link.state.value)
        assertTrue(port.closed)
        // Nothing is connected now: writes are refused, not thrown.
        assertFalse(link.write(byteArrayOf(1)))
    }

    @Test
    fun plugInAgainAfterUnplugSendsAgain() = runBlocking {
        val link = MonocleLink()
        val first = FakePort().apply { unplugged = true }
        link.attach(first)
        link.show(Shown("same", isFinal = true))
        val second = FakePort()
        link.attach(second)
        link.show(Shown("same", isFinal = true))
        assertEquals(1, second.writes.size)
    }

    @Test
    fun disconnectClosesThePort() {
        val link = MonocleLink()
        val port = FakePort()
        link.attach(port)
        link.detach()
        assertTrue(port.closed)
        assertEquals(MonocleState.NONE, link.state.value)
    }
}
