package org.ouver.core.signal

import kotlin.math.ln

/**
 * Matches a spoken sound against labelled templates: MFCC features of the voiced part, compared by DTW
 * (docs/research.md §11). The recording test measures how well this works on real speakers.
 */
class SoundMatcher(private val mfcc: Mfcc = Mfcc()) {

    /** A labelled set of features, usually one take of one word. */
    class Template(val label: String, val features: Array<DoubleArray>)

    /** A template's label and its DTW distance to the query; smaller is closer. */
    data class Match(val label: String, val distance: Double)

    /**
     * Features for matching: silence at both ends cut by frame energy, then MFCCs with each coefficient's
     * mean removed, so a louder or quieter take of the same word still matches. Empty for silence.
     */
    fun features(samples: ShortArray): Array<DoubleArray> {
        val frames = mfcc.compute(samples)
        if (frames.isEmpty()) return frames
        // c0 is the log frame energy. Frames within 30 dB (ln 1000 ≈ 6.9) of the loudest count as voiced.
        val peak = frames.maxOf { it[0] }
        if (peak <= ln(SILENCE_ENERGY)) return emptyArray()
        val first = frames.indexOfFirst { it[0] >= peak - VOICED_RANGE }
        val last = frames.indexOfLast { it[0] >= peak - VOICED_RANGE }
        val voiced = frames.copyOfRange(first, last + 1)
        val width = voiced[0].size
        val mean = DoubleArray(width)
        for (f in voiced) for (i in 0 until width) mean[i] += f[i] / voiced.size
        return Array(voiced.size) { f -> DoubleArray(width) { i -> voiced[f][i] - mean[i] } }
    }

    /** Every template ranked by distance to [query], closest first. Empty when there is nothing to compare. */
    fun rank(query: Array<DoubleArray>, templates: List<Template>): List<Match> {
        if (query.isEmpty()) return emptyList()
        return templates.filter { it.features.isNotEmpty() }
            .map { Match(it.label, Dtw.distance(query, it.features)) }
            .sortedBy { it.distance }
    }

    companion object {
        const val VOICED_RANGE = 6.9

        /** A frame energy below this is silence, whatever the loudest frame is. */
        const val SILENCE_ENERGY = 1e-6
    }
}
