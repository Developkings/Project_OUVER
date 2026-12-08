package org.ouver.core.output

import org.ouver.core.protocol.Page
import org.ouver.core.protocol.PageKind
import org.ouver.core.protocol.Protocol
import org.ouver.core.protocol.Utf8
import org.ouver.core.text.DisplayProfile
import org.ouver.core.text.TextWrap

/**
 * A notification as the relay sees it. Every text field may be null: Android does not require any of them.
 * Its content is never logged (docs/rules.md, rule 3).
 */
data class PostedNotification(
    val packageName: String,
    val appName: String,
    val title: CharSequence? = null,
    val text: CharSequence? = null,
    val bigText: CharSequence? = null,
    val ticker: CharSequence? = null,
    /** Ongoing ones (music players, running services, our own captions) are status, not news. */
    val ongoing: Boolean = false,
    /** A group summary repeats its children, which arrive on their own. */
    val groupSummary: Boolean = false,
)

/** What the user chose: relay on or off (off by default), and the apps whose notifications go to the display. */
data class RelaySettings(val enabled: Boolean = false, val apps: Set<String> = emptySet())

/** Decides whether a notification goes to the display, and how it looks there. */
object NotificationRelay {

    /**
     * The page that shows [n] on a display of [profile], or null when it is not relayed: relay off,
     * app not chosen, our own notification, ongoing, a group summary, no screen, or nothing to show.
     */
    fun pageFor(n: PostedNotification, settings: RelaySettings, ownPackage: String, profile: DisplayProfile): Page? {
        if (!settings.enabled || n.packageName !in settings.apps || n.packageName == ownPackage) return null
        if (n.ongoing || n.groupSummary || !profile.hasScreen) return null
        val content = content(n) ?: return null
        val pages = TextWrap.pages(content, profile)
        if (pages.isEmpty()) return null
        return Page(
            lines = pages.first(),
            kind = PageKind.NOTIFICATION,
            label = Utf8.cut(TextWrap.clean(n.appName), Protocol.MAX_LABEL_BYTES),
            more = pages.size > 1,
        )
    }

    /** "Title: text", the title or text alone, or the ticker; null when the notification holds no text at all. */
    fun content(n: PostedNotification): String? {
        val title = n.title.clean()
        val body = n.bigText.clean() ?: n.text.clean()
        return when {
            title != null && body != null -> "$title: $body"
            title != null -> title
            body != null -> body
            else -> n.ticker.clean()
        }
    }

    private fun CharSequence?.clean(): String? = this?.toString()?.let(TextWrap::clean)?.takeIf { it.isNotEmpty() }
}
