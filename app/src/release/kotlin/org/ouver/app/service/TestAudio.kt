package org.ouver.app.service

import android.content.Context
import android.content.Intent
import org.ouver.core.speech.AudioSource

/** Release builds always use the microphone. The debug build's version can play a test file instead. */
object TestAudio {
    @Suppress("UNUSED_PARAMETER")
    fun sourceFor(context: Context, intent: Intent): AudioSource? = null
}
