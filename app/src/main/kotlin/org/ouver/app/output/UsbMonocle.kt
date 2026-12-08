package org.ouver.app.output

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.ouver.core.output.MonocleFormat
import java.io.IOException

/**
 * Finds the old USB cable monocle (an Arduino Nano with a USB-serial chip), asks Android for access,
 * and opens it at the firmware's 9600 baud. Its firmware stays unchanged (docs/plan.md, M04b).
 */
class UsbMonocle(context: Context, private val link: MonocleLink) {
    private val app = context.applicationContext
    private val usb = app.getSystemService(Context.USB_SERVICE) as UsbManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var opening: Job? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_DETACHED -> if (driver() == null) link.detach()
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> refresh()
                ACTION_PERMISSION -> if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) connect()
                    else link.setState(MonocleState.NEEDS_PERMISSION)
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(ACTION_PERMISSION)
        }
        // Not exported: the permission answer comes from the system to our own PendingIntent.
        ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        refresh()
    }

    /** Re-reads what is plugged in: connects when allowed, else shows that access is needed. */
    fun refresh() {
        val driver = driver()
        when {
            driver == null -> link.detach()
            link.state.value == MonocleState.CONNECTED || link.state.value == MonocleState.CONNECTING -> Unit
            usb.hasPermission(driver.device) -> connect()
            else -> link.setState(MonocleState.NEEDS_PERMISSION)
        }
    }

    /** Opens the monocle, asking Android for access first when needed. */
    fun connect() {
        val driver = driver() ?: return link.detach()
        if (!usb.hasPermission(driver.device)) {
            requestPermission(driver.device)
            return
        }
        if (opening?.isActive == true) return
        link.setState(MonocleState.CONNECTING)
        opening = scope.launch {
            try {
                val connection = usb.openDevice(driver.device) ?: throw IOException("open refused")
                val port = driver.ports.first()
                port.open(connection)
                port.setParameters(MonocleFormat.BAUD_RATE, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
                // Opening the port resets the Nano (DTR); its firmware shows a splash for 2 s first.
                delay(BOOT_WAIT_MS)
                link.attach(Port(port))
            } catch (e: Exception) {
                link.detach(if (driver() != null) MonocleState.NEEDS_PERMISSION else MonocleState.NONE)
            }
        }
    }

    fun disconnect() {
        opening?.cancel()
        link.write(MonocleFormat.encode(emptyList()))
        link.detach()
    }

    private fun driver(): UsbSerialDriver? =
        try {
            UsbSerialProber.getDefaultProber().findAllDrivers(usb).firstOrNull()
        } catch (e: Exception) {
            null
        }

    private fun requestPermission(device: UsbDevice) {
        // Mutable on Android 12+: the system adds the grant result to this intent.
        val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val intent = Intent(ACTION_PERMISSION).setPackage(app.packageName)
        usb.requestPermission(device, PendingIntent.getBroadcast(app, 0, intent, flags))
    }

    private class Port(private val port: UsbSerialPort) : SerialPort {
        override fun write(bytes: ByteArray) = port.write(bytes, WRITE_TIMEOUT_MS)
        override fun close() = port.close()
    }

    private companion object {
        const val ACTION_PERMISSION = "org.ouver.app.action.USB_PERMISSION"
        const val BOOT_WAIT_MS = 2_200L
        const val WRITE_TIMEOUT_MS = 500
    }
}
