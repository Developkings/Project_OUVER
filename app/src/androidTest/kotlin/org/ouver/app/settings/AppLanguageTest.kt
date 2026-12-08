package org.ouver.app.settings

import android.app.LocaleConfig
import android.app.LocaleManager
import android.content.pm.ActivityInfo
import android.os.Build
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.AppGraph
import org.ouver.app.R
import org.ouver.app.ui.MainActivity
import org.ouver.app.ui.ScreenText
import org.ouver.app.ui.SystemDialogs
import java.util.Locale

/**
 * M12d Done when 3: the app language changes the visible text of the real app, survives rotation and
 * a restart of the screen, and is stored in the settings the data copy carries (DataCopyTest checks
 * the copy's round trip of `app_language`). The merged manifest's localeConfig lists the six
 * languages, read back through Android's own [LocaleConfig].
 */
@RunWith(AndroidJUnit4::class)
class AppLanguageTest {
    @get:Rule val rule = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val settings = AppGraph.settings(context)
    private val before = settings.appLanguage.value
    private var scenario: ActivityScenario<MainActivity>? = null

    @After
    fun tearDown() {
        scenario?.onActivity { AppLanguage.set(it, settings, before) }
        scenario?.close()
    }

    private fun s(locale: Locale, id: Int) = ScreenText.context(context, locale).getString(id)

    private fun shows(text: String) =
        rule.onAllNodes(hasText(text) or hasContentDescription(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitShows(text: String, ms: Long = 20_000) {
        try {
            rule.waitUntil(ms) { shows(text) }
        } catch (e: Throwable) {
            throw AssertionError("'$text' never showed; on screen: ${ScreenText.all(rule).take(40)}", e)
        }
    }

    private fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    /** Opens Settings from the navigation (after the splash). */
    private fun openSettings(locale: Locale) {
        val label = s(locale, R.string.nav_settings)
        waitShows(label)
        rule.onAllNodes((hasText(label) or hasContentDescription(label)) and hasClickAction())[0].performClick()
        waitShows(s(locale, R.string.settings_app_language))
    }

    /**
     * Landscape Settings shows one category at a time and starts on Captions (portrait is one list),
     * so the App category is opened to reach the App language row.
     */
    private fun openAppCategory(locale: Locale) {
        waitShows(s(locale, R.string.settings_group_app))
        rule.onAllNodes(hasText(s(locale, R.string.settings_group_app)) and hasClickAction())[0].performClick()
        waitShows(s(locale, R.string.settings_app_language))
    }

    /**
     * No English piece left on screen (the check of M09d-b's Portuguese walk). The debug build's
     * "Recording test" row (debug source set, `translatable="false"`, never in a release) is left out.
     */
    private fun assertNoEnglish(where: String) {
        val debugOnly = context.getString(R.string.rec_title)
        val left = ScreenText.english(ScreenText.all(rule).filter { it != debugOnly }, ScreenText.englishOnly(context))
        assertEquals("English left on $where: $left", emptyList<String>(), left)
    }

    private fun rotate(orientation: Int) {
        scenario!!.onActivity { it.requestedOrientation = orientation }
        rule.waitForIdle()
        Thread.sleep(1_500) // the emulator turns its display; the test then waits for text, not time
        rule.waitForIdle()
    }

    @Test
    fun theLanguageChangesTheTextAndStays() {
        val pt = ScreenText.PT
        scenario?.onActivity { AppLanguage.set(it, settings, "en") }
        launch()
        scenario!!.onActivity { AppLanguage.set(it, settings, "en") }
        openSettings(ScreenText.EN)

        // Change it: Android recreates the screen in Portuguese, still on Settings.
        scenario!!.onActivity { AppLanguage.set(it, settings, "pt-PT") }
        waitShows(s(pt, R.string.settings_app_language))
        assertNoEnglish("Settings in Portuguese")
        assertEquals("pt-PT", settings.appLanguage.value)
        assertEquals("stored for the data copy", "pt-PT", context.getSharedPreferences(FeatureSettings.PREFS, 0).getString(FeatureSettings.KEY_APP_LANGUAGE, null))
        if (Build.VERSION.SDK_INT >= 33) {
            assertEquals("Android holds the choice", "pt-PT", context.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags())
        }

        // Rotation keeps it.
        rotate(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)
        openAppCategory(pt)
        assertNoEnglish("Settings in Portuguese, landscape")
        rotate(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
        waitShows(s(pt, R.string.settings_app_language))

        // A restart keeps it: the screen closes, the start-up sync runs, the screen opens again.
        scenario!!.close()
        scenario = null
        AppLanguage.sync(context, settings)
        launch()
        openSettings(pt)
        assertNoEnglish("Settings in Portuguese after a restart")
        assertEquals("pt-PT", settings.appLanguage.value)
        scenario!!.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }

    /**
     * M12d fault check (M13a-2): a real Back key press, sent as `input keyevent KEYCODE_BACK` through the
     * shell as `adb shell` sends it, closes the App language sheet and leaves Settings open.
     */
    @Test
    fun aRealBackKeyClosesTheAppLanguageSheet() {
        val en = ScreenText.EN
        AppLanguage.set(context, settings, "en")
        launch()
        openSettings(en)
        rule.onAllNodes(hasText(s(en, R.string.settings_app_language)) and hasClickAction())[0].performClick()
        val explain = s(en, R.string.app_language_explain)
        waitShows(explain)
        Thread.sleep(800) // the sheet's open animation ends before the key, as a person would press it
        // The key must reach the app: a system "not responding" dialog over it would take it instead.
        SystemDialogs.clear()
        val focusBefore = SystemDialogs.focus()
        assertTrue("a system popup has the focus before Back: $focusBefore", !SystemDialogs.popupFocused())
        SystemDialogs.shell("input keyevent KEYCODE_BACK")
        try {
            rule.waitUntil(10_000) { !shows(explain) }
        } catch (e: Throwable) {
            throw AssertionError("Back left the App language sheet open; focus before: $focusBefore; after: ${SystemDialogs.focus()}", e)
        }
        assertTrue("Back closed only the sheet, Settings stays", shows(s(en, R.string.settings_app_language)))
    }

    @Test
    fun theManifestListsTheSixLanguages() {
        if (Build.VERSION.SDK_INT < 33) return // LocaleConfig exists from Android 13
        val config = LocaleConfig(context)
        assertEquals("localeConfig status", LocaleConfig.STATUS_SUCCESS, config.status)
        val tags = config.supportedLocales!!.let { list -> (0 until list.size()).map { list[it].toLanguageTag() } }.toSet()
        // The generator names Portuguese by its folder, values-pt, so Android lists "pt".
        assertEquals(setOf("en", "pt", "de", "fr", "it", "es"), tags)
    }

    /** A language picked in Android's own app settings is stored as the sheet's tag: "pt" is pt-PT. */
    @Test
    fun aChoiceInAndroidsSettingsIsStored() {
        if (Build.VERSION.SDK_INT < 33) return
        val manager = context.getSystemService(LocaleManager::class.java)
        AppLanguage.set(context, settings, "en")
        try {
            for ((system, stored) in listOf("pt" to "pt-PT", "de-AT" to "de", "fr" to "fr", "nl" to "")) {
                manager.applicationLocales = android.os.LocaleList.forLanguageTags(system)
                AppLanguage.sync(context, settings)
                assertEquals("Android's choice $system", stored, settings.appLanguage.value)
            }
        } finally {
            AppLanguage.set(context, settings, before)
        }
    }
}
