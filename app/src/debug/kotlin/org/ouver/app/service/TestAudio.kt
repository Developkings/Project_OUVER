package org.ouver.app.service

import android.content.Context
import android.content.Intent
import org.ouver.core.audio.WavAudioSource
import org.ouver.core.speech.AudioSource
import java.io.File

/**
 * Debug builds only: plays a WAV file from the app's files folder, looped, instead of the microphone.
 * Used by the screen-off test (e2e/m01-screen-off.sh), because the emulator's microphone hears nothing.
 * The release build has a version of this object that always returns null.
 */
object TestAudio {
    const val EXTRA_TEST_WAV = "org.ouver.app.extra.TEST_WAV"

    /** Plays the file once, so the run ends with it (the M04c voice tests); looped otherwise. */
    const val EXTRA_TEST_WAV_ONCE = "org.ouver.app.extra.TEST_WAV_ONCE"

    fun sourceFor(context: Context, intent: Intent): AudioSource? {
        val name = intent.getStringExtra(EXTRA_TEST_WAV) ?: return null
        // A plain file name inside filesDir, nothing else.
        if (name.contains('/') || name.contains('\\') || name.startsWith(".")) return null
        val file = File(context.filesDir, name)
        if (!file.isFile) return null
        return WavAudioSource(loop = !intent.getBooleanExtra(EXTRA_TEST_WAV_ONCE, false), paced = true) { file.inputStream() }
    }
}
