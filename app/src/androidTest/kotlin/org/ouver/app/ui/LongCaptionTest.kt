package org.ouver.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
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

/**
 * M12d Done when 6: a live caption and a finished caption, each taller than the captions area, show
 * their last line fully inside it, at the 4 sizes and font scale 2.0. Before the fix the screen
 * scrolled to the newest caption's top, so its end was cut off (the user's phone, 2026-12-06).
 *
 * Each size is drawn as a box of its own size in dp, with a density that fits the box on the test
 * device's screen; the check reads the list's own layout (item end against viewport end), so it
 * does not depend on the device's pixels.
 */
@RunWith(AndroidJUnit4::class)
class LongCaptionTest {
    @get:Rule val rule = createComposeRule()

    private val metrics = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics

    /** Test fixtures, English only. Long enough to be taller than the captions area at font 2.0. */
    private val long = List(14) { "the next train to the coast leaves from platform four at twenty past ten" }.joinToString(", ")
    private val short = "good morning"

    private class Size(val name: String, val cls: SizeClass, val w: Int, val h: Int)

    private val sizes = listOf(
        Size("phone", SizeClass.PHONE_PORTRAIT, 360, 720),
        Size("phone-land", SizeClass.PHONE_LANDSCAPE, 752, 336),
        Size("tablet", SizeClass.TABLET_PORTRAIT, 800, 1280),
        Size("tablet-land", SizeClass.TABLET_LANDSCAPE, 1280, 800),
    )

    private val actions = CaptionsActions({}, {}, {}, {}, {}, {}, {}, {})
    private val models = Language.entries.associateWith<Language, ModelState> { ModelState.Installed }

    private var size by mutableStateOf(sizes[0])
    private var transcript by mutableStateOf(Transcript())
    private var list: LazyListState? = null

    private fun show() = rule.setContent {
        OuverTheme(Motion(reduced = true)) {
            val s = size
            // Fit the box on the device's screen; font scale 2.0 as the user's largest system text.
            val fit = minOf(metrics.density, metrics.widthPixels * 0.95f / s.w, metrics.heightPixels * 0.95f / s.h)
            CompositionLocalProvider(LocalSizeClass provides s.cls, LocalDensity provides Density(fit, 2f)) {
                // A fresh list state per size, as rotating the real screen re-creates the layout.
                key(s.name) {
                    val state = androidx.compose.foundation.lazy.rememberLazyListState()
                    list = state
                    Box(Modifier.requiredSize(s.w.dp, s.h.dp)) {
                        AppFrame(Destination.CAPTIONS, {}) {
                            CaptionsScreen(
                                Language.ENGLISH,
                                SessionState(phase = SessionPhase.LISTENING, language = Language.ENGLISH, transcript = transcript),
                                models,
                                CaptionsUiState(state),
                                actions, null, CallMeSettings(),
                            )
                        }
                    }
                }
            }
        }
    }

    /** The newest item is the last one, it is taller than the area, and its end lies inside it. */
    private fun assertEndShows(what: String) {
        rule.waitForIdle()
        val info = list!!.layoutInfo
        val tag = "$what at ${size.name}"
        val last = info.visibleItemsInfo.lastOrNull()
        assertTrue("$tag: nothing visible", last != null)
        assertEquals("$tag: the newest caption is not the last visible item", info.totalItemsCount - 1, last!!.index)
        val area = info.viewportEndOffset - info.viewportStartOffset
        assertTrue("$tag: the caption (${last.size} px) is not taller than the area ($area px), so the case proves nothing", last.size > area)
        val end = last.offset + last.size
        assertTrue("$tag: the caption ends at $end px, below the area's end ${info.viewportEndOffset} px", end <= info.viewportEndOffset + 1)
    }

    @Test
    fun aLongLiveCaptionShowsItsLastLine() {
        show()
        for (s in sizes) {
            size = s
            // The live line grows word by word: short first, then past the area's height.
            transcript = Transcript(lines = listOf(short), pending = short)
            rule.waitForIdle()
            transcript = Transcript(lines = listOf(short), pending = long)
            assertEndShows("live caption")
        }
    }

    @Test
    fun aLongFinishedCaptionShowsItsLastLine() {
        show()
        for (s in sizes) {
            size = s
            transcript = Transcript(lines = listOf(short), pending = long)
            rule.waitForIdle()
            // The live line settles into a finished line.
            transcript = Transcript(lines = listOf(short, long))
            assertEndShows("finished caption")
        }
    }
}
