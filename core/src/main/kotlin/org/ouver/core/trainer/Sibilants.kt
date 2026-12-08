package org.ouver.core.trainer

import kotlin.math.sqrt

/**
 * The user's own s and sh: the hiss peak of each, in Hz. The fixed boundary of research §10
 * (3.5 kHz) fits lower voices only; higher voices put both sounds higher, so the split between the
 * two is taken from the user's own takes.
 */
data class SibilantCalibration(val sPeakHz: Double, val shPeakHz: Double) {
    /** Halfway between the two peaks on a log scale, where equal ratios sound equally far apart. */
    val boundaryHz: Double get() = sqrt(sPeakHz * shPeakHz)

    companion object {
        /** Plausible hiss peaks (the analysis looks between 1.5 and 7.8 kHz); anything else stored is damage. */
        fun isPlausible(s: Double, sh: Double): Boolean = s in 1500.0..8000.0 && sh in 1500.0..8000.0 && s > sh
    }
}

/** Builds a [SibilantCalibration] from the hiss peaks of the user's s and sh takes. */
object SibilantCalibrator {
    /** s must peak at least this many times higher than sh, or the two cannot be told apart. */
    const val MIN_RATIO = 1.1

    sealed interface Result {
        data class Ok(val calibration: SibilantCalibration) : Result
        /** No usable take of these sounds ("s", "sh"); the message names them. */
        data class Missing(val missing: List<String>) : Result
        /** The two sounded alike, or sh came out higher than s: the user records them again. */
        data object TooClose : Result
    }

    fun calibrate(sPeaks: List<Double>, shPeaks: List<Double>): Result {
        val missing = listOfNotNull("s".takeIf { sPeaks.isEmpty() }, "sh".takeIf { shPeaks.isEmpty() })
        if (missing.isNotEmpty()) return Result.Missing(missing)
        val s = AttemptAnalyzer.median(sPeaks)
        val sh = AttemptAnalyzer.median(shPeaks)
        if (s < sh * MIN_RATIO) return Result.TooClose
        return Result.Ok(SibilantCalibration(s, sh))
    }
}
