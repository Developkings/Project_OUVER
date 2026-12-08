package org.ouver.app.device

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.ouver.app.AppGraph
import org.ouver.app.R
import org.ouver.app.ui.MainActivity
import java.io.FileDescriptor
import java.io.PrintWriter

/**
 * Keeps the display link alive with the app in the background or the screen off, as a foreground
 * service of type connectedDevice. It holds no link itself: [DeviceManager] does, and this service
 * stops as soon as the manager keeps no connection. Separate from the caption service, so captions
 * and the display start and stop on their own.
 */
class DeviceService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val devices = AppGraph.devices(this)
        if (intent?.action == ACTION_DISCONNECT) {
            scope.launch { devices.disconnect() }
            return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification(),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0,
            )
        } catch (_: RuntimeException) {
            // Refused without the nearby-devices permission or from the background. The link still
            // runs while the app is open; it just cannot outlive it.
            stopSelf()
            return START_NOT_STICKY
        }
        if (!watching) {
            watching = true
            scope.launch {
                devices.active.first { !it }
                stopSelf()
            }
        }
        // Not restarted by the system: a restart from the background may not start a foreground service.
        return START_NOT_STICKY
    }

    /** `adb shell dumpsys activity service org.ouver.app/.device.DeviceService` for tests: state only, no text. */
    override fun dump(fd: FileDescriptor?, writer: PrintWriter, args: Array<out String>?) {
        val devices = AppGraph.devices(this)
        writer.println("ouver-device active=${devices.active.value} state=${devices.state.value::class.simpleName}")
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(): Notification {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID, getString(R.string.notification_channel_devices), NotificationManager.IMPORTANCE_LOW,
            ).apply { description = getString(R.string.notification_channel_devices_description) }
            manager.createNotificationChannel(channel)
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val disconnect = PendingIntent.getService(
            this, 2, Intent(this, DeviceService::class.java).setAction(ACTION_DISCONNECT), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_device)
            .setContentTitle(getString(R.string.notification_device_title))
            .setContentText(getString(R.string.notification_device_text))
            .setContentIntent(open)
            .addAction(0, getString(R.string.device_disconnect), disconnect)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "devices"
        private const val NOTIFICATION_ID = 2
        private const val ACTION_DISCONNECT = "org.ouver.app.action.DISCONNECT"

        /** Call only while the app is visible, after the manager started a connection. */
        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, DeviceService::class.java))
        }
    }
}
