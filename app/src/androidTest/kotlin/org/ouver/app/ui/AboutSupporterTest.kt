package org.ouver.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.datacopy.DataCopyUi
import org.ouver.app.settings.CallMeSettings
import org.ouver.app.ui.design.LocalSizeClass
import org.ouver.app.ui.design.Motion
import org.ouver.app.ui.design.SizeClass
import org.ouver.core.output.RelaySettings
import org.ouver.app.ui.design.OuverTheme
import java.util.Locale

/**
 * M09d Done when 9: About names the association that supports the project, with its logo and the
 * thanks to its President, in English and in European Portuguese; the attribution page lists the
 * logo as used with written permission.
 */
@RunWith(AndroidJUnit4::class)
class AboutSupporterTest {
    @get:Rule val rule = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val actions = SettingsActions(
        onPage = {}, onBack = {}, onLicence = {}, onLanguages = {}, onVoices = {}, onCallMe = {}, onCallMeEdit = {},
        onHistory = {}, onDisplay = {}, onSmartband = {}, onMicrophone = {}, onRelay = {}, onRelayApps = {}, onGuide = {},
        onOpenUrl = {}, onSave = {}, onLoad = {}, onRestore = {}, onCancelReview = {}, onConfirm = {}, onDismissMessage = {},
    )

    private fun show(locale: Locale) = rule.setContent {
        ScreenText.InLocale(locale) {
            OuverTheme(Motion(reduced = true)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AboutPane("0.1.0", actions)
                    AttributionPage(actions)
                }
            }
        }
    }

    private fun expect(texts: List<String>, logo: String, permission: String) {
        for (t in texts) rule.onNodeWithText(t, substring = true).assertExists("missing: $t")
        rule.onNodeWithContentDescription(logo).assertExists("logo without its description: $logo")
        rule.onNodeWithText(permission).assertExists("the logo's row: $permission")
    }

    @Test
    fun aboutInEnglish() {
        show(ScreenText.EN)
        expect(
            listOf(
                "Supported by",
                "This project has the support of $FULL_NAME.",
                "With thanks to $PRESIDENT, President of the association.",
                "OUVIR logo",
            ),
            logo = "Logo of OUVIR",
            permission = "Used with written permission",
        )
    }

    @Test
    fun aboutInPortuguese() {
        show(ScreenText.PT)
        expect(
            listOf(
                "Com o apoio de",
                "Este projeto tem o apoio da $FULL_NAME.",
                "Um agradecimento a $PRESIDENT, Presidente da associação.",
            ),
            logo = "Logótipo da OUVIR",
            permission = "Usado com autorização escrita",
        )
        // Nothing on About or the attribution page is left in English.
        val left = ScreenText.english(ScreenText.all(rule), ScreenText.englishOnly(context))
        assertEquals("English left on About in Portuguese: $left", emptyList<String>(), left)
    }

    /**
     * M09e Done when 6: the settings screen itself shows the supporter text, logo and thanks in both
     * layouts: the portrait list (About group) and the landscape About pane, in English and pt-PT.
     */
    @Test
    fun theSupporterShowsInPortraitAndLandscape() {
        var size by mutableStateOf(SizeClass.PHONE_PORTRAIT)
        var locale by mutableStateOf(ScreenText.EN)
        rule.setContent {
            ScreenText.InLocale(locale) {
                OuverTheme(Motion(reduced = true)) {
                    CompositionLocalProvider(LocalSizeClass provides size) {
                        val page = if (size == SizeClass.PHONE_PORTRAIT || size == SizeClass.TABLET_PORTRAIT) SettingsPage.LIST else SettingsPage.ABOUT
                        SettingsScreen(state(page), actions)
                    }
                }
            }
        }
        val cases = listOf(
            Triple(ScreenText.EN, listOf("This project has the support of $FULL_NAME.", "With thanks to $PRESIDENT, President of the association."), "Logo of OUVIR"),
            Triple(ScreenText.PT, listOf("Este projeto tem o apoio da $FULL_NAME.", "Um agradecimento a $PRESIDENT, Presidente da associação."), "Logótipo da OUVIR"),
        )
        for (s in listOf(SizeClass.PHONE_PORTRAIT, SizeClass.PHONE_LANDSCAPE, SizeClass.TABLET_PORTRAIT, SizeClass.TABLET_LANDSCAPE)) {
            for ((l, texts, logo) in cases) {
                size = s; locale = l
                rule.waitForIdle()
                for (t in texts) rule.onNodeWithText(t).assertExists("$s $l missing: $t")
                rule.onNodeWithContentDescription(logo).assertExists("$s $l missing the logo: $logo")
            }
        }
    }

    private fun state(page: SettingsPage) = SettingsState(
        page = page, licence = 0, languages = 1, voices = 0, wearerWithoutModel = false, callMe = CallMeSettings(),
        smartband = false, relay = RelaySettings(), copy = DataCopyUi(), version = "0.1.0", debug = null, notice = null,
    )

    /** The check above is not empty: the same screens in English are caught. */
    @Test
    fun theEnglishCheckCatchesEnglish() {
        show(ScreenText.EN)
        val found = ScreenText.english(ScreenText.all(rule), ScreenText.englishOnly(context))
        assertTrue("the English About was not caught", found.any { "This project has the support of" in it })
    }

    private companion object {
        // Names stay as written (docs/plan.md, M09d item 10).
        const val FULL_NAME = "OUVIR – Associação Portuguesa de Portadores de Próteses e Implantes Auditivos"
        const val PRESIDENT = "António Ricardo Antunes Miranda"
    }
}
