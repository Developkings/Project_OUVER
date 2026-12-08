package org.ouver.core.history

/**
 * One settled caption as kept in the history. [timeMs] is wall-clock time (epoch milliseconds).
 * [speaker] is the encoded speaker label (SpeakerLabel.encode), or null for none.
 */
data class HistoryLine(val id: Long, val timeMs: Long, val text: String, val speaker: String? = null)

/** Lines that belong together: no pause between two of them longer than [HistoryRules.CONVERSATION_GAP_MS]. */
data class Conversation(val lines: List<HistoryLine>) {
    init {
        require(lines.isNotEmpty()) { "a conversation has lines" }
    }

    val startMs get() = lines.first().timeMs
    val endMs get() = lines.last().timeMs
}

/** How the caption history is kept, grouped and searched. Pure rules; the app's Room store applies them. */
object HistoryRules {
    /** History is kept for 7 days, then deleted (user's choice, 2026-12-04). */
    const val KEEP_MS = 7L * 24 * 60 * 60 * 1000

    /** A pause longer than this starts a new conversation. */
    const val CONVERSATION_GAP_MS = 10L * 60 * 1000

    /** Longest search text used; longer input is cut. */
    const val MAX_QUERY = 100

    /** Lines older than this time are deleted. */
    fun cutoff(nowMs: Long): Long = nowMs - KEEP_MS

    /** [lines] (any order) grouped into conversations, oldest first. */
    fun conversations(lines: List<HistoryLine>): List<Conversation> {
        val sorted = lines.sortedWith(compareBy({ it.timeMs }, { it.id }))
        val out = ArrayList<Conversation>()
        var current = ArrayList<HistoryLine>()
        for (line in sorted) {
            if (current.isNotEmpty() && line.timeMs - current.last().timeMs > CONVERSATION_GAP_MS) {
                out.add(Conversation(current))
                current = ArrayList()
            }
            current.add(line)
        }
        if (current.isNotEmpty()) out.add(Conversation(current))
        return out
    }

    /**
     * A SQL LIKE pattern that finds [query] as typed: `%` and `_` in it are matched literally, using
     * [LIKE_ESCAPE] as the escape character. Null for an empty query (no filter).
     */
    fun likePattern(query: String): String? {
        val q = query.trim().take(MAX_QUERY)
        if (q.isEmpty()) return null
        val escaped = buildString {
            for (c in q) {
                if (c == '%' || c == '_' || c == LIKE_ESCAPE) append(LIKE_ESCAPE)
                append(c)
            }
        }
        return "%$escaped%"
    }

    const val LIKE_ESCAPE = '\\'
}
