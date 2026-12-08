package org.ouver.app.ui

import android.content.pm.ActivityInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.AppGraph
import org.ouver.app.R
import org.ouver.app.settings.AppLanguage

/**
 * M12d fault, fixed in M13a-5: rotating Settings keeps the user's place. The group at the top of the
 * portrait list opens as its category in landscape, and back in portrait the list shows that group
 * at the top again.
 */
@RunWith(AndroidJUnit4::class)
class SettingsPlaceTest {
    @get:Rule val rule = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val settings = AppGraph.settings(context)
    private val before = settings.appLanguage.value
    private var scenario: ActivityScenario<MainActivity>? = null

    @After
    fun tearDown() {
        scenario?.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
        AppLanguage.set(context, settings, before)
        scenario?.close()
    }

    private fun s(id: Int) = context.getString(id)

    private fun nodes(text: String) = rule.onAllNodes(hasText(text) or hasContentDescription(text), useUnmergedTree = true).fetchSemanticsNodes()

    private fun waitShows(text: String, ms: Long = 20_000) {
        try {
            rule.waitUntil(ms) { nodes(text).isNotEmpty() }
        } catch (e: Throwable) {
            throw AssertionError("'$text' never showed; on screen: ${ScreenText.all(rule).take(40)}", e)
        }
    }

    private fun rotate(orientation: Int) {
        scenario!!.onActivity { it.requestedOrientation = orientation }
        rule.waitForIdle()
        Thread.sleep(1_500) // the emulator turns its display; the checks then wait for text, not time
        rule.waitForIdle()
    }

    /** The label [text] and the list it scrolls in. */
    private fun labelInList(text: String): Pair<SemanticsNode, SemanticsNode> =
        nodes(text).firstNotNullOf { n -> generateSequence(n.parent) { it.parent }.firstOrNull { SemanticsActions.ScrollBy in it.config }?.let { n to it } }

    @Test
    fun rotatingKeepsTheGroupInView() {
        AppLanguage.set(context, settings, "en")
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario!!.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
        rule.waitForIdle()
        val nav = s(R.string.nav_settings)
        waitShows(nav)
        rule.onAllNodes((hasText(nav) or hasContentDescription(nav)) and hasClickAction())[0].performClick()
        val outputs = s(R.string.settings_group_outputs)
        waitShows(outputs)

        // Bring the Outputs group to the top of the portrait list.
        val (label, list) = labelInList(outputs)
        val dy = label.positionInRoot.y - list.positionInRoot.y
        rule.onNode(SemanticsMatcher("list") { it.id == list.id }, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, dy) }
        rule.waitForIdle()

        // Landscape opens the Outputs category: its rows show, the Captions category's do not.
        rotate(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)
        waitShows(s(R.string.settings_smartband))
        assertTrue("landscape opened Captions instead of Outputs", nodes(s(R.string.settings_voices)).isEmpty())

        // Portrait again: the Outputs group is back at the top of the list.
        rotate(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
        waitShows(outputs)
        rule.waitForIdle()
        val (again, list2) = labelInList(outputs)
        val offset = again.positionInRoot.y - list2.positionInRoot.y
        val slack = 64 * context.resources.displayMetrics.density
        assertTrue("Outputs is $offset px from the list top after rotating back", offset in -slack..slack)
    }
}
