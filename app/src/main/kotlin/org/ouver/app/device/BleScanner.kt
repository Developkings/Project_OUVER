package org.ouver.app.device

import com.juul.kable.Scanner
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.ouver.core.protocol.Protocol
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** A device seen while searching. [rssi] is in dBm. */
data class FoundDevice(val address: String, val name: String?, val rssi: Int)

/** How close a found device seems, from its signal strength. */
enum class Signal { CLOSE, IN_RANGE, FAR }

object Signals {
    /** dBm at or above which a device counts as close by (an arm's length on typical phones). */
    const val CLOSE_DBM = -60

    /** dBm below which a device is at the edge of range. */
    const val FAR_DBM = -85

    fun of(rssi: Int): Signal = when {
        rssi >= CLOSE_DBM -> Signal.CLOSE
        rssi >= FAR_DBM -> Signal.IN_RANGE
        else -> Signal.FAR
    }

    /**
     * [found] with [device] added, or its entry updated, strongest signal first. The order is stable for
     * equal signals, so rows do not jump while the user reaches for one.
     */
    fun merge(found: List<FoundDevice>, device: FoundDevice): List<FoundDevice> {
        val rest = found.filterNot { it.address == device.address }
        val kept = found.firstOrNull { it.address == device.address }
        val merged = device.copy(name = device.name ?: kept?.name)
        // Grouped by signal band, not raw dBm, which jitters with every advertisement.
        return (rest + merged).sortedBy { of(it.rssi).ordinal }
    }
}

/** Finds devices that advertise the Ouver service. Needs the nearby-devices permission (see [BlePermissions]). */
@OptIn(ExperimentalUuidApi::class)
class BleScanner {
    fun scan(): Flow<FoundDevice> = Scanner {
        filters { match { services = listOf(Uuid.parse(Protocol.SERVICE)) } }
    }.advertisements.map { FoundDevice(it.address, it.name, it.rssi) }
}
