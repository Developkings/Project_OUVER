package org.ouver.app

import android.app.Application
import org.ouver.app.datacopy.DataCopy
import org.ouver.app.settings.AppLanguage

/**
 * The app's process start. Before any activity, service or store opens a file, a data copy load that
 * a closed app cut off is undone here, so the data is never half old and half new (M11).
 */
class OuverApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DataCopy(this).recover()
        // The app language (M12d): after the data copy is settled, as a loaded copy may carry another one.
        AppLanguage.sync(this, AppGraph.settings(this))
    }
}
