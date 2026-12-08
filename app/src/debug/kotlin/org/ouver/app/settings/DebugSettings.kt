package org.ouver.app.settings

import android.content.Context
import android.content.Intent
import org.ouver.app.R
import org.ouver.app.recording.RecordingActivity

/** Debug builds: Settings lists the recording test (M03), which opens its own screen. */
object DebugSettings {
    fun entry(context: Context): DebugEntry = DebugEntry(
        title = context.getString(R.string.rec_title),
        detail = context.getString(R.string.rec_settings_detail),
        tag = context.getString(R.string.rec_debug),
        open = { context.startActivity(Intent(context, RecordingActivity::class.java)) },
    )
}
