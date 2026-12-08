package org.ouver.core.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ProtocolTest {

    // --- shared vectors (tests/protocol/vectors.tsv) ---

    private data class Vector(val name: String, val packetSize: Int, val packets: List<ByteArray>, val expect: String)

    private val vectors: List<Vector> = File("../tests/protocol/vectors.tsv").readLines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { line ->
            val cols = line.split('\t')
            Vector(cols[0], cols[1].toInt(), cols[2].split(' ').map(::hex), cols[3])
        }

    /** The meaning of every "ok" vector, written out in Kotlin. */
    private val meanings: Map<String, Pair<Int, Message>> = mapOf(
        "page_simple" to (0 to Page(listOf("Hello"))),
        "page_accented" to (5 to Page(listOf("Olá João", "café"), PageKind.CAPTION, "Ana", more = true)),
        "page_notification" to (7 to Page(emptyList(), PageKind.NOTIFICATION, "Mail")),
        "page_fragmented" to (3 to Page(listOf("abcdefghijklmnopqrstuvwxyz"))),
        "clear" to (1 to Clear),
        "mode_detect" to (2 to Mode(MicMode.DETECT, keepDisplayOn = true)),
        "speech_started" to (9 to Speech(true)),
        "key_t9" to (10 to Key(KeySource.T9, '5'.code, KeyAction.PRESSED)),
        "key_cardkb" to (11 to Key(KeySource.CARDKB, 0xB4, KeyAction.HELD)),
        "refused" to (12 to Refused(0x01, 5, RefuseReason.WRONG_VERSION)),
        "audio" to (0 to Audio(258, -2, 10, 3, byteArrayOf(0x21, 0x43))),
        "info" to (0 to DeviceInfo(DeviceKind.DISPLAY, Triple(1, 2, 3), 21, 4, 128, 64, 0x0B)),
    )

    @Test
    fun everyOkVectorDecodesToItsMeaningAndEncodesBackByteForByte() {
        val ok = vectors.filter { it.expect == "ok" }
        assertEquals(meanings.keys, ok.map { it.name }.toSet())
        for (v in ok) {
            val (id, message) = meanings.getValue(v.name)
            assertEquals(v.name, Packets.Step.Done(id, message), feed(v.packets))
            val encoded = Packets.split(message, id, v.packetSize)
            assertEquals(v.name, v.packets.map(::hexOf), encoded.map(::hexOf))
        }
    }

    @Test
    fun everyBadVectorIsRefusedWithItsReasonAndNoException() {
        val bad = vectors.filter { it.expect.startsWith("refused:") }
        assertTrue(bad.size >= 10)
        for (v in bad) {
            val reason = RefuseReason.valueOf(v.expect.removePrefix("refused:"))
            val step = feed(v.packets)
            assertTrue("${v.name}: $step", step is Packets.Step.Refused && step.reason == reason)
        }
    }

    // --- round trips of every message type ---

    private val everyMessage: List<Message> = listOf(
        Page(listOf("Five works.", "I'll bring the tickets"), PageKind.CAPTION, "Ana"),
        Page(listOf("Straße über Ärger", "ñandú", "ça va", "Ünïcødé ✓"), PageKind.NOTIFICATION, "Messages", more = true),
        Page(listOf("tak", "tac"), PageKind.CANDIDATES),
        Page(listOf("Battery low"), PageKind.STATUS),
        Page(emptyList()),
        Clear,
        Mode(MicMode.OFF),
        Mode(MicMode.STREAM, keepDisplayOn = true),
        Speech(false),
        Speech(true),
        Key(KeySource.T9, '#'.code, KeyAction.REPEAT),
        Key(KeySource.CARDKB, 0x0D, KeyAction.RELEASED),
        Refused(0x03, 255, RefuseReason.NOT_SUPPORTED),
        Audio(65535, Short.MIN_VALUE.toInt(), 88, 464, ByteArray(232) { it.toByte() }),
        Audio(0, Short.MAX_VALUE.toInt(), 0, 0, ByteArray(0)),
        DeviceInfo(DeviceKind.BLA_CARDKB, Triple(0, 9, 255), 0, 0, 0, 0, DeviceInfo.FEATURE_KEYS),
    )

    @Test
    fun everyMessageTypeSurvivesARoundTripAtSmallAndLargePackets() {
        val types = everyMessage.map { it.type }.toSet()
        assertEquals(
            setOf(MessageType.PAGE, MessageType.CLEAR, MessageType.MODE, MessageType.SPEECH, MessageType.KEY,
                MessageType.REFUSED, MessageType.AUDIO, MessageType.INFO),
            types,
        )
        for (size in listOf(Protocol.MIN_PACKET, 50, Protocol.PREFERRED_PACKET)) {
            everyMessage.forEachIndexed { id, message ->
                val packets = Packets.split(message, id, size)
                assertTrue(packets.all { it.size <= size })
                assertEquals("$message at $size", Packets.Step.Done(id, message), feed(packets))
            }
        }
    }

    @Test
    fun batteryLevelRoundTripsAndRefusesDamagedValues() {
        for (p in listOf(0, 1, 64, 100)) assertEquals(p, MessageCodec.decodeBattery(MessageCodec.encodeBattery(p)))
        assertEquals(null, MessageCodec.decodeBattery(byteArrayOf(101)))
        assertEquals(null, MessageCodec.decodeBattery(byteArrayOf(-1)))
        assertEquals(null, MessageCodec.decodeBattery(ByteArray(0)))
        assertEquals(null, MessageCodec.decodeBattery(byteArrayOf(50, 0)))
    }

    // --- version and damage ---

    @Test
    fun wrongVersionMessageIsRefusedCleanlyAndTheNextGoodOneStillDecodes() {
        val receiver = Packets.Reassembler()
        // A two-packet message of version 2, then a good one: nothing of the first leaks into the second.
        val newer = Packets.split(Page(listOf("x".repeat(40))), 1, Protocol.MIN_PACKET, version = 2)
        newer.forEach { assertEquals(RefuseReason.WRONG_VERSION, (receiver.accept(it) as Packets.Step.Refused).reason) }
        val good = Packets.split(Page(listOf("hi")), 2, Protocol.MIN_PACKET).single()
        assertEquals(Packets.Step.Done(2, Page(listOf("hi"))), receiver.accept(good))
        // Version 0 and 255 too.
        for (v in listOf(0, 255)) {
            val step = Packets.decodeSingle(Packets.split(Clear, 0, 20, version = v).single())
            assertEquals(Packets.Step.Refused(MessageType.CLEAR, 0, RefuseReason.WRONG_VERSION), step)
        }
    }

    @Test
    fun aNewMessageStartingMidwayDropsTheUnfinishedOne() {
        val receiver = Packets.Reassembler()
        val long = Packets.split(Page(listOf("a".repeat(40))), 1, Protocol.MIN_PACKET)
        assertEquals(Packets.Step.Pending, receiver.accept(long[0]))
        val clear = Packets.split(Clear, 2, Protocol.MIN_PACKET).single()
        assertEquals(Packets.Step.Done(2, Clear), receiver.accept(clear))
        // The rest of the dropped message is refused, not glued onto anything.
        assertTrue(receiver.accept(long[1]) is Packets.Step.Refused)
    }

    @Test
    fun aRepeatedOrForeignFragmentIsRefusedAsDamaged() {
        val packets = Packets.split(Page(listOf("b".repeat(60))), 9, Protocol.MIN_PACKET)
        assertTrue(packets.size >= 3)
        val receiver = Packets.Reassembler()
        receiver.accept(packets[0])
        assertEquals(Packets.Step.Pending, receiver.accept(packets[1]))
        // The same fragment twice.
        assertEquals(RefuseReason.DAMAGED, (receiver.accept(packets[1]) as Packets.Step.Refused).reason)
        // A fragment of another message number.
        val other = packets[1].copyOf().also { it[2] = 8 }
        receiver.accept(packets[0])
        assertEquals(RefuseReason.DAMAGED, (receiver.accept(other) as Packets.Step.Refused).reason)
    }

    @Test
    fun anOversizedMessageIsRefusedBothWays() {
        val receiver = Packets.Reassembler()
        // 1100 bytes of payload, sent as fragments the receiver must refuse once past 1024.
        val payload = ByteArray(1100) { 'a'.code.toByte() }
        val steps = payload.toList().chunked(200).mapIndexed { i, piece ->
            val last = if (i == 5) 0x80 else 0
            receiver.accept(byteArrayOf(1, 1, 3, (i or last).toByte()) + piece.toByteArray())
        }
        assertTrue(steps.any { it is Packets.Step.Refused && it.reason == RefuseReason.TOO_LONG })
        val tooBig = Page(List(60) { "x".repeat(20) })
        assertTrue(runCatching { Packets.split(tooBig, 0, 244) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun randomDamageNeverThrows() {
        val random = java.util.Random(4)
        val good = everyMessage.flatMap { Packets.split(it, 1, 50) }
        repeat(5000) {
            val packet = good[random.nextInt(good.size)].copyOf()
            val cut = packet.copyOf(random.nextInt(packet.size + 1))
            if (cut.isNotEmpty()) cut[random.nextInt(cut.size)] = random.nextInt(256).toByte()
            Packets.Reassembler().accept(cut)
            Packets.decodeSingle(cut)
        }
    }

    // --- text rules ---

    @Test
    fun linesEndWithARealNewlineAndControlCharactersBecomeSpaces() {
        val payload = MessageCodec.encode(Page(listOf("a\tb", "c")))
        val text = payload.copyOfRange(3, payload.size).toString(Charsets.UTF_8)
        assertEquals("a b\nc\n", text)
        assertTrue(!text.contains("/n"))
    }

    @Test
    fun aLongLabelIsCutAtACharacterBoundary() {
        // 31 ASCII bytes, then "é" (2 bytes) would make 33: the cut must drop the whole "é".
        val label = "a".repeat(31) + "é" + "z"
        val payload = MessageCodec.encode(Page(emptyList(), label = label))
        assertEquals(31, payload[2].toInt())
        assertEquals(Packets.Step.Done(0, Page(emptyList(), label = "a".repeat(31))), feed(Packets.split(Page(emptyList(), label = label), 0, 244)))
        // A letter with a combining accent stays whole: "e" + U+0301 is one character.
        assertEquals("a".repeat(30), Utf8.cut("a".repeat(30) + "é", 31))
        assertEquals("a".repeat(30) + "é", Utf8.cut("a".repeat(30) + "é", 33))
    }

    private fun feed(packets: List<ByteArray>): Packets.Step {
        val receiver = Packets.Reassembler()
        var step: Packets.Step = Packets.Step.Pending
        for (p in packets) {
            step = receiver.accept(p)
            if (step is Packets.Step.Refused) return step
        }
        return step
    }

    private fun hex(text: String): ByteArray = ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun hexOf(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
}
