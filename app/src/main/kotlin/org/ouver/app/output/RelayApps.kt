package org.ouver.app.output

import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import org.ouver.app.ui.RelayApp

/** The apps the relay can be switched on for: every installed app with a launcher icon, except Ouver. */
object RelayApps {
    /** Pixel size the icons are drawn at; the list shows them at 32 dp. */
    private const val ICON_PX = 96

    /** Reads the package manager, so call it off the main thread. Sorted by name, as the user reads them. */
    fun load(context: Context): List<RelayApp> {
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.applicationInfo }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
            .map { info ->
                // An icon that cannot be drawn leaves an empty tile; the app is still listed.
                val icon = runCatching { pm.getApplicationIcon(info).toBitmap(ICON_PX, ICON_PX).asImageBitmap() }.getOrNull()
                RelayApp(info.packageName, pm.getApplicationLabel(info).toString(), icon)
            }
            .sortedBy { it.label.lowercase() }
    }
}
