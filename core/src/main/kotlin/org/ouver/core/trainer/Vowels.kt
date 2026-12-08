package org.ouver.core.trainer

import kotlin.math.hypot

/** First and second formant of a vowel, in Hz. */
data class VowelPoint(val f1: Double, val f2: Double) {
    /** On the Bark scale (Traunmüller 1990), where equal steps sound about equally far apart. */
    val bark1: Double get() = bark(f1)
    val bark2: Double get() = bark(f2)

    fun distance(other: VowelPoint): Double = hypot(bark1 - other.bark1, bark2 - other.bark2)

    companion object {
        fun bark(hz: Double): Double = 26.81 * hz / (1960 + hz) - 0.53

        /** The inverse of [bark]. */
        fun hz(bark: Double): Double = 1960 * (bark + 0.53) / (26.28 - bark)

        /** Plausible human values; anything else in stored data is damage. */
        fun isPlausible(f1: Double, f2: Double): Boolean = f1 in 100.0..1400.0 && f2 in 400.0..3800.0 && f2 > f1
    }
}

/** The user's own vowels for one language: the reference for vowel scoring. */
data class VowelCalibration(val language: TrainerLanguage, val points: Map<String, VowelPoint>) {

    /** The nearest calibrated vowel, or null when the attempt is far from all of them. */
    fun classify(point: VowelPoint): String? {
        val (best, d) = points.entries.map { it.key to it.value.distance(point) }.minByOrNull { it.second } ?: return null
        return if (d <= MAX_DISTANCE_BARK) best else null
    }

    /**
     * Where [point] sits in the user's own vowel space, for the live display: x from front (0, like
     * "i") to back (1, like "u"), y from closed (0) to open (1, like "a"). Clamped to 0..1.
     */
    fun position(point: VowelPoint): Pair<Double, Double> {
        val b2 = points.values.map { it.bark2 }
        val b1 = points.values.map { it.bark1 }
        val x = (b2.max() - point.bark2) / (b2.max() - b2.min()).coerceAtLeast(0.1)
        val y = (point.bark1 - b1.min()) / (b1.max() - b1.min()).coerceAtLeast(0.1)
        return x.coerceIn(0.0, 1.0) to y.coerceIn(0.0, 1.0)
    }

    /**
     * The vowel at position ([x], [y]) of this vowel space: the inverse of [position]. Used to carry a
     * model voice's vowel into the user's own space (M09d): its position in the model's space, read
     * back here, lands at the same place relative to the user's own vowels.
     */
    fun at(x: Double, y: Double): VowelPoint {
        val b2 = points.values.map { it.bark2 }
        val b1 = points.values.map { it.bark1 }
        val bark2 = b2.max() - x * (b2.max() - b2.min()).coerceAtLeast(0.1)
        val bark1 = b1.min() + y * (b1.max() - b1.min()).coerceAtLeast(0.1)
        return VowelPoint(VowelPoint.hz(bark1), VowelPoint.hz(bark2))
    }

    /** [point], measured in [from] (another voice's vowels), carried into this space. */
    fun mapFrom(from: VowelCalibration, point: VowelPoint): VowelPoint {
        val (x, y) = from.position(point)
        return at(x, y)
    }

    companion object {
        /** Farther than this from every calibrated vowel is "not one of your vowels". */
        const val MAX_DISTANCE_BARK = 1.6
    }
}

/** Builds a [VowelCalibration] from the user's recordings of the five calibration vowels. */
object VowelCalibrator {
    /** Two calibrated vowels closer than this cannot be told apart, so the calibration is refused. */
    const val MIN_SEPARATION_BARK = 0.5

    sealed interface Result {
        data class Ok(val calibration: VowelCalibration) : Result
        /** Some vowels have no usable take; the message names them. */
        data class TooFew(val missing: List<String>) : Result
        /** Two vowels sounded alike; the user is asked to record them again. */
        data class TooClose(val first: String, val second: String) : Result
    }

    /** [takes] maps a vowel id to the measured points of its takes; a vowel needs one take at least. */
    fun calibrate(language: TrainerLanguage, takes: Map<String, List<VowelPoint>>): Result {
        val missing = SoundInventory.CALIBRATION_VOWELS.filter { takes[it].isNullOrEmpty() }
        if (missing.isNotEmpty()) return Result.TooFew(missing)
        val points = SoundInventory.CALIBRATION_VOWELS.associateWith { v ->
            val list = takes.getValue(v)
            VowelPoint(AttemptAnalyzer.median(list.map { it.f1 }), AttemptAnalyzer.median(list.map { it.f2 }))
        }
        val ids = points.keys.toList()
        for (i in ids.indices) for (j in i + 1 until ids.size) {
            if (points.getValue(ids[i]).distance(points.getValue(ids[j])) < MIN_SEPARATION_BARK) {
                return Result.TooClose(ids[i], ids[j])
            }
        }
        return Result.Ok(VowelCalibration(language, points))
    }
}
