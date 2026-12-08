package org.ouver.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/** The model voice's path to the speech format (M09d): any PCM WAV read, then brought to 16 kHz. */
class ResampleTest {

    private fun tone(hz: Double, rate: Int, seconds: Double, amp: Double = 8000.0) =
        ShortArray((rate * seconds).toInt()) { (amp * sin(2 * PI * hz * it / rate)).toInt().toShort() }

    private fun rms(s: ShortArray, from: Int, to: Int): Double = sqrt((from until to).sumOf { s[it].toDouble() * s[it] } / (to - from))

    private fun wav(samples: ShortArray, rate: Int, channels: Int, bits: Int = 16, dataSize: Int? = null): ByteArray {
        val out = ByteArrayOutputStream()
        fun le32(v: Int) = out.write(byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte()))
        fun le16(v: Int) = out.write(byteArrayOf(v.toByte(), (v shr 8).toByte()))
        val bytes = samples.size * 2 * channels
        out.write("RIFF".toByteArray()); le32(36 + bytes); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); le32(16); le16(1); le16(channels); le32(rate); le32(rate * 2 * channels); le16(2 * channels); le16(bits)
        out.write("data".toByteArray()); le32(dataSize ?: bytes)
        for (s in samples) repeat(channels) { le16(s.toInt()) }
        return out.toByteArray()
    }

    @Test
    fun a22kToneKeepsItsLevelAndLength() {
        val out = Resample.to16k(tone(440.0, 22_050, 1.0), 22_050)
        assertEquals(16_000.0, out.size.toDouble(), 2.0)
        // A 440 Hz tone at 8000 peak has an RMS near 5657; the middle avoids the edges.
        assertEquals(5657.0, rms(out, 2000, 14000), 120.0)
    }

    @Test
    fun aToneAbove8kHzIsRemovedNotFoldedBack() {
        // 11 kHz at 24 kHz would fold to 5 kHz at 16 kHz without the low-pass.
        val out = Resample.to16k(tone(11_000.0, 24_000, 0.5), 24_000)
        assertTrue("left ${rms(out, 500, out.size - 500)}", rms(out, 500, out.size - 500) < 300)
    }

    @Test
    fun theSameRateIsACopy() {
        val s = tone(300.0, 16_000, 0.1)
        assertTrue(Resample.to16k(s, 16_000).contentEquals(s))
    }

    @Test
    fun aStereoWavIsMixedToMonoAndAStreamingSizeIsTolerated() {
        val s = tone(500.0, 22_050, 0.2)
        val read = PcmWav.read(wav(s, 22_050, channels = 2, dataSize = 0x7FFFFFFF))
        assertEquals(22_050, read.rateHz)
        assertEquals(s.size, read.samples.size)
        assertTrue(abs(read.samples[100] - s[100]) <= 1)
    }

    @Test
    fun anythingButSixteenBitPcmIsRefused() {
        try {
            PcmWav.read(wav(ShortArray(10), 22_050, 1, bits = 8))
            fail("8-bit read")
        } catch (e: WavFormatException) {
            // Expected.
        }
        try {
            PcmWav.read("not a wav at all".toByteArray())
            fail("garbage read")
        } catch (e: WavFormatException) {
            // Expected.
        }
    }
}
