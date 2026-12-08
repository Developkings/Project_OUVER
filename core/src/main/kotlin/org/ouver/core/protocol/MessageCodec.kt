package org.ouver.core.protocol

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.text.BreakIterator

/** The result of decoding a payload or a packet: a message, or why it was refused. Never an exception. */
sealed interface Decoded {
    data class Ok(val message: Message) : Decoded
    data class Bad(val reason: RefuseReason) : Decoded
}

/** Turns messages into payload bytes and back (docs/protocol.md, sections 5 to 7). */
object MessageCodec {

    /**
     * The payload of [message]. Text is cleaned so the bytes are always valid: control characters in
     * lines become spaces, and a label longer than [Protocol.MAX_LABEL_BYTES] is cut at a character
     * boundary. Throws [IllegalArgumentException] only when the payload is longer than
     * [Protocol.MAX_PAYLOAD] or a number is out of its field's range.
     */
    fun encode(message: Message): ByteArray {
        val bytes = when (message) {
            is Page -> encodePage(message)
            Clear -> ByteArray(0)
            is Mode -> byteArrayOf(message.mic.code.toByte(), (if (message.keepDisplayOn) 1 else 0).toByte())
            is Speech -> byteArrayOf((if (message.started) 1 else 0).toByte())
            is Key -> byteArrayOf(message.source.code.toByte(), u8(message.code), message.action.code.toByte())
            is Refused -> byteArrayOf(u8(message.refusedType), u8(message.refusedId), message.reason.code.toByte())
            is Audio -> encodeAudio(message)
            is DeviceInfo -> encodeInfo(message)
        }
        require(bytes.size <= Protocol.MAX_PAYLOAD) { "payload of ${bytes.size} bytes" }
        return bytes
    }

    /** Decodes the payload of a message of [type]. */
    fun decode(type: Int, payload: ByteArray): Decoded = try {
        when (type) {
            MessageType.PAGE -> decodePage(payload)
            MessageType.CLEAR -> Decoded.Ok(Clear)
            MessageType.MODE -> need(payload, 2) {
                val mic = MicMode.fromCode(it[0].u()) ?: return bad()
                Decoded.Ok(Mode(mic, it[1].u() and 1 != 0))
            }
            MessageType.SPEECH -> need(payload, 1) {
                when (it[0].u()) {
                    0 -> Decoded.Ok(Speech(false))
                    1 -> Decoded.Ok(Speech(true))
                    else -> bad()
                }
            }
            MessageType.KEY -> need(payload, 3) {
                val source = KeySource.fromCode(it[0].u()) ?: return bad()
                val action = KeyAction.fromCode(it[2].u()) ?: return bad()
                Decoded.Ok(Key(source, it[1].u(), action))
            }
            MessageType.REFUSED -> need(payload, 3) {
                val reason = RefuseReason.fromCode(it[2].u()) ?: return bad()
                Decoded.Ok(Refused(it[0].u(), it[1].u(), reason))
            }
            MessageType.AUDIO -> decodeAudio(payload)
            MessageType.INFO -> decodeInfo(payload)
            else -> Decoded.Bad(RefuseReason.UNKNOWN_TYPE)
        }
    } catch (_: IndexOutOfBoundsException) {
        // A length field that points past the end: the payload is damaged, never a crash.
        bad()
    }

    /** Battery Level of the standard Battery service: one byte, 0 to 100. Null for a damaged value. */
    fun decodeBattery(value: ByteArray): Int? = value.firstOrNull()?.u()?.takeIf { value.size == 1 && it <= 100 }

    fun encodeBattery(percent: Int): ByteArray {
        require(percent in 0..100) { "battery $percent" }
        return byteArrayOf(percent.toByte())
    }

    // --- PAGE ---

    private fun encodePage(page: Page): ByteArray {
        val label = Utf8.cut(page.label.cleaned(), Protocol.MAX_LABEL_BYTES).toByteArray(Charsets.UTF_8)
        val text = buildString { page.lines.forEach { append(it.cleaned()).append('\n') } }.toByteArray(Charsets.UTF_8)
        return byteArrayOf(page.kind.code.toByte(), (if (page.more) 1 else 0).toByte(), label.size.toByte()) + label + text
    }

    private fun decodePage(payload: ByteArray): Decoded = need(payload, 3) {
        val kind = PageKind.fromCode(it[0].u()) ?: return bad()
        val labelLength = it[2].u()
        if (labelLength > Protocol.MAX_LABEL_BYTES || 3 + labelLength > it.size) return bad()
        val label = Utf8.decodeStrict(it, 3, labelLength) ?: return bad()
        val text = Utf8.decodeStrict(it, 3 + labelLength, it.size - 3 - labelLength) ?: return bad()
        // Every line ends with a newline, so the text is empty or ends with one.
        if (text.isNotEmpty() && !text.endsWith('\n')) return bad()
        val lines = if (text.isEmpty()) emptyList() else text.dropLast(1).split('\n')
        if (lines.any { line -> line.any { c -> c < ' ' } } || label.any { c -> c < ' ' }) return bad()
        Decoded.Ok(Page(lines, kind, label, it[1].u() and 1 != 0))
    }

    // --- AUDIO ---

    private const val AUDIO_HEADER = 8

    private fun encodeAudio(audio: Audio): ByteArray {
        require(audio.stepIndex in 0..Audio.MAX_STEP_INDEX) { "step index" }
        require(audio.predictor in Short.MIN_VALUE..Short.MAX_VALUE) { "predictor" }
        require(audio.codes.size == (audio.sampleCount + 1) / 2) { "codes do not match the sample count" }
        val buffer = ByteBuffer.allocate(AUDIO_HEADER + audio.codes.size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        buffer.putShort(audio.sequence.toShort()).put(Audio.CODEC_IMA_ADPCM.toByte())
            .putShort(audio.predictor.toShort()).put(audio.stepIndex.toByte())
            .putShort(audio.sampleCount.toShort()).put(audio.codes)
        return buffer.array()
    }

    private fun decodeAudio(payload: ByteArray): Decoded = need(payload, AUDIO_HEADER) {
        if (it[2].u() != Audio.CODEC_IMA_ADPCM) return bad()
        val stepIndex = it[5].u()
        val sampleCount = it.u16(6)
        if (stepIndex > Audio.MAX_STEP_INDEX || it.size != AUDIO_HEADER + (sampleCount + 1) / 2) return bad()
        Decoded.Ok(Audio(it.u16(0), it.u16(3).toShort().toInt(), stepIndex, sampleCount, it.copyOfRange(AUDIO_HEADER, it.size)))
    }

    // --- INFO ---

    private fun encodeInfo(info: DeviceInfo): ByteArray = byteArrayOf(
        info.kind.code.toByte(), u8(info.firmware.first), u8(info.firmware.second), u8(info.firmware.third),
        u8(info.columns), u8(info.rows),
        u8(info.widthPx and 0xFF), u8(info.widthPx shr 8), u8(info.heightPx and 0xFF), u8(info.heightPx shr 8),
        u8(info.features),
    )

    private fun decodeInfo(payload: ByteArray): Decoded = need(payload, 11) {
        val kind = DeviceKind.fromCode(it[0].u()) ?: return bad()
        Decoded.Ok(DeviceInfo(kind, Triple(it[1].u(), it[2].u(), it[3].u()), it[4].u(), it[5].u(), it.u16(6), it.u16(8), it[10].u()))
    }

    // --- helpers ---

    private inline fun need(payload: ByteArray, size: Int, decode: (ByteArray) -> Decoded): Decoded =
        if (payload.size < size) bad() else decode(payload)

    private fun bad() = Decoded.Bad(RefuseReason.BAD_PAYLOAD)

    private fun u8(value: Int): Byte {
        require(value in 0..255) { "byte value $value" }
        return value.toByte()
    }

    private fun String.cleaned() = map { if (it < ' ') ' ' else it }.joinToString("")
}

internal fun Byte.u() = toInt() and 0xFF

internal fun ByteArray.u16(at: Int) = this[at].u() or (this[at + 1].u() shl 8)

/** UTF-8 helpers that never split a character (docs/rules.md, rule 2). */
object Utf8 {
    /** [text] cut to at most [maxBytes] bytes of UTF-8, at a user-perceived character boundary. */
    fun cut(text: String, maxBytes: Int): String {
        if (text.toByteArray(Charsets.UTF_8).size <= maxBytes) return text
        val breaks = BreakIterator.getCharacterInstance().apply { setText(text) }
        var end = 0
        var next = breaks.next()
        while (next != BreakIterator.DONE && text.substring(0, next).toByteArray(Charsets.UTF_8).size <= maxBytes) {
            end = next
            next = breaks.next()
        }
        return text.substring(0, end)
    }

    /** The text in [bytes] from [offset], or null when it is not valid UTF-8. */
    fun decodeStrict(bytes: ByteArray, offset: Int, length: Int): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes, offset, length))
            .toString()
    } catch (_: CharacterCodingException) {
        null
    }
}
