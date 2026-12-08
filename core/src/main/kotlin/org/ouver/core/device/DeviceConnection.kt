package org.ouver.core.device

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.ouver.core.audio.BoardAudioLink
import org.ouver.core.protocol.Audio
import org.ouver.core.protocol.Clear
import org.ouver.core.protocol.DeviceInfo
import org.ouver.core.protocol.Message
import org.ouver.core.protocol.MessageCodec
import org.ouver.core.protocol.Mode
import org.ouver.core.protocol.Packets
import org.ouver.core.protocol.Page
import org.ouver.core.protocol.RefuseReason
import org.ouver.core.protocol.Refused

/** Where a device link stands. */
sealed interface LinkState {
    data object Disconnected : LinkState
    data object Connecting : LinkState

    /** Up and checked. [battery] is null until the device reports a good value. */
    data class Connected(val info: DeviceInfo, val battery: Int?) : LinkState

    /** The link dropped or could not be made; the next try is number [attempt]. */
    data class Reconnecting(val attempt: Int) : LinkState

    /** Given up until the user acts: the device cannot be talked to. */
    data class Failed(val reason: FailReason) : LinkState
}

enum class FailReason {
    /** The device speaks another protocol version (docs/protocol.md, section 4). */
    NEEDS_UPDATE,

    /** The device's INFO is damaged or names no known device. */
    NOT_OUVER,
}

enum class SendResult { SENT, NOT_CONNECTED, LINK_LOST, TOO_LONG }

/** Waits between reconnect tries (docs/protocol.md, section 8). */
class Backoff(
    private val firstMs: Long = 500,
    private val fastCapMs: Long = 2_000,
    private val fastPeriodMs: Long = 60_000,
    private val slowMs: Long = 10_000,
) {
    /** The wait before try [attempt] (1-based), given [elapsedMs] since the link was lost. */
    fun delayMs(attempt: Int, elapsedMs: Long): Long =
        if (elapsedMs >= fastPeriodMs) slowMs else minOf(fastCapMs, firstMs shl (attempt - 1).coerceIn(0, 10))
}

/**
 * Keeps one device connected and talks the protocol to it. [start] connects and keeps reconnecting
 * after a drop until [stop]; [send] queues messages so one is fully sent before the next starts.
 * After every reconnect the last MODE and the last page (or clear) are sent again, so the device shows
 * the current state.
 *
 * This class logs nothing, so no page text can reach a log (docs/rules.md, rule 3).
 */
class DeviceConnection(
    private val link: PeripheralLink,
    private val scope: CoroutineScope,
    private val backoff: Backoff = Backoff(),
    private val connectTimeoutMs: Long = 10_000,
    private val now: () -> Long = System::currentTimeMillis,
) : BoardAudioLink {
    private val _state = MutableStateFlow<LinkState>(LinkState.Disconnected)
    val state: StateFlow<LinkState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<Message>(extraBufferCapacity = 64)

    /** SPEECH, KEY and REFUSED messages from the device. */
    override val events: SharedFlow<Message> = _events.asSharedFlow()

    // A block that finds the buffer full is dropped: the sequence gap shows it as lost (M06).
    private val _audio = MutableSharedFlow<Audio>(extraBufferCapacity = 128)

    /** AUDIO blocks from a device that streams (docs/protocol.md 6.3), while MODE asks for them. */
    override val audio: SharedFlow<Audio> = _audio.asSharedFlow()

    private val sendLock = Mutex()
    private var nextId = 0
    private var lastMode: Mode? = null
    private var lastScreen: Message? = null
    private var job: Job? = null

    /** Starts connecting; does nothing when already started. */
    fun start() {
        if (job?.isActive == true) return
        job = scope.launch { keepConnected() }
    }

    /** Ends the link for good, until [start] is called again. */
    suspend fun stop() {
        job?.cancel()
        job?.join()
        job = null
        link.disconnect()
        _state.value = LinkState.Disconnected
    }

    /**
     * Sends [message] whole, or reports why not. A page or clear is remembered, as is a mode, and
     * sent again after a reconnect even when this send could not go out.
     */
    override suspend fun send(message: Message): SendResult = sendLock.withLock {
        when (message) {
            is Page, Clear -> lastScreen = message
            is Mode -> lastMode = message
            else -> Unit
        }
        if (_state.value !is LinkState.Connected) return SendResult.NOT_CONNECTED
        sendLocked(message)
    }

    private suspend fun sendLocked(message: Message): SendResult {
        val packets = try {
            Packets.split(message, nextId, link.packetSize)
        } catch (_: IllegalArgumentException) {
            return SendResult.TOO_LONG
        }
        nextId = (nextId + 1) and 0xFF
        return try {
            packets.forEach { link.write(Channel.CONTROL, it) }
            SendResult.SENT
        } catch (_: LinkException) {
            // The device drops a half message by itself; the connect loop notices the drop.
            SendResult.LINK_LOST
        }
    }

    private suspend fun keepConnected() {
        var attempt = 0
        var lostAt = now()
        while (true) {
            if (attempt > 0) {
                _state.value = LinkState.Reconnecting(attempt)
                delay(backoff.delayMs(attempt, now() - lostAt))
            } else {
                _state.value = LinkState.Connecting
            }
            val failure = try {
                withTimeout(connectTimeoutMs) { link.connect() }
                session()
            } catch (_: TimeoutCancellationException) {
                null
            } catch (_: LinkException) {
                null
            }
            val wasConnected = _state.value is LinkState.Connected
            link.disconnect()
            if (failure != null) {
                _state.value = LinkState.Failed(failure)
                return
            }
            if (wasConnected) {
                // A fresh drop: start the waits again from the shortest.
                attempt = 1
                lostAt = now()
            } else {
                attempt++
            }
        }
    }

    /** Runs one connected session. Returns a reason to give up, or null when the link dropped. */
    private suspend fun session(): FailReason? = coroutineScope {
        val info = when (val step = Packets.decodeSingle(link.read(Channel.INFO))) {
            is Packets.Step.Done -> step.message as? DeviceInfo ?: return@coroutineScope FailReason.NOT_OUVER
            is Packets.Step.Refused ->
                return@coroutineScope if (step.reason == RefuseReason.WRONG_VERSION) FailReason.NEEDS_UPDATE else FailReason.NOT_OUVER
            Packets.Step.Pending -> return@coroutineScope FailReason.NOT_OUVER
        }
        val battery = try {
            MessageCodec.decodeBattery(link.read(Channel.BATTERY))
        } catch (_: LinkException) {
            null
        }
        val end = CompletableDeferred<FailReason?>()
        // Undispatched, so every subscription is in place before the state says Connected.
        val watchers = launch(start = CoroutineStart.UNDISPATCHED) {
            launch(start = CoroutineStart.UNDISPATCHED) { watchBattery(link.observe(Channel.BATTERY)) }
            launch(start = CoroutineStart.UNDISPATCHED) { watchEvents(link.observe(Channel.EVENTS)) { end.complete(FailReason.NEEDS_UPDATE) } }
            // Only a device that says it streams has the Audio characteristic to subscribe to.
            if (info.features and DeviceInfo.FEATURE_AUDIO_STREAM != 0) {
                launch(start = CoroutineStart.UNDISPATCHED) { watchAudio(link.observe(Channel.AUDIO)) }
            }
            launch(start = CoroutineStart.UNDISPATCHED) {
                link.connected.first { !it }
                end.complete(null)
            }
        }
        sendLock.withLock {
            _state.value = LinkState.Connected(info, battery)
            lastMode?.let { sendLocked(it) }
            lastScreen?.let { sendLocked(it) }
        }
        val result = end.await()
        watchers.cancel()
        result
    }

    private suspend fun watchBattery(values: Flow<ByteArray>) {
        try {
            values.collect { bytes ->
                val percent = MessageCodec.decodeBattery(bytes) ?: return@collect
                _state.update { if (it is LinkState.Connected) it.copy(battery = percent) else it }
            }
        } catch (_: LinkException) {
            // The link dropped; the session's drop watcher ends it.
        }
    }

    /** Forwards AUDIO blocks. Each is one packet; a damaged one is dropped and counts as lost. */
    private suspend fun watchAudio(packets: Flow<ByteArray>) {
        try {
            packets.collect { packet ->
                val step = Packets.decodeSingle(packet)
                val audio = (step as? Packets.Step.Done)?.message as? Audio ?: return@collect
                _audio.tryEmit(audio)
            }
        } catch (_: LinkException) {
            // As in watchBattery.
        }
    }

    /** Forwards device messages; calls [onWrongVersion] when the device refuses our protocol version. */
    private suspend fun watchEvents(packets: Flow<ByteArray>, onWrongVersion: () -> Unit) {
        val reassembler = Packets.Reassembler()
        try {
            packets.collect { packet ->
                val step = reassembler.accept(packet)
                if (step !is Packets.Step.Done) return@collect // A damaged packet is dropped; the link stays.
                val message = step.message
                if (message is Refused && message.reason == RefuseReason.WRONG_VERSION) onWrongVersion()
                _events.tryEmit(message)
            }
        } catch (_: LinkException) {
            // As in watchBattery.
        }
    }
}
