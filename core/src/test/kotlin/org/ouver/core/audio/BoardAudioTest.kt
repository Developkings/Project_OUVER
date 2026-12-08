package org.ouver.core.audio

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.ouver.core.device.Backoff
import org.ouver.core.device.Channel
import org.ouver.core.device.DeviceConnection
import org.ouver.core.device.FakePeripheral
import org.ouver.core.device.LinkState
import org.ouver.core.protocol.Audio
import org.ouver.core.protocol.DeviceInfo
import org.ouver.core.protocol.MessageType
import org.ouver.core.protocol.MicMode
import org.ouver.core.protocol.Mode
import org.ouver.core.protocol.Packets
import org.ouver.core.protocol.RefuseReason
import org.ouver.core.protocol.Refused
import java.util.Collections

/** Lost-frame handling and the board microphone source, against the fake peripheral (M06). */
class BoardAudioTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val fake = FakePeripheral()
    private val connection = DeviceConnection(fake, scope, Backoff(firstMs = 20, fastCapMs = 50), connectTimeoutMs = 2_000)

    @After
    fun tearDown() = scope.cancel()

    private fun test(block: suspend CoroutineScope.() -> Unit) = runBlocking { withTimeout(10_000) { block() } }

    /** 320 samples of a ramp starting at [start], encoded from step index 0, as block [sequence]. */
    private fun block(sequence: Int, start: Int = 1000): Audio {
        val pcm = ShortArray(320) { (start + it * 3).toShort() }
        val b = ImaAdpcm.encode(pcm, 0)
        return Audio(sequence, b.predictor, b.stepIndex, b.sampleCount, b.codes)
    }

    private suspend fun waitFor(what: String, condition: () -> Boolean) {
        withTimeout(3_000) { while (!condition()) delay(5) }
        assertTrue(what, condition())
    }

    // --- AudioFrameJoiner ---

    @Test
    fun blocksInOrderJoinWithNoFiller() {
        val joiner = AudioFrameJoiner()
        val out = (0..2).flatMap { joiner.accept(block(it)) }
        assertEquals(3, out.size)
        assertArrayEquals(ImaAdpcm.decode(block(1)), out[1])
        assertEquals(0, joiner.lost)
    }

    @Test
    fun aShortGapIsFilledWithAFadeOfTheLostLength() {
        val joiner = AudioFrameJoiner()
        joiner.accept(block(7))
        val out = joiner.accept(block(10))
        assertEquals(2, out.size)
        val fill = out[0]
        assertEquals(2 * 320, fill.size)
        assertTrue("fade starts near the last sample", fill[0] > 500)
        assertTrue("then silence", fill.drop(32).all { it == 0.toShort() })
        assertEquals(2, joiner.lost)
    }

    @Test
    fun aLongGapStartsAfreshWithNoFiller() {
        val joiner = AudioFrameJoiner(maxFillBlocks = 10)
        joiner.accept(block(0))
        val out = joiner.accept(block(12))
        assertEquals(1, out.size)
        assertEquals(11, joiner.lost)
    }

    @Test
    fun repeatsAndLateBlocksAreDropped() {
        val joiner = AudioFrameJoiner()
        joiner.accept(block(5))
        joiner.accept(block(6))
        assertTrue(joiner.accept(block(6)).isEmpty())
        assertTrue(joiner.accept(block(4)).isEmpty())
        assertEquals(2, joiner.late)
        assertEquals(1, joiner.accept(block(7)).size)
    }

    @Test
    fun theSequenceWrapsWithoutAGap() {
        val joiner = AudioFrameJoiner()
        joiner.accept(block(0xFFFF))
        assertEquals(1, joiner.accept(block(0)).size)
        assertEquals(0, joiner.lost)
    }

    // --- BoardAudioSource over DeviceConnection ---

    private fun playTo(audio: Audio) = fake.notify(Channel.AUDIO, Packets.split(audio, 0, fake.packetSize).single())

    @Test
    fun collectingAsksForStreamAndEndingTurnsTheMicrophoneOff() = test {
        connection.start()
        connection.state.first { it is LinkState.Connected }
        val frames = Collections.synchronizedList(mutableListOf<ShortArray>())
        val job = launch(start = CoroutineStart.UNDISPATCHED) { BoardAudioSource(connection, idleMs = 100, tailMs = 50).frames.collect { frames += it } }
        waitFor("MODE stream sent") { fake.received.contains(Mode(MicMode.STREAM)) }
        (0..3).forEach { playTo(block(it)) }
        waitFor("four blocks and the tail") { frames.size == 5 }
        assertArrayEquals(ImaAdpcm.decode(block(2)), frames[2])
        assertEquals("tail of 50 ms silence", 800, frames[4].size)
        assertTrue(frames[4].all { it == 0.toShort() })
        job.cancelAndJoin()
        waitFor("MODE off sent") { fake.received.last() == Mode(MicMode.OFF) }
    }

    @Test
    fun aDroppedBlockOnTheLinkIsFilled() = test {
        connection.start()
        connection.state.first { it is LinkState.Connected }
        val samples = Collections.synchronizedList(mutableListOf<Int>())
        val job = launch(start = CoroutineStart.UNDISPATCHED) { BoardAudioSource(connection, idleMs = 5_000).frames.collect { samples += it.size } }
        waitFor("MODE stream sent") { fake.received.contains(Mode(MicMode.STREAM)) }
        listOf(0, 1, 3, 4).forEach { playTo(block(it)) }
        waitFor("five blocks' worth") { samples.sum() == 5 * 320 }
        job.cancelAndJoin()
    }

    @Test
    fun aRefusalFailsTheSourceAndStillSendsOff() = test {
        connection.start()
        connection.state.first { it is LinkState.Connected }
        var failure: Throwable? = null
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                BoardAudioSource(connection).frames.collect { }
            } catch (e: BoardMicrophoneException) {
                failure = e
            }
        }
        waitFor("MODE stream sent") { fake.received.contains(Mode(MicMode.STREAM)) }
        fake.sendEvent(Refused(MessageType.MODE, 0, RefuseReason.NOT_SUPPORTED))
        job.join()
        assertTrue(failure is BoardMicrophoneException)
        waitFor("MODE off sent") { fake.received.last() == Mode(MicMode.OFF) }
    }

    @Test
    fun afterADropTheStreamResumesWhenTheLinkIsBack() = test {
        connection.start()
        connection.state.first { it is LinkState.Connected }
        val frames = Collections.synchronizedList(mutableListOf<ShortArray>())
        val job = launch(start = CoroutineStart.UNDISPATCHED) { BoardAudioSource(connection, idleMs = 5_000).frames.collect { frames += it } }
        waitFor("MODE stream sent") { fake.received.contains(Mode(MicMode.STREAM)) }
        fake.drop()
        waitFor("reconnected and MODE stream sent again") {
            fake.connectCount == 2 && fake.received.count { it == Mode(MicMode.STREAM) } == 2
        }
        delay(50) // the new session's Audio subscription
        playTo(block(40))
        waitFor("audio after the reconnect") { frames.size == 1 }
        job.cancelAndJoin()
    }

    @Test
    fun aDeviceWithoutStreamingIsNeverSubscribedForAudio() = test {
        fake.info = FakePeripheral.DISPLAY_INFO.copy(features = DeviceInfo.FEATURE_DISPLAY)
        connection.start()
        connection.state.first { it is LinkState.Connected }
        val frames = Collections.synchronizedList(mutableListOf<ShortArray>())
        val job = launch(start = CoroutineStart.UNDISPATCHED) { BoardAudioSource(connection, idleMs = 5_000).frames.collect { frames += it } }
        waitFor("MODE stream sent") { fake.received.contains(Mode(MicMode.STREAM)) }
        playTo(block(0))
        delay(200)
        assertTrue(frames.isEmpty())
        job.cancelAndJoin()
    }
}
