package org.ouver.app.settings

import android.content.Context

/** Release builds have no debug rows in Settings; the debug build's version lists the recording test. */
object DebugSettings {
    @Suppress("UNUSED_PARAMETER")
    fun entry(context: Context): DebugEntry? = null
}
