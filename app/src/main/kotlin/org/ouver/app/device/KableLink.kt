package org.ouver.app.device

import com.juul.kable.AndroidPeripheral
import com.juul.kable.Characteristic
import com.juul.kable.Peripheral
import com.juul.kable.State
import com.juul.kable.WriteType
import com.juul.kable.characteristicOf
import com.juul.kable.logs.Logging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import org.ouver.core.device.Channel
import org.ouver.core.device.LinkException
import org.ouver.core.device.PeripheralLink
import org.ouver.core.protocol.Protocol
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * [PeripheralLink] over Kable, for one bonded device at [address]. Every Kable failure becomes a
 * [LinkException], so the connection logic in core sees one kind of error on the phone and in tests.
 */
@OptIn(ExperimentalUuidApi::class)
class KableLink(address: String, scope: CoroutineScope) : PeripheralLink, AutoCloseable {

    private val peripheral: Peripheral = Peripheral(address) {
        // Warnings only: the Data level would print page bytes, which hold captions (docs/rules.md, rule 3).
        logging { level = Logging.Level.Warnings }
        onServicesDiscovered {
            // 247 gives 244-byte packets (docs/protocol.md, section 4). A refusal keeps the default of 23.
            try {
                requestMtu(PREFERRED_MTU)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The link still works with 20-byte packets.
            }
        }
    }

    override val connected: StateFlow<Boolean> =
        peripheral.state.map { it is State.Connected }.stateIn(scope, SharingStarted.Eagerly, false)

    override val packetSize: Int
        get() {
            val mtu = (peripheral as? AndroidPeripheral)?.mtu?.value ?: DEFAULT_MTU
            return (mtu - ATT_HEADER).coerceIn(Protocol.MIN_PACKET, Protocol.PREFERRED_PACKET)
        }

    override suspend fun connect() {
        guard("connect") { peripheral.connect() }
    }

    override suspend fun disconnect() {
        withContext(NonCancellable) {
            try {
                peripheral.disconnect()
            } catch (_: Exception) {
                // Already down.
            }
        }
    }

    override suspend fun read(channel: Channel): ByteArray = guard("read") { peripheral.read(characteristic(channel)) }

    override suspend fun write(channel: Channel, data: ByteArray) {
        guard("write") { peripheral.write(characteristic(channel), data, WriteType.WithResponse) }
    }

    override fun observe(channel: Channel): Flow<ByteArray> =
        peripheral.observe(characteristic(channel)).catch { e ->
            if (e is CancellationException) throw e
            throw LinkException("observe failed", e)
        }

    override fun close() = peripheral.close()

    private suspend fun <T> guard(what: String, block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Messages name the step only, never data.
        throw LinkException("$what failed", e)
    }

    private fun characteristic(channel: Channel): Characteristic = when (channel) {
        Channel.INFO -> ouver(Protocol.INFO)
        Channel.CONTROL -> ouver(Protocol.CONTROL)
        Channel.EVENTS -> ouver(Protocol.EVENTS)
        Channel.AUDIO -> ouver(Protocol.AUDIO)
        Channel.BATTERY -> characteristicOf(Uuid.parse(Protocol.BATTERY_SERVICE), Uuid.parse(Protocol.BATTERY_LEVEL))
    }

    private fun ouver(uuid: String) = characteristicOf(Uuid.parse(Protocol.SERVICE), Uuid.parse(uuid))

    private companion object {
        const val PREFERRED_MTU = 247
        const val DEFAULT_MTU = 23
        const val ATT_HEADER = 3
    }
}
