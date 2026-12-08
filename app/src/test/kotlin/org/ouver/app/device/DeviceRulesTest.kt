package org.ouver.app.device

import android.Manifest
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceRulesTest {

    @Test
    fun android12AndLaterAskForNearbyDevicesNeverLocation() {
        for (sdk in listOf(31, 33, 36)) {
            assertEquals(listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT), BlePermissions.forSearch(sdk))
            assertEquals(listOf(Manifest.permission.BLUETOOTH_CONNECT), BlePermissions.forConnect(sdk))
        }
    }

    @Test
    fun android11AndOlderScanWithLocationAndConnectWithoutAsking() {
        for (sdk in listOf(26, 29, 30)) {
            assertEquals(listOf(Manifest.permission.ACCESS_FINE_LOCATION), BlePermissions.forSearch(sdk))
            assertEquals(emptyList<String>(), BlePermissions.forConnect(sdk))
        }
    }

    @Test
    fun missingListsOnlyWhatIsNotGranted() {
        val needed = BlePermissions.forSearch(34)
        assertEquals(needed, BlePermissions.missing(needed) { false })
        assertEquals(emptyList<String>(), BlePermissions.missing(needed) { true })
        assertEquals(listOf(Manifest.permission.BLUETOOTH_CONNECT), BlePermissions.missing(needed) { it == Manifest.permission.BLUETOOTH_SCAN })
    }

    @Test
    fun signalBandsFollowTheThresholds() {
        assertEquals(Signal.CLOSE, Signals.of(-40))
        assertEquals(Signal.CLOSE, Signals.of(Signals.CLOSE_DBM))
        assertEquals(Signal.IN_RANGE, Signals.of(Signals.CLOSE_DBM - 1))
        assertEquals(Signal.IN_RANGE, Signals.of(Signals.FAR_DBM))
        assertEquals(Signal.FAR, Signals.of(Signals.FAR_DBM - 1))
    }

    @Test
    fun mergeUpdatesInPlaceKeepsTheNameAndPutsCloseDevicesFirst() {
        val far = FoundDevice("AA:00:00:00:00:01", "Ouver", -90)
        val near = FoundDevice("AA:00:00:00:00:02", "Ouver", -50)
        var list = Signals.merge(emptyList(), far)
        list = Signals.merge(list, near)
        assertEquals(listOf(near, far), list)
        // A later advertisement without a name keeps the one seen before, and is not added twice.
        list = Signals.merge(list, far.copy(name = null, rssi = -70))
        assertEquals(listOf(near, far.copy(rssi = -70)), list)
        // Within one band the order holds, so rows do not jump while the user reaches for one.
        list = Signals.merge(list, near.copy(rssi = -59))
        assertEquals(listOf("AA:00:00:00:00:02", "AA:00:00:00:00:01"), list.map { it.address })
    }
}
