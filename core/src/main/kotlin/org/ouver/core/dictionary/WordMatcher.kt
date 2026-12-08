package org.ouver.core.dictionary

import org.ouver.core.signal.Dtw
import org.ouver.core.signal.SoundMatcher

/** One taught word or phrase with the audio of its takes (16 kHz mono). Audio is never logged. */
class TaughtWord(val id: Long, val text: String, val takes: List<ShortArray>) {
    override fun toString(): String = "TaughtWord(id=$id, takes=${takes.size})"
}

/** What the dictionary made of one sound. */
sealed interface WordMatch {
    /**
     * One word, clearly. [confidence] runs from 0 (just inside both limits) to 1 (identical to a take);
     * the screens show it as "N% sure" through [percent].
     */
    data class Sure(val id: Long, val text: String, val confidence: Double) : WordMatch {
        val percent: Int get() = (50 + 50 * confidence.coerceIn(0.0, 1.0)).toInt()

        // The word is what the user said: it must never reach a log (docs/rules.md 3).
        override fun toString(): String = "Sure(id=$id, confidence=$confidence)"
    }

    /** A sound, but no word is sure enough. Nothing is shown (M08 guardrail). [closestId] is for the word's own page only. */
    data class Unsure(val closestId: Long?) : WordMatch

    /** Nothing voiced, or no word taught. */
    data object Nothing : WordMatch
}

/** How well a word's own takes would be recognised, from the takes alone (the word page's "Often unsure"). */
data class WordQuality(val oftenUnsure: Boolean, val oddTake: Int?)

/**
 * Matches a spoken sound against the user's own taught words. Behind an interface so the tuning with deaf
 * speakers (T1) can change or replace the method without touching the app.
 */
interface WordMatcher {
    /** Replaces the taught words. Expensive (features of every take); call it when the dictionary changes. */
    fun load(words: List<TaughtWord>)

    fun match(samples: ShortArray): WordMatch

    /** The word's quality, or null when it is not loaded. */
    fun quality(id: Long): WordQuality?
}

/**
 * MFCC and DTW matching ([SoundMatcher], docs/research.md §11) with rejection limits set from the user's
 * own takes, because fixed limits work poorly:
 *
 * - For each word, every take's distance to its nearest other take; the median is the word's spread.
 * - The user's scale is the median spread over all words. A word's limit is [DictionaryRules.ALPHA]
 *   times the mean of its own spread and the user's scale, so one very tight or very loose word does not
 *   decide alone.
 * - A sound is that word only when its distance to the word's nearest take is within the limit, and
 *   clearly closer than any other word ([DictionaryRules.MARGIN]). Anything else is unsure.
 */
class DtwWordMatcher(
    private val sound: SoundMatcher = SoundMatcher(),
    // Settable only so the PC tool can tune them on a separate fixture user (tools/analyze).
    private val alpha: Double = DictionaryRules.ALPHA,
    private val margin: Double = DictionaryRules.MARGIN,
) : WordMatcher {

    /** [index] maps each kept take back to its place in [TaughtWord.takes]; silent takes are left out. */
    private class Loaded(val id: Long, val text: String, val takes: List<Array<DoubleArray>>, val index: List<Int>, var limit: Double = 0.0)

    @Volatile
    private var words: List<Loaded> = emptyList()

    @Volatile
    private var qualities: Map<Long, WordQuality> = emptyMap()

    override fun load(words: List<TaughtWord>) {
        val loaded = words.map { w ->
            val kept = w.takes.mapIndexed { i, s -> i to sound.features(s) }.filter { it.second.isNotEmpty() }
            Loaded(w.id, w.text, kept.map { it.second }, kept.map { it.first })
        }.filter { it.takes.isNotEmpty() }
        val spreads = loaded.associateWith(::spread)
        val known = spreads.values.filterNotNull().sorted()
        val scale = if (known.isEmpty()) 0.0 else known[known.size / 2]
        for (w in loaded) {
            val own = spreads[w] ?: scale
            w.limit = alpha * (own + scale) / 2
        }
        this.words = loaded
        qualities = loaded.associate { it.id to qualityOf(it, loaded) }
    }

    override fun match(samples: ShortArray): WordMatch {
        if (words.isEmpty()) return WordMatch.Nothing
        // A long sentence is not a taught word; matching it would cost time and risk a wrong word.
        if (DictionaryRules.durationMs(samples) > DictionaryRules.MAX_SOUND_MS) return WordMatch.Unsure(null)
        return matchFeatures(sound.features(samples), words, exclude = null)
    }

    override fun quality(id: Long): WordQuality? = qualities[id]

    /**
     * The median distance from a take to its nearest other take, or null with fewer than two takes.
     * The median, not the largest, so one odd take does not loosen its own word's limit.
     */
    private fun spread(w: Loaded): Double? {
        if (w.takes.size < 2) return null
        val nearest = w.takes.indices.map { i -> nearestOther(w, i) }.sorted()
        return nearest[nearest.size / 2]
    }

    private fun nearestOther(w: Loaded, i: Int): Double =
        w.takes.indices.filter { it != i }.minOf { j -> Dtw.distance(w.takes[i], w.takes[j]) }

    /**
     * [exclude] leaves one take of one word out, to ask how that take would fare as a new sound.
     */
    private fun matchFeatures(query: Array<DoubleArray>, words: List<Loaded>, exclude: Pair<Long, Int>?): WordMatch {
        if (query.isEmpty() || words.isEmpty()) return WordMatch.Nothing
        val scored = words.mapNotNull { w ->
            val takes = w.takes.filterIndexed { i, _ -> exclude == null || exclude.first != w.id || exclude.second != i }
            if (takes.isEmpty()) null else w to takes.minOf { Dtw.distance(query, it) }
        }.sortedBy { it.second }
        val (best, distance) = scored.firstOrNull() ?: return WordMatch.Nothing
        if (best.limit <= 0.0 || distance > best.limit) return WordMatch.Unsure(best.id)
        val second = scored.getOrNull(1)?.second
        if (second != null && distance > margin * second) return WordMatch.Unsure(best.id)
        val closeness = 1 - distance / best.limit
        val separation = if (second == null || second <= 0.0) 1.0 else 1 - distance / (margin * second)
        return WordMatch.Sure(best.id, best.text, minOf(closeness, separation))
    }

    /** Each take, left out in turn, is matched as a new sound; a word whose takes often fail is "often unsure". */
    private fun qualityOf(w: Loaded, all: List<Loaded>): WordQuality {
        if (w.takes.size < 2) return WordQuality(oftenUnsure = true, oddTake = null)
        val failed = w.takes.indices.filter { i ->
            val m = matchFeatures(w.takes[i], all, exclude = w.id to i)
            !(m is WordMatch.Sure && m.id == w.id)
        }
        if (failed.isEmpty()) return WordQuality(oftenUnsure = false, oddTake = null)
        // The take furthest from the word's other takes is the one to record again.
        val odd = w.takes.indices.maxBy { i -> nearestOther(w, i) }
        return WordQuality(oftenUnsure = true, oddTake = w.index[odd])
    }
}
