package org.ouver.app.device

import android.Manifest

/**
 * Runtime permissions for Bluetooth. Android 12 (API 31) and later ask for "Nearby devices"
 * (scan and connect, never used for location); Android 8 to 11 need location to scan.
 * Pure, so the rules are unit tested.
 */
object BlePermissions {
    private const val NEARBY_DEVICES_SDK = 31

    /** What searching for and pairing a device needs. */
    fun forSearch(sdk: Int): List<String> =
        if (sdk >= NEARBY_DEVICES_SDK) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    /** What connecting to an already paired device needs. */
    fun forConnect(sdk: Int): List<String> =
        if (sdk >= NEARBY_DEVICES_SDK) listOf(Manifest.permission.BLUETOOTH_CONNECT) else emptyList()

    fun missing(needed: List<String>, granted: (String) -> Boolean): List<String> = needed.filterNot(granted)
}
