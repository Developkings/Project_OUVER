package org.ouver.core.output

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.ouver.core.protocol.PageKind
import org.ouver.core.text.DisplayProfile

class NotificationRelayTest {

    private val profile = DisplayProfile(21, 4)
    private val on = RelaySettings(enabled = true, apps = setOf("chat.app"))
    private val own = "org.ouver.app"

    private fun n(
        title: CharSequence? = null,
        text: CharSequence? = null,
        ticker: CharSequence? = null,
        pkg: String = "chat.app",
        bigText: CharSequence? = null,
    ) = PostedNotification(pkg, "Chat", title, text, bigText, ticker)

    @Test
    fun noTickerAndNoTextIsSkippedWithoutACrash() {
        assertNull(NotificationRelay.pageFor(n(), on, own, profile))
        assertNull(NotificationRelay.content(n()))
        // Blank and control-only text counts as none too.
        assertNull(NotificationRelay.pageFor(n(title = " ", text = "\n\t", ticker = ""), on, own, profile))
    }

    @Test
    fun titleAndText() {
        val page = NotificationRelay.pageFor(n(title = "Ana", text = "Chego às 5"), on, own, profile)!!
        assertEquals(listOf("Ana: Chego às 5"), page.lines)
        assertEquals(PageKind.NOTIFICATION, page.kind)
        assertEquals("Chat", page.label)
        assertFalse(page.more)
    }

    @Test
    fun bigTextWinsOverText() {
        assertEquals("Ana: full", NotificationRelay.content(n(title = "Ana", text = "short", bigText = "full")))
    }

    @Test
    fun tickerWhenNothingElse() {
        assertEquals("Ana sent a photo", NotificationRelay.content(n(ticker = "Ana sent a photo")))
        assertEquals("only text", NotificationRelay.content(n(text = "only text", ticker = "t")))
    }

    @Test
    fun offByDefaultAndPerApp() {
        assertNull(NotificationRelay.pageFor(n(text = "x"), RelaySettings(), own, profile))
        assertNull(NotificationRelay.pageFor(n(text = "x", pkg = "other.app"), on, own, profile))
        val ownToo = on.copy(apps = on.apps + own)
        assertNull(NotificationRelay.pageFor(n(text = "x", pkg = own), ownToo, own, profile))
    }

    @Test
    fun ongoingSummaryAndNoScreenAreSkipped() {
        val base = n(text = "x")
        assertNull(NotificationRelay.pageFor(base.copy(ongoing = true), on, own, profile))
        assertNull(NotificationRelay.pageFor(base.copy(groupSummary = true), on, own, profile))
        assertNull(NotificationRelay.pageFor(base, on, own, DisplayProfile(0, 0)))
    }

    @Test
    fun longContentSaysThereIsMore() {
        val page = NotificationRelay.pageFor(n(text = "palavra ".repeat(30)), on, own, profile)!!
        assertEquals(4, page.lines.size)
        assertTrue(page.more)
    }

    @Test
    fun longAppNameIsCutToTheLabelLimit() {
        val longName = PostedNotification("chat.app", "Aplicação de mensagens muito comprida", text = "x")
        val label = NotificationRelay.pageFor(longName, on, own, profile)!!.label
        assertTrue(label.toByteArray(Charsets.UTF_8).size <= 32)
        assertTrue(longName.appName.startsWith(label))
    }
}
