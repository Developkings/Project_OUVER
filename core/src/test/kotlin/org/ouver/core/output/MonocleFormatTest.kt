package org.ouver.core.output

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class MonocleFormatTest {

    /** What the legacy firmware shows for [bytes]: it cuts the message at byte 21 and byte 42. */
    private fun firmwareLines(bytes: ByteArray): List<String> {
        val msg = bytes.copyOf(bytes.size - 1) // readStringUntil('\n') drops the newline
        return listOf(0 until minOf(21, msg.size), 21 until minOf(42, msg.size), 42 until minOf(63, msg.size))
            .filter { !it.isEmpty() }
            .map { String(msg.copyOfRange(it.first, it.last + 1), Charsets.UTF_8).trimEnd() }
    }

    @Test
    fun linesArePaddedSoFirmwareCutsFallBetweenThem() {
        val bytes = MonocleFormat.forText("A Inês não sabe que o pão está ótimo")
        assertEquals(0x0A.toByte(), bytes.last())
        assertEquals(listOf("A Inês não sabe que", "o pão está ótimo"), firmwareLines(bytes))
        assertEquals(21 + "o pão está ótimo".toByteArray().size + 1, bytes.size)
    }

    @Test
    fun endsWithARealNewlineNeverSlashN() {
        val text = String(MonocleFormat.forText("one two"), Charsets.UTF_8)
        assertEquals("one two\n", text)
        assertFalse(text.contains("/n"))
    }

    @Test
    fun longTextShowsTheLastThreeLines() {
        val bytes = MonocleFormat.forText("um dois três quatro cinco seis sete oito nove dez onze doze treze catorze")
        val lines = firmwareLines(bytes)
        assertEquals(3, lines.size)
        assertEquals("treze catorze", lines.last())
        // Never past the firmware's 63 bytes, where it would replace the end with "...".
        assertEquals(true, bytes.size - 1 <= 63)
    }

    @Test
    fun emptyIsASpaceSoTheFirmwareClears() {
        assertArrayEquals(byteArrayOf(0x20, 0x0A), MonocleFormat.encode(emptyList()))
        assertArrayEquals(byteArrayOf(0x20, 0x0A), MonocleFormat.forText(""))
    }

    @Test(expected = IllegalArgumentException::class)
    fun lineTooWideIsRefused() {
        MonocleFormat.encode(listOf("ééééééééééé")) // 22 bytes
    }

    @Test(expected = IllegalArgumentException::class)
    fun lineWithNewlineIsRefused() {
        MonocleFormat.encode(listOf("a\nb"))
    }
}
