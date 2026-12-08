package org.ouver.app.device

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Bonds with a device through Android's own pairing dialog, where the user types the 6-digit code
 * the display shows (docs/protocol.md, section 3). Only the "Add a device" flow bonds: reconnects
 * never start pairing.
 */
class Bonder(context: Context) {
    private val context = context.applicationContext

    enum class Result { BONDED, REFUSED, TIMED_OUT }

    /** Callers check [BlePermissions.forSearch] first; a withdrawn permission ends as [Result.REFUSED]. */
    @SuppressLint("MissingPermission")
    suspend fun bond(address: String): Result {
        val manager = context.getSystemService(BluetoothManager::class.java)
        val device = try {
            manager?.adapter?.getRemoteDevice(address.uppercase())
        } catch (_: IllegalArgumentException) {
            null
        } ?: return Result.REFUSED
        return try {
            if (device.bondState == BluetoothDevice.BOND_BONDED) return Result.BONDED
            withTimeoutOrNull(PAIRING_WINDOW_MS) {
                bondStates(address).first { state ->
                    // The receiver is in place before the request, so no change is missed.
                    if (state == START) !device.createBond() else state != BluetoothDevice.BOND_BONDING
                }.let { if (it == BluetoothDevice.BOND_BONDED) Result.BONDED else Result.REFUSED }
            } ?: Result.TIMED_OUT
        } catch (_: SecurityException) {
            Result.REFUSED
        }
    }

    /** [START] once registered, then every bond state change of [address]. */
    private fun bondStates(address: String) = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                @Suppress("DEPRECATION")
                val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                if (!device.address.equals(address, ignoreCase = true)) return
                trySend(intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE))
            }
        }
        // Not exported: only the system's own broadcast reaches it, never another app's.
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        trySend(START)
        awaitClose { context.unregisterReceiver(receiver) }
    }

    private companion object {
        const val START = -1

        /** The display accepts pairing for 120 s after its button is held (docs/protocol.md, section 3). */
        const val PAIRING_WINDOW_MS = 120_000L
    }
}
