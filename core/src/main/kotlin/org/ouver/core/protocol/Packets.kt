package org.ouver.core.protocol

/** Cuts messages into packets and puts them back together (docs/protocol.md, section 4). */
object Packets {
    private const val LAST = 0x80

    /**
     * The packets of [message] with message number [id], each at most [packetSize] bytes.
     * Throws [IllegalArgumentException] for a payload over [Protocol.MAX_PAYLOAD] (see [MessageCodec.encode]).
     */
    fun split(message: Message, id: Int, packetSize: Int, version: Int = Protocol.VERSION): List<ByteArray> {
        require(packetSize in Protocol.MIN_PACKET..512) { "packet size $packetSize" }
        val payload = MessageCodec.encode(message)
        val piece = packetSize - Protocol.HEADER_SIZE
        val count = maxOf(1, (payload.size + piece - 1) / piece)
        require(count <= Protocol.MAX_FRAGMENTS) { "$count fragments" }
        return List(count) { index ->
            val start = index * piece
            val end = minOf(payload.size, start + piece)
            val fragment = index or (if (index == count - 1) LAST else 0)
            byteArrayOf(version.toByte(), message.type.toByte(), (id and 0xFF).toByte(), fragment.toByte()) +
                payload.copyOfRange(start, end)
        }
    }

    /** What one packet did to a [Reassembler]. */
    sealed interface Step {
        /** The packet was a fragment of a message that is not complete yet. */
        data object Pending : Step

        /** A whole message arrived. */
        data class Done(val id: Int, val message: Message) : Step

        /** The packet, or the message it completed, was refused. [type] and [id] are 0 when the header itself was short. */
        data class Refused(val type: Int, val id: Int, val reason: RefuseReason) : Step
    }

    /**
     * Collects the fragments of one sender's messages. Not thread-safe: one receiver feeds it in
     * arrival order. Call [reset] when the link drops, so a half message is never finished later.
     */
    class Reassembler {
        private var type = -1
        private var id = -1
        private var nextIndex = 0
        private val buffer = java.io.ByteArrayOutputStream()

        fun reset() {
            type = -1
            id = -1
            nextIndex = 0
            buffer.reset()
        }

        fun accept(packet: ByteArray): Step {
            if (packet.size < Protocol.HEADER_SIZE) return Step.Refused(0, 0, RefuseReason.DAMAGED).also { reset() }
            val version = packet[0].u()
            val type = packet[1].u()
            val id = packet[2].u()
            val index = packet[3].u() and 0x7F
            val last = packet[3].u() and LAST != 0
            // A packet of another version is refused whole and never read further (section 4).
            if (version != Protocol.VERSION) return Step.Refused(type, id, RefuseReason.WRONG_VERSION).also { reset() }
            if (index == 0) {
                reset()
                this.type = type
                this.id = id
            } else if (type != this.type || id != this.id || index != nextIndex) {
                reset()
                return Step.Refused(type, id, RefuseReason.DAMAGED)
            }
            if (buffer.size() + packet.size - Protocol.HEADER_SIZE > Protocol.MAX_PAYLOAD) {
                reset()
                return Step.Refused(type, id, RefuseReason.TOO_LONG)
            }
            buffer.write(packet, Protocol.HEADER_SIZE, packet.size - Protocol.HEADER_SIZE)
            nextIndex = index + 1
            if (!last) return Step.Pending
            val payload = buffer.toByteArray()
            reset()
            return when (val decoded = MessageCodec.decode(type, payload)) {
                is Decoded.Ok -> Step.Done(id, decoded.message)
                is Decoded.Bad -> Step.Refused(type, id, decoded.reason)
            }
        }
    }

    /** Decodes a message that always travels as a single packet (INFO, AUDIO). */
    fun decodeSingle(packet: ByteArray): Step = Reassembler().run {
        if (packet.size >= Protocol.HEADER_SIZE && packet[3].u() != LAST && packet[0].u() == Protocol.VERSION) {
            Step.Refused(packet[1].u(), packet[2].u(), RefuseReason.DAMAGED)
        } else {
            accept(packet)
        }
    }
}
