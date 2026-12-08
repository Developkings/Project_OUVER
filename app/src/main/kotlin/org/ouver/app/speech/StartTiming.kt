package org.ouver.app.speech

import android.os.SystemClock
import android.util.Log

/**
 * Timing of a caption start (M09e item 1): how long each step from the user's tap to the first
 * result takes. Only step names and milliseconds reach the log, never speech (docs/rules.md 3).
 * Read with `adb logcat -s OuverStart`.
 */
object StartTiming {
    const val TAG = "OuverStart"

    @Volatile
    private var t0 = 0L

    /** The user asked for captions at [at] (elapsed realtime): the clock starts there. */
    fun begin(at: Long = SystemClock.elapsedRealtime()) {
        t0 = at
        mark("start")
    }

    /** Runs the background model load [load] and logs how long it took, as "preload N ms". */
    fun preload(load: () -> Unit) {
        val at = SystemClock.elapsedRealtime()
        load()
        Log.i(TAG, "preload ${SystemClock.elapsedRealtime() - at} ms")
    }

    /** A step was reached, in milliseconds since [begin]. */
    fun mark(step: String) {
        val start = t0
        if (start == 0L) return
        Log.i(TAG, "$step ${SystemClock.elapsedRealtime() - start} ms")
    }
}
