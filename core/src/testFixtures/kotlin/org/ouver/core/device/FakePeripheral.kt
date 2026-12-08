package org.ouver.core.device

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.onStart
import org.ouver.core.protocol.DeviceInfo
import org.ouver.core.protocol.DeviceKind
import org.ouver.core.protocol.Message
import org.ouver.core.protocol.MessageCodec
import org.ouver.core.protocol.Packets
import org.ouver.core.protocol.Protocol

/**
 * A pretend Ouver device for tests, standing behind the same [PeripheralLink] the app's Kable link
 * implements. It decodes what the app writes with the real protocol code and records it, as the
 * firmware will. Test content only: it lives in core's test fixtures, never in production code.
 */
class FakePeripheral(
    var info: DeviceInfo = DISPLAY_INFO,
    override var packetSize: Int = Protocol.PREFERRED_PACKET,
) : PeripheralLink {

    private val _connected = MutableStateFlow(false)
    override val connected: StateFlow<Boolean> = _connected.asStateFlow()

    /** Version written into the INFO packet; set another to act as an old or new device. */
    @Volatile var infoVersion = Protocol.VERSION

    /** Connect tries fail until this wall-clock time (ms), as when the device is out of range. */
    @Volatile var unreachableUntilMs = 0L

    /** The link drops after this many more Control writes; -1 for never. Simulates a drop mid-send. */
    @Volatile var dropAfterWrites = -1

    /** Battery percent the device reports, or a raw damaged value in [batteryRaw]. */
    @Volatile var batteryRaw: ByteArray = MessageCodec.encodeBattery(82)

    @Volatile var connectCount = 0
        private set

    private val reassembler = Packets.Reassembler()
    private val lock = Any()
    private val _received = mutableListOf<Message>()
    private val _refused = mutableListOf<Packets.Step.Refused>()
    private val _packets = mutableListOf<ByteArray>()

    /** Messages that arrived whole, in order. */
    val received: List<Message> get() = synchronized(lock) { _received.toList() }

    /** Packets or messages the device refused. */
    val refused: List<Packets.Step.Refused> get() = synchronized(lock) { _refused.toList() }

    /** Every Control packet written, whole or not. */
    val packets: List<ByteArray> get() = synchronized(lock) { _packets.toList() }

    private val notifications = MutableSharedFlow<Pair<Channel, ByteArray>>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    override suspend fun connect() {
        if (System.currentTimeMillis() < unreachableUntilMs) throw LinkException("unreachable")
        synchronized(lock) { reassembler.reset() }
        connectCount++
        _connected.value = true
    }

    override suspend fun disconnect() {
        _connected.value = false
    }

    /** The link drops, as when the device goes out of range or its battery dies. */
    fun drop() {
        synchronized(lock) { reassembler.reset() }
        _connected.value = false
    }

    override suspend fun read(channel: Channel): ByteArray {
        if (!_connected.value) throw LinkException("not connected")
        return when (channel) {
            Channel.INFO -> Packets.split(info, 0, Protocol.MIN_PACKET.coerceAtLeast(packetSize), infoVersion).single()
            Channel.BATTERY -> batteryRaw
            else -> throw LinkException("$channel is not readable")
        }
    }

    override suspend fun write(channel: Channel, data: ByteArray) {
        if (!_connected.value || channel != Channel.CONTROL) throw LinkException("write refused")
        if (data.size > packetSize) throw LinkException("packet longer than the MTU")
        synchronized(lock) {
            if (dropAfterWrites == 0) {
                dropAfterWrites = -1
                reassembler.reset()
                _connected.value = false
                throw LinkException("link lost")
            }
            if (dropAfterWrites > 0) dropAfterWrites--
            _packets += data
            when (val step = reassembler.accept(data)) {
                is Packets.Step.Done -> _received += step.message
                is Packets.Step.Refused -> _refused += step
                Packets.Step.Pending -> Unit
            }
        }
    }

    override fun observe(channel: Channel): Flow<ByteArray> = notifications
        .onStart { if (!_connected.value) throw LinkException("not connected") }
        .takeWhile { _connected.value }
        .filter { it.first == channel }
        .map { it.second }

    /** Sends a notification to the app, as the device would. */
    fun notify(channel: Channel, bytes: ByteArray) {
        notifications.tryEmit(channel to bytes)
    }

    /** Sends [message] on Events as one or more packets. */
    fun sendEvent(message: Message, id: Int = 0, version: Int = Protocol.VERSION) {
        Packets.split(message, id, packetSize, version).forEach { notify(Channel.EVENTS, it) }
    }

    /** Sets the battery level and notifies it. */
    fun setBattery(percent: Int) {
        batteryRaw = MessageCodec.encodeBattery(percent)
        notify(Channel.BATTERY, batteryRaw)
    }

    companion object {
        /** A 128×64 display with 21 columns and 4 rows, a microphone and no keys. */
        val DISPLAY_INFO = DeviceInfo(
            kind = DeviceKind.DISPLAY,
            firmware = Triple(1, 0, 0),
            columns = 21,
            rows = 4,
            widthPx = 128,
            heightPx = 64,
            features = DeviceInfo.FEATURE_DISPLAY or DeviceInfo.FEATURE_MICROPHONE or DeviceInfo.FEATURE_AUDIO_STREAM,
        )
    }
}
