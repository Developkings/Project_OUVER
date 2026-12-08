package org.ouver.core.predict

/**
 * The words one language offers: the user's learned words first (newest first), then the shipped
 * [WordList] in frequency order. Learned words live in the app's own storage; this class only keeps
 * them in memory, so a lookup never waits on a database.
 */
class Dictionary(val language: SpeakLanguage, private val list: WordList, learned: Collection<String> = emptyList()) {

    private val learned = HashMap<String, ArrayDeque<String>>()

    init {
        // Callers pass the stored words oldest first, so the newest ends up in front.
        for (word in learned) addLearned(word)
    }

    /** Whole words for [keys]: learned ones first, then the list's. */
    fun candidates(keys: String): List<String> {
        val mine = learned[keys].orEmpty()
        if (mine.isEmpty()) return list.exact(keys)
        return (mine + list.exact(keys)).distinct()
    }

    fun stems(keys: String): List<String> = list.stems(keys)

    fun isKnown(word: String): Boolean {
        val lower = word.lowercase()
        val keys = T9Keys.sequence(lower) ?: return false
        return lower in candidates(keys)
    }

    /**
     * Adds [word] when neither the list nor the learned words hold it. Returns the lowercase word that
     * was added, or null when nothing was: a known word, an empty one, or one no key types.
     */
    fun learn(word: String): String? {
        val lower = word.lowercase()
        if (lower.isEmpty() || isKnown(lower)) return null
        if (T9Keys.sequence(lower) == null) return null
        addLearned(lower)
        return lower
    }

    /** Forgets a learned word; the shipped list is never changed. */
    fun forget(word: String) {
        val lower = word.lowercase()
        val keys = T9Keys.sequence(lower) ?: return
        learned[keys]?.remove(lower)
    }

    private fun addLearned(word: String) {
        val keys = T9Keys.sequence(word) ?: return
        val words = learned.getOrPut(keys) { ArrayDeque() }
        words.remove(word)
        words.addFirst(word)
    }
}
