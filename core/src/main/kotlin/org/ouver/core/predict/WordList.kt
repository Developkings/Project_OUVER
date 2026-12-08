package org.ouver.core.predict

import java.io.InputStream
import java.util.TreeMap

/**
 * A frequency-ordered word list indexed by key sequence. The source is a FrequencyWords file
 * (`word count` per line, most frequent first, CC BY-SA 4.0), read as it ships: the lists are data
 * files and are never merged into code (docs/plan.md, M07 guardrail).
 *
 * Words with a character no key types (digits, symbols) are left out, since T9 could never reach them.
 */
class WordList private constructor(
    private val bySequence: TreeMap<String, List<String>>,
    /** Position of each word in the source file: 0 is the most frequent. */
    private val ranks: Map<String, Int>,
) {

    val size: Int get() = bySequence.values.sumOf { it.size }

    /** Words typed by exactly [keys], most frequent first. */
    fun exact(keys: String): List<String> = bySequence[keys].orEmpty()

    /**
     * Stems for a sequence no whole word matches yet: the first [keys].length letters of the most
     * frequent longer words that start with [keys], at most [limit], most frequent first. This is how
     * T9 shows "bee" while "beer" is still being typed.
     */
    fun stems(keys: String, limit: Int = 3): List<String> {
        if (keys.isEmpty()) return emptyList()
        // Each list is in frequency order; take the best few of each and merge by rank.
        val ranked = ArrayList<Pair<Int, String>>()
        for ((_, words) in bySequence.subMap(keys, true, keys + '￿', false)) {
            for (w in words.take(limit)) ranked.add(rank(w) to w.take(keys.length))
        }
        return ranked.sortedBy { it.first }.map { it.second }.distinct().take(limit)
    }

    private fun rank(word: String) = ranks[word] ?: Int.MAX_VALUE

    fun contains(word: String): Boolean {
        val keys = T9Keys.sequence(word) ?: return false
        return word.lowercase() in exact(keys)
    }

    companion object {
        /** Reads a FrequencyWords stream. Damaged lines are skipped; an empty list is refused. */
        fun read(input: InputStream): WordList {
            val map = TreeMap<String, MutableList<String>>()
            val ranks = HashMap<String, Int>()
            input.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    val word = line.trim().substringBefore(' ').lowercase()
                    if (word.isEmpty() || word in ranks) continue
                    val keys = T9Keys.sequence(word) ?: continue
                    ranks[word] = ranks.size
                    map.getOrPut(keys) { ArrayList(2) }.add(word)
                }
            }
            require(ranks.isNotEmpty()) { "word list holds no words" }
            @Suppress("UNCHECKED_CAST")
            return WordList(map as TreeMap<String, List<String>>, ranks)
        }

        /** Loads [language]'s list shipped in core's resources. */
        fun load(language: SpeakLanguage): WordList {
            val stream = WordList::class.java.getResourceAsStream(language.listResource)
                ?: error("word list ${language.listResource} is missing")
            return stream.use { read(it) }
        }

        fun of(words: List<String>): WordList = read(words.joinToString("\n") { "$it 1" }.byteInputStream())

        /** No words: used while a list loads, or when it could not be read, so multi-tap still works. */
        val EMPTY = WordList(TreeMap(), emptyMap())
    }
}
