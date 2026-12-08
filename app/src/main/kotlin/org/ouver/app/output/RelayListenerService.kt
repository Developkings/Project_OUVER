package org.ouver.app.output

import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.ouver.app.AppGraph
import org.ouver.core.device.LinkState
import org.ouver.core.output.NotificationRelay
import org.ouver.core.output.PostedNotification
import org.ouver.core.text.DisplayProfile

/**
 * Notification relay: shows notifications of the apps the user chose on the Ouver display. Off by
 * default. Android binds this service only after the user allows notification access in its settings.
 * Nothing is stored and nothing is logged (docs/rules.md, rule 3): a notification goes to the display,
 * then it is gone.
 */
class RelayListenerService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val posted = sbn?.let { read(this, it) } ?: return
        val settings = AppGraph.settings(this).relay.value
        if (!settings.enabled) return
        val devices = AppGraph.devices(this)
        val info = (devices.state.value as? LinkState.Connected)?.info ?: return
        if (!info.hasDisplay) return
        val page = NotificationRelay.pageFor(posted, settings, packageName, DisplayProfile(info.columns, info.rows)) ?: return
        scope.launch { devices.send(page) }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /** True when the user allowed notification access for this app in Android's settings. */
        fun hasAccess(context: Context): Boolean =
            context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

        /**
         * The parts of [sbn] the relay reads. Any of the texts may be missing, and the extras themselves
         * may be absent; a notification with none of them gives one with no text, which is not relayed.
         */
        fun read(context: Context, sbn: StatusBarNotification): PostedNotification? {
            val n = sbn.notification ?: return null
            val extras = n.extras
            return PostedNotification(
                packageName = sbn.packageName ?: return null,
                appName = appName(context.packageManager, sbn.packageName),
                title = extras?.getCharSequence(Notification.EXTRA_TITLE),
                text = extras?.getCharSequence(Notification.EXTRA_TEXT),
                bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT),
                ticker = n.tickerText,
                ongoing = sbn.isOngoing,
                groupSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            )
        }

        fun appName(pm: PackageManager, pkg: String): String =
            try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (e: PackageManager.NameNotFoundException) {
                pkg
            }
    }
}
