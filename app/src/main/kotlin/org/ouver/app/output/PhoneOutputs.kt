package org.ouver.app.output

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.ouver.app.R
import org.ouver.app.device.DeviceManager
import org.ouver.core.device.LinkState
import org.ouver.core.output.CaptionOutput
import org.ouver.core.output.CaptionPages
import org.ouver.core.output.Shown
import org.ouver.core.protocol.Page
import org.ouver.core.text.DisplayProfile

/** Captions on the paired Ouver display, wrapped here to the profile it reported (devices never wrap). */
class DisplayOutput(private val devices: DeviceManager) : CaptionOutput {
    private var last: Page? = null

    override suspend fun show(shown: Shown) {
        val info = (devices.state.value as? LinkState.Connected)?.info ?: return
        if (!info.hasDisplay) return
        val page = CaptionPages.pageFor(shown.line, DisplayProfile(info.columns, info.rows)) ?: return
        if (page == last && devices.shown.value == page) return
        devices.send(page)
        last = page
    }
}

/**
 * Smartband mode: each settled caption becomes a phone notification, which a paired smartband or watch
 * mirrors. The words are hidden on the lock screen (private visibility with a public version).
 */
class SmartbandOutput(context: Context) : CaptionOutput {
    private val app = context.applicationContext
    private var channelMade = false

    override suspend fun show(shown: Shown) {
        if (!shown.isFinal || shown.text.isBlank()) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        makeChannel()
        val public = NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_listening)
            .setContentTitle(app.getString(R.string.smartband_public_title))
            .build()
        val notification = NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_listening)
            .setContentTitle(app.getString(R.string.smartband_title))
            .setContentText(shown.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(shown.text))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setOnlyAlertOnce(false)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(app).notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            // Permission withdrawn between the check and the post: nothing to show.
        }
    }

    private fun makeChannel() {
        if (channelMade || Build.VERSION.SDK_INT < 26) return
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, app.getString(R.string.smartband_channel), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = app.getString(R.string.smartband_channel_description) },
        )
        channelMade = true
    }

    private companion object {
        const val CHANNEL_ID = "smartband"
        const val NOTIFICATION_ID = 40
    }
}
