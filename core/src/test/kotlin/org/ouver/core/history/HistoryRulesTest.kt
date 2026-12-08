package org.ouver.core.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HistoryRulesTest {

    private val min = 60_000L

    @Test
    fun gapsLongerThanTenMinutesSplitConversations() {
        val lines = listOf(
            HistoryLine(3, 25 * min, "c"),
            HistoryLine(1, 0, "a"),
            HistoryLine(2, 10 * min, "b"), // exactly 10 min later: same conversation
            HistoryLine(4, 25 * min, "d"),
        )
        val conversations = HistoryRules.conversations(lines)
        assertEquals(listOf(listOf("a", "b"), listOf("c", "d")), conversations.map { c -> c.lines.map { it.text } })
        assertEquals(25 * min, conversations[1].startMs)
    }

    @Test
    fun noLinesNoConversations() {
        assertEquals(emptyList<Conversation>(), HistoryRules.conversations(emptyList()))
    }

    @Test
    fun keepsSevenDays() {
        val now = 100L * 24 * 60 * min
        assertEquals(now - 7L * 24 * 60 * min, HistoryRules.cutoff(now))
    }

    @Test
    fun likePatternEscapesWildcards() {
        assertEquals("%ol\\_á\\%\\\\%", HistoryRules.likePattern(" ol_á%\\ "))
        assertNull(HistoryRules.likePattern("   "))
        assertEquals(HistoryRules.MAX_QUERY + 2, HistoryRules.likePattern("a".repeat(500))!!.length)
    }
}
