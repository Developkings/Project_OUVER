package org.ouver.core.device

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** The characteristics the app uses (docs/protocol.md, section 2). */
enum class Channel { INFO, CONTROL, EVENTS, AUDIO, BATTERY }

/**
 * One BLE peripheral as the app sees it. The app's implementation wraps Kable; tests stand a fake
 * peripheral behind the same interface, so [DeviceConnection] runs unchanged against both.
 */
interface PeripheralLink {
    /** True while the link is up and ready for reads and writes. Falls to false when the link drops. */
    val connected: StateFlow<Boolean>

    /** Bytes per packet on this link (ATT MTU − 3). Read it after [connect]. */
    val packetSize: Int

    /** Connects and returns once services are found and the link is bonded and ready. Throws [LinkException] on failure. */
    suspend fun connect()

    /** Ends the link. Never throws. */
    suspend fun disconnect()

    /** Throws [LinkException] when the link is down or the read fails. */
    suspend fun read(channel: Channel): ByteArray

    /** Writes with response. Throws [LinkException] when the link is down or the write fails. */
    suspend fun write(channel: Channel, data: ByteArray)

    /** Notifications of [channel] while collected. Ends or fails when the link drops. */
    fun observe(channel: Channel): Flow<ByteArray>
}

class LinkException(message: String, cause: Throwable? = null) : Exception(message, cause)
