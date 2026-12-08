package org.ouver.core.signal

import kotlin.math.min
import kotlin.math.sqrt

/**
 * Dynamic time warping between two sequences of feature frames, with Euclidean frame distance and
 * the symmetric steps (i-1, j), (i, j-1), (i-1, j-1).
 */
object Dtw {

    /** Euclidean distance between two frames of the same length. */
    fun frameDistance(a: DoubleArray, b: DoubleArray): Double {
        require(a.size == b.size) { "frames differ in length" }
        var sum = 0.0
        for (i in a.indices) {
            val d = a[i] - b[i]
            sum += d * d
        }
        return sqrt(sum)
    }

    /** The smallest total frame distance along any warping path from the first frames to the last. */
    fun cost(a: Array<DoubleArray>, b: Array<DoubleArray>): Double {
        require(a.isNotEmpty() && b.isNotEmpty()) { "empty sequence" }
        // Two rows are enough: each cell needs only the row above and the cell to its left.
        var prev = DoubleArray(b.size)
        var cur = DoubleArray(b.size)
        for (i in a.indices) {
            for (j in b.indices) {
                val d = frameDistance(a[i], b[j])
                cur[j] = d + when {
                    i == 0 && j == 0 -> 0.0
                    i == 0 -> cur[j - 1]
                    j == 0 -> prev[j]
                    else -> min(prev[j - 1], min(prev[j], cur[j - 1]))
                }
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[b.size - 1]
    }

    /**
     * The warping path of [cost]: index pairs (i, j) from (0, 0) to the last frames, in order.
     * Keeps the whole cost matrix, so it is meant for short takes (a few hundred frames each).
     */
    fun path(a: Array<DoubleArray>, b: Array<DoubleArray>): List<Pair<Int, Int>> {
        require(a.isNotEmpty() && b.isNotEmpty()) { "empty sequence" }
        val n = a.size
        val m = b.size
        val acc = Array(n) { DoubleArray(m) }
        for (i in 0 until n) for (j in 0 until m) {
            val d = frameDistance(a[i], b[j])
            acc[i][j] = d + when {
                i == 0 && j == 0 -> 0.0
                i == 0 -> acc[0][j - 1]
                j == 0 -> acc[i - 1][0]
                else -> min(acc[i - 1][j - 1], min(acc[i - 1][j], acc[i][j - 1]))
            }
        }
        val out = ArrayList<Pair<Int, Int>>(n + m)
        var i = n - 1
        var j = m - 1
        out += i to j
        while (i > 0 || j > 0) {
            when {
                i == 0 -> j--
                j == 0 -> i--
                else -> {
                    val diag = acc[i - 1][j - 1]
                    val up = acc[i - 1][j]
                    val left = acc[i][j - 1]
                    // Ties go to the diagonal, so equal takes give the straight path.
                    if (diag <= up && diag <= left) { i--; j-- } else if (up <= left) i-- else j--
                }
            }
            out += i to j
        }
        out.reverse()
        return out
    }

    /** [cost] divided by the summed lengths, so long and short words compare fairly. */
    fun distance(a: Array<DoubleArray>, b: Array<DoubleArray>): Double = cost(a, b) / (a.size + b.size)
}
