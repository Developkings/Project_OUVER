package org.ouver.core.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The shared IMA ADPCM vectors (tests/adpcm/vectors.tsv, made from CPython's audioop reference coder).
 * The firmware's suite firmware/tests/audio checks the very same lines (M06 Done when 1).
 */
class AdpcmVectorsTest {

    private class Vector(
        val name: String,
        val stepIn: Int,
        val samples: ShortArray,
        val codes: ByteArray,
        val stepOut: Int,
        val decoded: ShortArray,
    )

    private val vectors = File("../tests/adpcm/vectors.tsv").readLines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { line ->
            val c = line.split('\t')
            Vector(c[0], c[1].toInt(), shorts(c[2]), hex(c[3]), c[4].toInt(), shorts(c[5]))
        }

    @Test
    fun theFileHoldsEveryCase() {
        assertEquals(12, vectors.size)
        assertTrue(vectors.any { it.samples.size == ImaAdpcm.MAX_BLOCK_SAMPLES })
    }

    @Test
    fun encodingGivesTheReferenceCodesAndStepIndex() {
        for (v in vectors) {
            val block = ImaAdpcm.encode(v.samples, v.stepIn)
            assertArrayEquals(v.name, v.codes, block.codes)
            assertEquals(v.name, v.stepOut, block.nextStepIndex)
            assertEquals(v.name, v.samples[0].toInt(), block.predictor)
            assertEquals(v.name, v.samples.size - 1, block.sampleCount)
        }
    }

    @Test
    fun decodingGivesTheReferenceSamples() {
        for (v in vectors) {
            assertArrayEquals(v.name, v.decoded, ImaAdpcm.decode(v.samples[0].toInt(), v.stepIn, v.codes, v.samples.size - 1))
        }
    }

    @Test
    fun speechSurvivesTheRoundTripWithLittleNoise() {
        val v = vectors.single { it.name == "speech_frame" }
        val signal = v.samples.sumOf { it.toDouble() * it }
        val noise = v.samples.indices.sumOf { val d = (v.samples[it] - v.decoded[it]).toDouble(); d * d }
        val snrDb = 10 * kotlin.math.log10(signal / noise)
        assertTrue("SNR $snrDb dB", snrDb > 15)
    }

    @Test
    fun tooFewCodesOrABadStepIndexAreRefused() {
        assertThrows { ImaAdpcm.decode(0, 0, ByteArray(1), 3) }
        assertThrows { ImaAdpcm.decode(0, 89, ByteArray(0), 0) }
        assertThrows { ImaAdpcm.encode(ShortArray(0), 0) }
        assertThrows { ImaAdpcm.encode(ShortArray(2), -1) }
    }

    private fun assertThrows(block: () -> Unit) {
        val thrown = runCatching(block).exceptionOrNull()
        assertTrue("expected IllegalArgumentException, got $thrown", thrown is IllegalArgumentException)
    }

    private fun shorts(text: String) = text.split(',').map { it.toInt().toShort() }.toShortArray()

    private fun hex(text: String) = ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
