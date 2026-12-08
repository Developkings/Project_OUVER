package org.ouver.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.R
import org.ouver.app.model.ModelState
import org.ouver.app.service.SessionPhase
import org.ouver.app.service.SessionState
import org.ouver.app.settings.CallMeSettings
import org.ouver.app.ui.design.AppFrame
import org.ouver.app.ui.design.Destination
import org.ouver.app.ui.design.LocalSizeClass
import org.ouver.app.ui.design.Motion
import org.ouver.app.ui.design.OuverTheme
import org.ouver.app.ui.design.SizeClass
import org.ouver.core.speech.Language
import org.ouver.core.speech.Transcript
import java.util.Locale

/**
 * M12d Done when 4: on a phone in portrait the captions language selector is the globe alone (no
 * text), it does not overlap the status beside it (bounds check, and the status text is not cut),
 * and a tap shows the caption languages by name. Checked in the six app languages, at the smallest
 * phone (360 × 720 dp) and the large phone (414 × 896 dp), while ready and while listening.
 */
@RunWith(AndroidJUnit4::class)
class CaptionsGlobeTest {
    @get:Rule val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val metrics = context.resources.displayMetrics
    private val locales = listOf("en", "pt-PT", "de", "fr", "it", "es").map(Locale::forLanguageTag)
    private val phones = listOf(360 to 720, 414 to 896)

    private var locale by mutableStateOf(locales[0])
    private var phase by mutableStateOf(SessionPhase.IDLE)
    private var phone by mutableStateOf(phones[0])

    private val models = Language.entries.associateWith<Language, ModelState> { ModelState.Installed }
    private val actions = CaptionsActions({}, {}, {}, {}, {}, {}, {}, {})

    private fun show() = rule.setContent {
        ScreenText.InLocale(locale) {
            OuverTheme(Motion(reduced = true)) {
                val (w, h) = phone
                val fit = minOf(metrics.density, metrics.widthPixels * 0.95f / w, metrics.heightPixels * 0.95f / h)
                CompositionLocalProvider(LocalSizeClass provides SizeClass.PHONE_PORTRAIT, LocalDensity provides Density(fit, 1f)) {
                    key(w, locale) {
                        Box(Modifier.requiredSize(w.dp, h.dp)) {
                            AppFrame(Destination.CAPTIONS, {}) {
                                CaptionsScreen(
                                    Language.ENGLISH,
                                    SessionState(phase = phase, language = Language.ENGLISH.takeIf { phase != SessionPhase.IDLE }, transcript = Transcript()),
                                    models,
                                    CaptionsUiState(rememberLazyListState()),
                                    actions, null, CallMeSettings(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun s(id: Int, vararg args: Any) = ScreenText.context(context, locale).getString(id, *args)

    private fun texts(n: SemanticsNode, out: MutableList<String> = ArrayList()): List<String> {
        n.config.getOrNull(SemanticsProperties.Text)?.forEach { out += it.text }
        n.children.forEach { texts(it, out) }
        return out
    }

    /** Null when the text fits; otherwise what overflowed, for the failure message. */
    private fun overflow(n: SemanticsNode): String? {
        val results = ArrayList<TextLayoutResult>()
        n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        // didOverflowWidth is set whenever a one-line box is narrower than its room, so the drawn lines
        // are measured against the room instead. The title is one line; the sub-line may wrap
        // (WrapText), but no line may run past the room and no line may be dropped.
        fun cut(r: TextLayoutResult) = r.didOverflowHeight ||
            (0 until r.lineCount).any { r.getLineRight(it) > r.layoutInput.constraints.maxWidth + 0.5f }
        return results.firstOrNull(::cut)?.let {
            "width ${it.didOverflowWidth}, height ${it.didOverflowHeight}, box ${it.size}, text ${it.multiParagraph.width}x${it.multiParagraph.height}, ${it.layoutInput.constraints}"
        }
    }

    @Test
    fun theGlobeStandsAloneBesideTheStatus() {
        show()
        var cases = 0
        for (p in phones) for (l in locales) for (ph in listOf(SessionPhase.IDLE, SessionPhase.LISTENING)) {
            phone = p; locale = l; phase = ph
            rule.waitForIdle()
            val tag = "${p.first}x${p.second} ${l.toLanguageTag()} $ph"
            val label = s(R.string.captions_language_button, s(R.string.language_en_us))
            val globe = rule.onNode(hasContentDescription(label), useUnmergedTree = true).fetchSemanticsNode("$tag: no globe")
            assertEquals("$tag: the globe shows text", emptyList<String>(), texts(globe))
            val title = s(if (ph == SessionPhase.LISTENING) R.string.captions_state_listening else R.string.captions_state_ready)
            val sub = s(if (ph == SessionPhase.LISTENING) R.string.captions_sub_listening else R.string.captions_sub_ready)
            // Phones show the state sentence only after a tap on the info button (user, M13a-5). The
            // key() above starts each phone and language with it closed, so it is opened when missing.
            if (rule.onAllNodes(hasText(sub), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) {
                rule.onNode(hasContentDescription(s(R.string.captions_state_info)) and hasClickAction()).performClick()
                rule.waitForIdle()
            }
            for (status in listOf(title, sub)) {
                val node = rule.onNode(hasText(status), useUnmergedTree = true).fetchSemanticsNode("$tag: no status '$status'")
                val a: Rect = node.boundsInRoot
                val b: Rect = globe.boundsInRoot
                assertFalse("$tag: '$status' $a overlaps the globe $b", a.overlaps(b))
                assertNull("$tag: '$status' is cut off", overflow(node))
            }
            cases++
        }
        assertEquals("cases checked", phones.size * locales.size * 2, cases)
    }

    @Test
    fun aTapNamesTheLanguages() {
        show()
        for (l in locales) {
            locale = l
            phase = SessionPhase.IDLE
            rule.waitForIdle()
            rule.onNode(hasContentDescription(s(R.string.captions_language_button, s(R.string.language_en_us)))).performClick()
            rule.waitForIdle()
            // The menu is a popup of its own; Language names come from the app's language.
            for (language in Language.entries) {
                val name = s(Messages.language(language))
                assertTrue("${l.toLanguageTag()}: menu lacks $name", rule.onAllNodes(hasText(name), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
            }
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            rule.waitForIdle()
        }
    }
}
