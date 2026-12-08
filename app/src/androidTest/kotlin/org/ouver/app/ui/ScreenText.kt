package org.ouver.app.ui

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import org.ouver.app.R
import java.util.Locale

/**
 * Screen tests in a chosen language (M09d-b): the app's screens are shown with the resources of
 * [locale] without changing the phone's language, and every text the screen shows is read back
 * from its semantics, so a test can tell whether any of it is still English.
 */
object ScreenText {
    val PT: Locale = Locale.forLanguageTag("pt-PT")
    val EN: Locale = Locale.ENGLISH

    fun context(base: Context, locale: Locale): Context {
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(locale)
        return base.createConfigurationContext(cfg)
    }

    /** [content] with the resources and configuration of [locale]. */
    @Composable
    fun InLocale(locale: Locale, content: @Composable () -> Unit) {
        val ctx = context(LocalContext.current, locale)
        CompositionLocalProvider(LocalContext provides ctx, LocalConfiguration provides ctx.resources.configuration) { content() }
    }

    /**
     * Sheets and dialogs open in windows of their own, which read the activity's resources rather
     * than [InLocale]: this sets [locale] on the activity's resources too, and returns the undo.
     */
    @Suppress("DEPRECATION")
    fun useLocale(activity: Activity, locale: Locale): () -> Unit {
        val res = activity.resources
        val old = Configuration(res.configuration)
        res.updateConfiguration(Configuration(old).apply { setLocale(locale) }, res.displayMetrics)
        return { res.updateConfiguration(old, res.displayMetrics) }
    }

    /** Every text and content description on screen, dialogs and sheets included (each is a root). */
    fun all(rule: ComposeTestRule): List<String> {
        rule.waitForIdle()
        val out = ArrayList<String>()
        fun walk(n: SemanticsNode) {
            n.config.getOrNull(SemanticsProperties.Text)?.forEach { out += it.text }
            n.config.getOrNull(SemanticsProperties.ContentDescription)?.let { out += it }
            n.config.getOrNull(SemanticsProperties.EditableText)?.let { out += it.text }
            n.children.forEach(::walk)
        }
        rule.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().forEach(::walk)
        return out.filter { it.isNotBlank() }
    }

    /**
     * The English parts of the app's texts that have a different Portuguese text: each string, array
     * item and plural cut at its placeholders, keeping pieces of 6 characters or more that the
     * Portuguese text does not hold too (names, OUVIR and Bluetooth stay out). Practice targets
     * (trainer_ex_, trainer_pw_, trainer_word_) are words in their own language, not app text.
     */
    fun englishOnly(base: Context): Set<String> {
        val en = context(base, EN).resources
        val pt = context(base, PT).resources
        val out = HashSet<String>()
        fun add(name: String, e: String, p: String) {
            if (TARGET.containsMatchIn(name) || e == p) return
            for (piece in e.split(PLACEHOLDER)) {
                val t = piece.trim()
                if (t.length >= 6 && !p.contains(t)) out += t
            }
        }
        for (f in R.string::class.java.fields) {
            val id = f.getInt(null)
            add(f.name, en.getString(id), pt.getString(id))
        }
        for (f in R.array::class.java.fields) {
            val id = f.getInt(null)
            val e = runCatching { en.getStringArray(id) }.getOrNull() ?: continue
            val p = pt.getStringArray(id)
            e.forEachIndexed { i, s -> add(f.name, s, p.getOrElse(i) { "" }) }
        }
        for (f in R.plurals::class.java.fields) {
            val id = f.getInt(null)
            for (n in intArrayOf(1, 2)) add(f.name, en.quantity(id, n), pt.quantity(id, n))
        }
        return out
    }

    private fun Resources.quantity(id: Int, n: Int) = getQuantityText(id, n).toString()

    /** The texts on screen that hold an English piece, each with the piece found. */
    fun english(shown: List<String>, englishOnly: Set<String>): List<String> =
        shown.flatMap { s -> englishOnly.filter { s.contains(it) }.map { "\"$s\" holds \"$it\"" } }

    private val PLACEHOLDER = Regex("%(\\d+\\$)?[sdf]|%%|\\n")
    private val TARGET = Regex("^trainer_(ex|pw|word)_")
}
