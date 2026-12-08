package org.ouver.core.audio

import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class WavTest {

    private fun wav(samples: ShortArray, rate: Int = 16_000, channels: Int = 1, bits: Int = 16, extraChunk: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        fun le32(v: Int) = out.write(byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte()))
        fun le16(v: Int) = out.write(byteArrayOf(v.toByte(), (v shr 8).toByte()))
        out.write("RIFF".toByteArray()); le32(0); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); le32(16); le16(1); le16(channels); le32(rate)
        le32(rate * channels * bits / 8); le16(channels * bits / 8); le16(bits)
        if (extraChunk) { out.write("LIST".toByteArray()); le32(3); out.write(byteArrayOf(1, 2, 3, 0)) }
        out.write("data".toByteArray()); le32(samples.size * 2)
        samples.forEach { le16(it.toInt()) }
        return out.toByteArray()
    }

    @Test
    fun framesCarryEverySampleInOrder() = runBlocking {
        val samples = ShortArray(2_500) { (it * 13 - 7000).toShort() }
        val source = WavAudioSource(frameSamples = 1_000) { ByteArrayInputStream(wav(samples, extraChunk = true)) }
        val frames = source.frames.toList()
        assertEquals(listOf(1_000, 1_000, 500), frames.map { it.size })
        assertArrayEquals(samples, frames.flatMap { it.toList() }.toShortArray())
    }

    @Test
    fun samplesSourceCarriesEverySampleInOrder() = runBlocking {
        val samples = ShortArray(2_500) { (it * 7).toShort() }
        val frames = SamplesAudioSource(samples, frameSamples = 1_000).frames.toList()
        assertEquals(listOf(1_000, 1_000, 500), frames.map { it.size })
        assertArrayEquals(samples, frames.flatMap { it.toList() }.toShortArray())
        assertEquals(0, SamplesAudioSource(ShortArray(0)).frames.toList().size)
    }

    @Test
    fun loopRepeatsTheFile() = runBlocking {
        val samples = ShortArray(10) { it.toShort() }
        val frames = WavAudioSource(frameSamples = 10, loop = true) { ByteArrayInputStream(wav(samples)) }
            .frames.take(3).toList()
        assertEquals(3, frames.size)
        frames.forEach { assertArrayEquals(samples, it) }
    }

    @Test
    fun refusesOtherFormats() {
        val bad = listOf(
            wav(ShortArray(4), rate = 44_100),
            wav(ShortArray(4), channels = 2),
            wav(ShortArray(4), bits = 8),
            "not a wav file at all".toByteArray(),
        )
        for (bytes in bad) {
            try {
                WavReader.readHeader(ByteArrayInputStream(bytes))
                fail("Expected refusal")
            } catch (e: WavFormatException) {
                assertTrue(true)
            }
        }
    }

    @Test
    fun speechFixtureIsInTheEngineFormat() {
        val fixture = File("../tests/fixtures/audio/10001-90210-01803.wav")
        assertTrue("fixture missing: ${fixture.absolutePath}", fixture.isFile)
        val dataBytes = fixture.inputStream().buffered().use { WavReader.readHeader(it) }
        assertTrue(dataBytes > 16_000 * 2) // more than a second of speech
    }
}
