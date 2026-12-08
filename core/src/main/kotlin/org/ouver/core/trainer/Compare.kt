package org.ouver.core.trainer

import org.ouver.core.signal.Dtw

/**
 * One 5 ms step of a take as the comparison strips draw it (M09d). Built only from measures the
 * trainer already has, so pitch is never part of it.
 *
 * @property loud loudness from the take's own peak down [Strips.RANGE_DB] below it, 0..1.
 * @property voiced the voice is on.
 * @property hiss the share of energy above 2 kHz where there is a hiss, else 0; 0..1.
 */
data class StripPoint(val loud: Double, val voiced: Boolean, val hiss: Double)

/**
 * A take ready to be compared: its points from just before the first sound to just after the last,
 * the index where its vowel starts (null with no vowel), and the vowel itself.
 */
data class TakeStrip(val points: List<StripPoint>, val vowelStart: Int?, val vowel: VowelPoint?, val startMs: Double = 0.0) {
    /** Time in the recording of the point at [index], in ms. */
    fun timeMs(index: Int): Double = startMs + index * FrameAnalyzer.HOP_MS

    val isEmpty: Boolean get() = points.isEmpty()
}

object Strips {
    /** Loudness lane range: the peak at the top, this many dB below it at the bottom. */
    const val RANGE_DB = 40.0
    private const val ACTIVE_ABOVE_FLOOR_DB = 12.0
    private const val HISS_ABOVE_FLOOR_DB = 15.0
    /** Frames kept before the first and after the last sound, so a strip does not start mid-rise. */
    private const val MARGIN = 6

    /** The strip of one take, from its [frames] and the [measures] the trainer made of them. */
    fun of(frames: List<Frame>, measures: AttemptMeasures): TakeStrip {
        if (frames.isEmpty() || !measures.heard) return TakeStrip(emptyList(), null, null)
        val floor = FrameAnalyzer.percentile(frames.map { it.db }, 0.1)
        val highFloor = FrameAnalyzer.percentile(frames.map { it.highDb }, 0.1)
        val active = frames.indices.filter { frames[it].db > floor + ACTIVE_ABOVE_FLOOR_DB && frames[it].db > -65 }
        if (active.isEmpty()) return TakeStrip(emptyList(), null, null)
        val from = maxOf(0, active.first() - MARGIN)
        val to = minOf(frames.size - 1, active.last() + MARGIN)
        val peak = frames.maxOf { it.db }
        val points = (from..to).map { i ->
            val f = frames[i]
            StripPoint(
                loud = ((f.db - peak + RANGE_DB) / RANGE_DB).coerceIn(0.0, 1.0),
                voiced = f.voiced,
                hiss = if (f.highDb > highFloor + HISS_ABOVE_FLOOR_DB) f.hissRatio.coerceIn(0.0, 1.0) else 0.0,
            )
        }
        val vowelStart = measures.vowelStartMs?.let { ms ->
            val i = frames.indexOfFirst { it.timeMs >= ms }
            if (i < 0) null else (i - from).coerceIn(0, points.size - 1)
        }
        return TakeStrip(points, vowelStart, measures.vowel, frames[from].timeMs)
    }

    /** Measures [samples] once and builds their strip from the same frames, so a take is analysed only once. */
    fun analyze(samples: ShortArray): Pair<AttemptMeasures, TakeStrip> {
        val frames = FrameAnalyzer().analyze(samples)
        val measures = AttemptAnalyzer.analyze(Dsp.toDoubles(samples), frames)
        return measures to of(frames, measures)
    }

    /**
     * [strip] of another voice (the model voice) with its vowel carried from that voice's vowel space
     * [from] into the user's [to] (M09d). Without both calibrations the vowel cannot be placed, so it is
     * left out rather than drawn in the wrong place.
     */
    fun mapped(strip: TakeStrip, from: VowelCalibration?, to: VowelCalibration?): TakeStrip {
        val v = strip.vowel ?: return strip
        return strip.copy(vowel = if (from != null && to != null) to.mapFrom(from, v) else null)
    }

    /** The features the alignment compares. Voice and hiss weigh more than loudness, which varies with the room. */
    internal fun features(points: List<StripPoint>): Array<DoubleArray> =
        Array(points.size) { i -> doubleArrayOf(LOUD_WEIGHT * points[i].loud, if (points[i].voiced) 1.0 else 0.0, points[i].hiss) }

    private const val LOUD_WEIGHT = 0.5
}

/** The lane where two takes differ most in the marked stretch. */
enum class Lane { LOUD, VOICE, HISS }

/**
 * Two takes lined up in time.
 *
 * @property a,b the points of each take along the shared, aligned axis (same length): step k of
 *   both shows the moments the alignment matched.
 * @property indexA,indexB for each step of the aligned axis, the index in each take's own strip.
 * @property mark the stretch of the aligned axis where the takes differ most.
 * @property lane the lane that differs most inside [mark].
 * @property more true when take [a] has more of [lane] there than take [b] (more voice, hiss or loudness).
 * @property distance mean frame distance along the alignment: 0 for identical takes.
 */
class Comparison(
    val a: List<StripPoint>,
    val b: List<StripPoint>,
    val indexA: IntArray,
    val indexB: IntArray,
    val mark: IntRange,
    val lane: Lane,
    val more: Boolean,
    val distance: Double,
) {
    val length: Int get() = a.size
}

object TakeComparer {
    /** Length of the marked stretch, in steps of the aligned axis (5 ms each). */
    const val MARK_STEPS = 20

    /** Lines [a] up with [b] by dynamic time warping and marks where they differ most. Null when either is empty. */
    fun compare(a: TakeStrip, b: TakeStrip): Comparison? {
        if (a.isEmpty || b.isEmpty) return null
        val fa = Strips.features(a.points)
        val fb = Strips.features(b.points)
        val path = Dtw.path(fa, fb)
        val d = DoubleArray(path.size) { k -> Dtw.frameDistance(fa[path[k].first], fb[path[k].second]) }
        val w = minOf(MARK_STEPS, path.size)
        // The window with the largest summed distance; prefix sums keep this linear.
        var sum = 0.0
        for (k in 0 until w) sum += d[k]
        var best = sum
        var start = 0
        for (k in w until d.size) {
            sum += d[k] - d[k - w]
            if (sum > best) { best = sum; start = k - w + 1 }
        }
        val mark = start until start + w
        val pa = path.map { a.points[it.first] }
        val pb = path.map { b.points[it.second] }
        val diffs = Lane.entries.associateWith { lane ->
            mark.sumOf { k -> value(pa[k], lane) - value(pb[k], lane) } / w
        }
        val lane = diffs.maxBy { (l, v) -> kotlin.math.abs(v) * weight(l) }.key
        return Comparison(
            a = pa, b = pb,
            indexA = IntArray(path.size) { path[it].first },
            indexB = IntArray(path.size) { path[it].second },
            mark = mark, lane = lane, more = diffs.getValue(lane) > 0,
            distance = d.sum() / d.size,
        )
    }

    private fun value(p: StripPoint, lane: Lane): Double = when (lane) {
        Lane.LOUD -> p.loud
        Lane.VOICE -> if (p.voiced) 1.0 else 0.0
        Lane.HISS -> p.hiss
    }

    // Same weights as the alignment features, so the lane named is the one that drove the mark.
    private fun weight(l: Lane): Double = if (l == Lane.LOUD) 0.5 else 1.0
}
