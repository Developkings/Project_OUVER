package org.ouver.app.ui

import android.content.pm.ActivityInfo
import android.graphics.Rect
import android.util.Log
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.compose.ui.semantics.getOrNull
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.AppGraph
import org.ouver.app.R
import org.ouver.app.settings.AppLanguage
import org.ouver.app.ui.design.Destination

/**
 * M12d Done when 7: with Full screen on, the status and navigation bars are hidden on each main
 * screen, after rotation, after a dialog and after a restart of the screen; with it off they show.
 * No control lies under a display cutout: every clickable node's bounds are checked against
 * `WindowInsets.displayCutout`. `e2e/m12d-languages.sh` runs this test a second time with Android's
 * tall cutout overlay and `-e cutout tall`, which makes a cutout required.
 */
@RunWith(AndroidJUnit4::class)
class FullScreenTest {
    @get:Rule val rule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val settings = AppGraph.settings(context)
    private val wasOn = settings.fullScreen.value
    private val language = settings.appLanguage.value
    private val needCutout = InstrumentationRegistry.getArguments().getString("cutout") == "tall"
    private var scenario: ActivityScenario<MainActivity>? = null
    private var cutoutChecks = 0

    @Before
    fun setUp() {
        // English text, so the navigation is found by its English labels.
        AppLanguage.set(context, settings, "en")
        settings.setFullScreen(true)
    }

    @After
    fun tearDown() {
        scenario?.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
        scenario?.close()
        settings.setFullScreen(wasOn)
        AppLanguage.set(context, settings, language)
    }

    private fun s(id: Int) = context.getString(id)

    private fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("the navigation after the splash", 20_000) { shows(s(R.string.nav_settings)) }
    }

    private fun shows(text: String) =
        rule.onAllNodes(hasText(text) or hasContentDescription(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(what: String, ms: Long = 5_000, check: () -> Boolean) {
        try {
            rule.waitUntil(ms) { check() }
        } catch (e: Throwable) {
            throw AssertionError("timed out waiting for $what", e)
        }
    }

    /** Whether the status and navigation bars show, from the activity window's insets. */
    private fun bars(): Pair<Boolean, Boolean> {
        var out = false to false
        scenario!!.onActivity { a ->
            val insets = ViewCompat.getRootWindowInsets(a.window.decorView) ?: return@onActivity
            out = insets.isVisible(WindowInsetsCompat.Type.statusBars()) to insets.isVisible(WindowInsetsCompat.Type.navigationBars())
        }
        return out
    }

    private fun assertBars(visible: Boolean, where: String) {
        // A system popup over the app shows the bars (M13a-2, SystemDialogs); clear it first.
        SystemDialogs.clear()
        try {
            waitFor("bars ${if (visible) "shown" else "hidden"} on $where") { bars() == (visible to visible) }
        } catch (e: AssertionError) {
            throw AssertionError("$where: status, navigation bar visible = ${bars()}, expected $visible; focus: ${SystemDialogs.focus()}", e)
        }
    }

    /** No clickable node of any window lies under a display cutout. */
    private fun assertNothingUnderCutout(where: String) {
        rule.waitForIdle()
        val cutouts = ArrayList<Rect>()
        var origin = IntArray(2)
        var screen = Rect()
        scenario!!.onActivity { a ->
            screen = Rect(0, 0, a.window.decorView.width, a.window.decorView.height)
            a.window.decorView.rootWindowInsets?.displayCutout?.boundingRects?.let { cutouts += it }
            a.window.decorView.getLocationOnScreen(origin)
        }
        if (needCutout) assertTrue("$where: the tall cutout overlay is on, but the window reports no cutout", cutouts.isNotEmpty())
        val clickable = rule.onAllNodes(hasClickAction(), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("$where: no controls found", clickable.isNotEmpty())
        val under = ArrayList<String>()
        for (n in clickable) {
            val b = n.boundsInWindow
            val r = Rect(b.left.toInt() + origin[0], b.top.toInt() + origin[1], b.right.toInt() + origin[0], b.bottom.toInt() + origin[1])
            if (r.isEmpty) continue
            // A sheet's scrim ("Close sheet") fills the screen; it is a tap-anywhere area, not a control.
            if (r.contains(screen)) continue
            if (cutouts.any { Rect.intersects(it, r) }) under += "${label(n)} $r"
        }
        Log.i(TAG, "$where: ${clickable.size} controls checked against cutouts $cutouts")
        assertEquals("$where: controls under the cutout $cutouts", emptyList<String>(), under)
        cutoutChecks++
    }

    private fun label(n: SemanticsNode): String =
        n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.joinToString()
            ?: n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString()
            ?: "node ${n.id}"

    private fun open(destination: Destination): Boolean {
        val label = s(destination.label)
        val nav = rule.onAllNodes((hasText(label) or hasContentDescription(label)) and hasClickAction())
        if (nav.fetchSemanticsNodes().isEmpty()) return false
        nav[0].performClick()
        rule.waitForIdle()
        return true
    }

    private fun rotate(orientation: Int) {
        scenario!!.onActivity { it.requestedOrientation = orientation }
        rule.waitForIdle()
        Thread.sleep(1_500) // the display turns; the checks then wait for their condition
        rule.waitForIdle()
    }

    private fun everyScreen(where: String): Int {
        var seen = 0
        for (d in Destination.tabs + Destination.SETTINGS) {
            if (!open(d)) {
                Log.i(TAG, "$where: $d is not in the navigation")
                continue
            }
            assertBars(false, "$d ($where)")
            assertNothingUnderCutout("$d ($where)")
            seen++
        }
        return seen
    }

    @Test
    fun barsStayHiddenWhileFullScreenIsOn() {
        launch()
        val portrait = everyScreen("portrait")
        assertTrue("main screens seen in portrait: $portrait", portrait >= Destination.tabs.size)

        rotate(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)
        val landscape = everyScreen("landscape")
        assertEquals("the same screens in landscape", portrait, landscape)
        rotate(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
        assertBars(false, "back in portrait")

        // A dialog: the App language sheet on Settings, then closed.
        open(Destination.SETTINGS)
        rule.onAllNodes(hasText(s(R.string.settings_app_language)) and hasClickAction(), useUnmergedTree = false)[0].performClick()
        waitFor("the app language sheet") { shows(s(R.string.app_language_explain)) }
        Log.i(TAG, "bars while the sheet is open: ${bars()}")
        // Closed by tapping the language already in use (English, set up above): the sheet applies it
        // and closes, and the screen is not recreated. An injected Back key did not reach the sheet
        // in this test (run 3), so it is not used here.
        // isSelectable: the sheet's radio row, not the Settings row behind it that also shows "English".
        rule.onNode(hasText(s(R.string.lang_name_en)) and isSelectable()).performClick()
        waitFor("the sheet closed") { !shows(s(R.string.app_language_explain)) }
        assertBars(false, "after a dialog")

        // A restart of the screen.
        scenario!!.close()
        launch()
        assertBars(false, "after a restart")
        assertTrue("cutout checks run", cutoutChecks >= 2 * portrait)
    }

    @Test
    fun barsShowWhenFullScreenIsOff() {
        launch()
        assertBars(false, "start with Full screen on")
        settings.setFullScreen(false)
        assertBars(true, "Full screen turned off")
        open(Destination.DEVICES)
        assertBars(true, "Devices with Full screen off")
        scenario!!.close()
        launch()
        assertBars(true, "after a restart with Full screen off")
        settings.setFullScreen(true)
        assertBars(false, "Full screen on again")
    }

    private companion object {
        const val TAG = "FullScreenTest"
    }
}
