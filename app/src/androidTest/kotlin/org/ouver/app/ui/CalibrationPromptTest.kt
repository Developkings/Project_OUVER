package org.ouver.app.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.R
import org.ouver.app.trainer.CalibrationUi
import org.ouver.app.trainer.TrainerPage
import org.ouver.app.trainer.TrainerUi
import org.ouver.app.ui.design.Motion
import org.ouver.app.ui.design.OuverTheme
import org.ouver.core.trainer.TrainerLanguage
import java.util.Locale

/**
 * M09e Done when 2: on the voice calibration, the phrase the user must say ("Hold “a”…",
 * "Say “si”") is shown whole, never cut or run past its column, at the 4 sizes and with the
 * largest system font (200 %), in English and in European Portuguese.
 */
@RunWith(AndroidJUnit4::class)
class CalibrationPromptTest {
    @get:Rule val rule = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val actions = TrainerActions(
        onLanguage = {}, onPage = {}, onNext = {}, onTryAgain = {}, onPractised = {}, onSkip = {}, onPractise = {},
        onSelect = {}, onRecordStep = {}, onStopStep = {}, onSaveCalibration = {}, onAllowMic = {}, onRetryMic = {},
        onVibrate = {}, onDismissMessage = {}, onAcceptNotice = {}, onShowNotice = {},
    )

    /** One case: the window size in dp, the font scale, the language and the calibration step. */
    private data class Case(val w: Int, val h: Int, val font: Float, val locale: Locale, val lang: TrainerLanguage, val step: Int)

    private var case by mutableStateOf(Case(SIZES[0].first, SIZES[0].second, LARGEST_FONT, ScreenText.EN, TrainerLanguage.EN, 0))

    private fun prompt(c: Case): String {
        val res = ScreenText.context(context, c.locale).resources
        val step = CalibrationUi.STEPS[c.step]
        return if (c.step < CalibrationUi.STEPS.size - 2) {
            res.getString(R.string.trainer_hold, step)
        } else {
            val word = when {
                step == "s" && c.lang == TrainerLanguage.PT -> R.string.trainer_word_s_pt
                step == "s" -> R.string.trainer_word_s_en
                c.lang == TrainerLanguage.PT -> R.string.trainer_word_sh_pt
                else -> R.string.trainer_word_sh_en
            }
            res.getString(R.string.trainer_say_word, res.getString(word))
        }
    }

    private fun showAll(cases: List<Case>): List<String> {
        rule.setContent {
            val c = case
            val base = LocalDensity.current
            val config = Configuration(LocalConfiguration.current).apply {
                screenWidthDp = c.w; screenHeightDp = c.h; fontScale = c.font
            }
            ScreenText.InLocale(c.locale) {
                CompositionLocalProvider(LocalConfiguration provides config, LocalDensity provides Density(base.density, c.font)) {
                    Box(Modifier.requiredSize(c.w.dp, c.h.dp).testTag(WINDOW)) {
                        OuverTheme(Motion(reduced = true)) {
                            TrainerScreen(TrainerUi(loaded = true, language = c.lang, page = TrainerPage.CALIBRATION, calibration = CalibrationUi(step = c.step)), actions)
                        }
                    }
                }
            }
        }
        val faults = mutableListOf<String>()
        for (c in cases) {
            case = c
            rule.waitForIdle()
            val text = prompt(c)
            val node = rule.onNodeWithText(text).fetchSemanticsNode("prompt missing: $text")
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            val layout = layouts.single()
            val window = rule.onNodeWithTag(WINDOW).fetchSemanticsNode()
            val where = "${c.w}x${c.h} font ${c.font} ${c.locale} step ${c.step} «$text»"
            // Each drawn line must lie inside the text's own box (a no-wrap text runs past it), and
            // the box inside the window; no line may be ellipsized, nor the last one cut at the bottom.
            val x = node.positionInRoot.x - window.positionInRoot.x
            for (i in 0 until layout.lineCount) {
                val l = layout.getLineLeft(i)
                val r = layout.getLineRight(i)
                if (l < -SLACK || r > layout.size.width + SLACK) faults += "$where: line $i runs past its box ($l..$r of ${layout.size.width} px)"
                if (x + l < -SLACK || x + r > window.size.width + SLACK) faults += "$where: line $i outside the window"
                if (layout.isLineEllipsized(i)) faults += "$where: line $i ellipsized"
            }
            if (layout.getLineBottom(layout.lineCount - 1) > layout.size.height + SLACK) faults += "$where: cut at the bottom"
            // A parent that clips (a fixed-height area, a scroll viewport) hides part of the box:
            // the visible bounds are then smaller than the box itself.
            val seen = node.boundsInRoot
            if (seen.width < node.size.width - 1 || seen.height < node.size.height - 1) {
                faults += "$where: clipped by its parent (${seen.width.toInt()}x${seen.height.toInt()} of ${node.size.width}x${node.size.height} px)"
            }
            val shown = (0 until layout.lineCount).joinToString("") { text.substring(layout.getLineStart(it), layout.getLineEnd(it, visibleEnd = true)) }
            if (shown.filterNot(Char::isWhitespace) != text.filterNot(Char::isWhitespace)) faults += "$where: shows «$shown»"
        }
        return faults
    }

    private fun cases(font: Float) = SIZES.flatMap { (w, h) ->
        listOf(ScreenText.EN to TrainerLanguage.EN, ScreenText.PT to TrainerLanguage.PT).flatMap { (locale, lang) ->
            listOf(0, CalibrationUi.STEPS.size - 1).map { Case(w, h, font, locale, lang, it) }
        }
    }

    @Test
    fun promptIsWholeAtAllSizesWithTheLargestFont() {
        val faults = showAll(cases(LARGEST_FONT) + cases(1f))
        assertEquals("calibration prompt cut:\n" + faults.joinToString("\n"), emptyList<String>(), faults)
    }

    /** The check is not empty: a window far narrower than any phone does cut the prompt. */
    @Test
    fun theCheckCatchesACutPrompt() {
        val faults = showAll(listOf(Case(NARROW, SIZES[0].second, LARGEST_FONT, ScreenText.PT, TrainerLanguage.PT, 0)))
        assertTrue("a ${NARROW} dp window should cut the prompt", faults.isNotEmpty())
    }

    private companion object {
        const val WINDOW = "window"
        const val LARGEST_FONT = 2f
        const val NARROW = 120
        /** Half a pixel of rounding. */
        const val SLACK = 0.5f
        /** The design sizes of the 4 size classes (ui-quality): phone and tablet, portrait and landscape. */
        val SIZES = listOf(360 to 720, 720 to 360, 800 to 1280, 1280 to 800)
    }
}
