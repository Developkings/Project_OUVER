package org.ouver.core.protocol

/**
 * The messages of the Ouver device protocol (docs/protocol.md). Each class mirrors one section of
 * that document; [MessageCodec] turns them into payload bytes and back, and [Packets] cuts payloads
 * into packets.
 */
object Protocol {
    /** The one protocol version this app speaks (docs/protocol.md, section 4). */
    const val VERSION = 1

    const val HEADER_SIZE = 4
    const val MAX_PAYLOAD = 1024
    const val MAX_FRAGMENTS = 128
    const val MAX_LABEL_BYTES = 32

    /** Packet size at the BLE minimum MTU of 23. */
    const val MIN_PACKET = 20

    /** Packet size at the MTU of 247 the app asks for. */
    const val PREFERRED_PACKET = 244

    const val SERVICE = "4f550100-8e4a-4c6e-9b5a-0d0a4f757665"
    const val INFO = "4f550101-8e4a-4c6e-9b5a-0d0a4f757665"
    const val CONTROL = "4f550102-8e4a-4c6e-9b5a-0d0a4f757665"
    const val EVENTS = "4f550103-8e4a-4c6e-9b5a-0d0a4f757665"
    const val AUDIO = "4f550104-8e4a-4c6e-9b5a-0d0a4f757665"
    const val BATTERY_SERVICE = "0000180f-0000-1000-8000-00805f9b34fb"
    const val BATTERY_LEVEL = "00002a19-0000-1000-8000-00805f9b34fb"
}

/** Message type bytes (docs/protocol.md, sections 5 and 6). */
object MessageType {
    const val PAGE = 0x01
    const val CLEAR = 0x02
    const val MODE = 0x03
    const val SPEECH = 0x81
    const val KEY = 0x82
    const val REFUSED = 0x83
    const val AUDIO = 0x90
    const val INFO = 0xA0
}

/** Enum values carry their wire byte; [fromCode] returns null for a byte the protocol does not define. */
interface WireCode {
    val code: Int
}

private inline fun <reified E> codeOf(code: Int): E? where E : Enum<E>, E : WireCode =
    enumValues<E>().firstOrNull { it.code == code }

enum class PageKind(override val code: Int) : WireCode {
    CAPTION(0), NOTIFICATION(1), CANDIDATES(2), STATUS(3);
    companion object { fun fromCode(code: Int) = codeOf<PageKind>(code) }
}

enum class MicMode(override val code: Int) : WireCode {
    OFF(0), DETECT(1), STREAM(2);
    companion object { fun fromCode(code: Int) = codeOf<MicMode>(code) }
}

enum class KeySource(override val code: Int) : WireCode {
    T9(0), CARDKB(1);
    companion object { fun fromCode(code: Int) = codeOf<KeySource>(code) }
}

enum class KeyAction(override val code: Int) : WireCode {
    RELEASED(0), PRESSED(1), HELD(2), REPEAT(3);
    companion object { fun fromCode(code: Int) = codeOf<KeyAction>(code) }
}

enum class DeviceKind(override val code: Int) : WireCode {
    DISPLAY(1), BLA_T9(2), BLA_CARDKB(3);
    companion object { fun fromCode(code: Int) = codeOf<DeviceKind>(code) }
}

enum class RefuseReason(override val code: Int) : WireCode {
    WRONG_VERSION(1), DAMAGED(2), TOO_LONG(3), UNKNOWN_TYPE(4), BAD_PAYLOAD(5), NOT_SUPPORTED(6);
    companion object { fun fromCode(code: Int) = codeOf<RefuseReason>(code) }
}

/** A message of the protocol. [type] is its type byte. */
sealed interface Message {
    val type: Int
}

/**
 * One screenful (section 5.1). [lines] are ready-made: the device never wraps them. Each must hold no
 * newline or other control character; the codec adds the newline after every line (rule 1).
 * [label] is the speaker's or app's name, at most [Protocol.MAX_LABEL_BYTES] bytes of UTF-8.
 */
data class Page(
    val lines: List<String>,
    val kind: PageKind = PageKind.CAPTION,
    val label: String = "",
    val more: Boolean = false,
) : Message {
    override val type get() = MessageType.PAGE
}

data object Clear : Message {
    override val type get() = MessageType.CLEAR
}

data class Mode(val mic: MicMode, val keepDisplayOn: Boolean = false) : Message {
    override val type get() = MessageType.MODE
}

data class Speech(val started: Boolean) : Message {
    override val type get() = MessageType.SPEECH
}

data class Key(val source: KeySource, val code: Int, val action: KeyAction) : Message {
    override val type get() = MessageType.KEY
}

data class Refused(val refusedType: Int, val refusedId: Int, val reason: RefuseReason) : Message {
    override val type get() = MessageType.REFUSED
}

/** One IMA ADPCM block (section 6.3). [codes] holds the 4-bit codes, two per byte, low nibble first. */
class Audio(
    val sequence: Int,
    val predictor: Int,
    val stepIndex: Int,
    val sampleCount: Int,
    val codes: ByteArray,
) : Message {
    override val type get() = MessageType.AUDIO

    override fun equals(other: Any?) = other is Audio && sequence == other.sequence &&
        predictor == other.predictor && stepIndex == other.stepIndex &&
        sampleCount == other.sampleCount && codes.contentEquals(other.codes)

    override fun hashCode() = 31 * sequence + codes.contentHashCode()

    companion object {
        const val CODEC_IMA_ADPCM = 1
        const val MAX_STEP_INDEX = 88
    }
}

/** What a device is and can do (section 6.4). [columns] and [rows] are its display profile. */
data class DeviceInfo(
    val kind: DeviceKind,
    val firmware: Triple<Int, Int, Int>,
    val columns: Int,
    val rows: Int,
    val widthPx: Int,
    val heightPx: Int,
    val features: Int,
) : Message {
    override val type get() = MessageType.INFO

    val hasDisplay get() = features and FEATURE_DISPLAY != 0
    val hasMicrophone get() = features and FEATURE_MICROPHONE != 0
    val hasKeys get() = features and FEATURE_KEYS != 0

    companion object {
        const val FEATURE_DISPLAY = 1
        const val FEATURE_MICROPHONE = 2
        const val FEATURE_KEYS = 4
        const val FEATURE_AUDIO_STREAM = 8
    }
}
