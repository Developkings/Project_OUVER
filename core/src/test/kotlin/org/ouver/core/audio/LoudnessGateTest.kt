package org.ouver.core.audio

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.ouver.core.speech.AudioSource
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class LoudnessGateTest {

    private val rate = AudioSource.SAMPLE_RATE_HZ

    private fun noise(ms: Int, amplitude: Int, seed: Int = 1): ShortArray {
        val r = Random(seed)
        return ShortArray(rate * ms / 1000) { (r.nextInt(-amplitude, amplitude + 1)).toShort() }
    }

    /** A tone that starts at full loudness: its first samples mark the "first word". */
    private fun tone(ms: Int, amplitude: Int = 8000): ShortArray =
        ShortArray(rate * ms / 1000) { (amplitude * sin(2 * PI * 300 * it / rate)).toInt().toShort() }

    private fun feed(gate: LoudnessGate, audio: ShortArray, frame: Int = 512): ShortArray {
        val out = ArrayList<Short>()
        var i = 0
        while (i < audio.size) {
            val end = minOf(audio.size, i + frame)
            out.addAll(gate.process(audio.copyOfRange(i, end)).toList())
            i = end
        }
        out.addAll(gate.flush().toList())
        return out.toShortArray()
    }

    private fun concat(vararg parts: ShortArray) = parts.fold(ShortArray(0)) { a, b -> a + b }

    @Test
    fun silenceThenSpeechPassesFromJustBeforeTheSpeech() {
        val silence = noise(5_000, 30)
        val speech = tone(2_000)
        val gate = LoudnessGate()
        val out = feed(gate, concat(silence, speech))
        val speechStart = silence.size.toLong()
        // Nothing passed during the 5 s of quiet, except the pre-roll just before the speech.
        assertTrue("first passed ${gate.firstPassedSample}", gate.firstPassedSample >= speechStart - rate * 0.7)
        assertTrue(gate.firstPassedSample <= speechStart)
        // The speech is passed whole, from its first sample.
        val firstTone = (speechStart - gate.firstPassedSample).toInt()
        assertEquals(speech.toList(), out.copyOfRange(firstTone, firstTone + speech.size).toList())
    }

    @Test
    fun closesAfterTheHangoverAndOpensAgain() {
        val config = GateConfig(hangoverMs = 400)
        val gate = LoudnessGate(config)
        feed(gate, concat(noise(2_000, 30), tone(500)))
        assertTrue(gate.isOpen)
        feed(gate, noise(300, 30, seed = 2))
        assertTrue("still open within the hangover", gate.isOpen)
        feed(gate, noise(300, 30, seed = 3))
        assertFalse(gate.isOpen)
        val before = gate.samplesOut
        feed(gate, noise(3_000, 30, seed = 4))
        assertEquals("quiet passes nothing", before, gate.samplesOut)
        feed(gate, tone(300))
        assertTrue(gate.isOpen)
    }

    @Test
    fun shortClickDoesNotOpen() {
        val gate = LoudnessGate()
        feed(gate, concat(noise(1_000, 30), tone(20), noise(1_000, 30, seed = 2)))
        assertEquals(0L, gate.samplesOut)
        assertEquals(-1L, gate.firstPassedSample)
    }

    @Test
    fun steadyLoudRoomRaisesTheNoiseLevelAndCloses() {
        // A fan that starts and keeps running: after a while it is background, not speech.
        val gate = LoudnessGate(GateConfig(hangoverMs = 200))
        feed(gate, concat(noise(1_000, 30), noise(40_000, 3000, seed = 2)))
        assertFalse(gate.isOpen)
        assertTrue("noise ${gate.noiseDb}", gate.noiseDb!! > -30)
        // A voice about 14 dB above the fan opens it again.
        feed(gate, tone(500, amplitude = 12000))
        assertTrue(gate.isOpen)
    }

    @Test
    fun fiveSecondsOfSteadySpeechStayOpen() {
        val gate = LoudnessGate()
        feed(gate, concat(noise(2_000, 30), tone(5_000)))
        assertTrue(gate.isOpen)
        assertTrue("speech is not taken for noise: ${gate.noiseDb}", gate.noiseDb!! < -40)
    }

    @Test
    fun quietRoomBelowMinimumNeverOpens() {
        val gate = LoudnessGate()
        // Digital silence then a whisper far below -55 dBFS: above the noise, but not speech.
        feed(gate, concat(ShortArray(rate), tone(1_000, amplitude = 20)))
        assertEquals(0L, gate.samplesOut)
    }

    @Test
    fun levelOfSilenceAndFullScale() {
        assertEquals(-96.0, LoudnessGate.levelDb(ShortArray(320)), 0.0)
        assertEquals(0.0, LoudnessGate.levelDb(ShortArray(320) { Short.MAX_VALUE }), 0.01)
    }

    @Test
    fun gatedSourceEmitsOnlyPassedAudio() = runTest {
        val audio = concat(noise(3_000, 30), tone(1_000))
        val source = object : AudioSource {
            override val frames: Flow<ShortArray> = audio.toList().chunked(1600) { it.toShortArray() }.asFlow()
        }
        var gate: LoudnessGate? = null
        val passed = GatedAudioSource(source) { gate = it }.frames.toList().sumOf { it.size }
        assertEquals(gate!!.samplesOut.toInt(), passed)
        assertTrue(passed in rate..(rate * 2))
    }
}
