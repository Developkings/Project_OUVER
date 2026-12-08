package org.ouver.app.model

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.R
import org.ouver.app.ui.LanguagesActions
import org.ouver.app.ui.LanguagesPage
import org.ouver.app.ui.LanguagesUi
import org.ouver.app.ui.ModelEntry
import org.ouver.app.ui.design.Motion
import org.ouver.app.ui.design.OuverTheme
import org.ouver.core.model.InstallError
import org.ouver.core.model.ModelInstaller
import org.ouver.core.model.ModelSpec
import org.ouver.core.model.ModelVariant
import org.ouver.core.speech.Language
import java.io.File

/**
 * M12d Done when 1: the Caption languages page with a real [ModelRepository] that downloads from a
 * local test server ([TestModelServer]) with its own catalog: download, cancel, a failed check (a
 * planted bad hash), delete with a confirm, and the in-use rule. Models go to a folder of the test's
 * own under the cache, never the app's real model folder.
 */
@RunWith(AndroidJUnit4::class)
class LanguagesPageTest {
    @get:Rule val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.cacheDir, "m12d-models")
    private lateinit var server: TestModelServer
    private lateinit var repo: ModelRepository

    private val en = ModelKey(Language.ENGLISH, ModelVariant.STANDARD)
    private val enBig = ModelKey(Language.ENGLISH, ModelVariant.ACCURATE)
    private val nl = ModelKey(Language.DUTCH, ModelVariant.STANDARD)

    private var inUse by mutableStateOf(Language.ENGLISH)
    private var running by mutableStateOf(false)

    @Before
    fun setUp() {
        root.deleteRecursively()
        server = TestModelServer()
        val small = TestModelServer.modelZip("small-en", 300_000)
        val big = TestModelServer.modelZip("big-en", 2_000_000)
        val dutch = TestModelServer.modelZip("small-nl", 300_000)
        server.serve("/small-en.zip", small)
        // The big one is served slowly, so a cancel lands while it downloads.
        server.serve("/big-en.zip", big, slow = true)
        server.serve("/small-nl.zip", dutch)
        val catalog = listOf(
            spec(en, "small-en", small),
            spec(enBig, "big-en", big),
            // Planted fault: the expected hash is wrong, so the check must refuse the download.
            spec(nl, "small-nl", dutch).copy(sha256 = "0".repeat(64)),
        )
        repo = ModelRepository(root, server.fetcher, catalog, MemoryModelChoice())
    }

    @After
    fun tearDown() {
        repo.cancel()
        server.close()
        root.deleteRecursively()
    }

    private fun spec(key: ModelKey, name: String, zip: ByteArray) = ModelSpec(
        key.language, server.url("/$name.zip"), zip.size.toLong(), TestModelServer.sha256(zip), name,
        folder = key.variant.folder(key.language), variant = key.variant,
    )

    /** The page wired to the repository as MainActivity wires it. */
    @Composable
    private fun Page() {
        val all by repo.models.collectAsState()
        val chosen by repo.chosen.collectAsState()
        val scope = rememberCoroutineScope()
        val ui = LanguagesUi(
            models = Language.entries.associateWith { language ->
                repo.variants(language).map { v ->
                    val key = ModelKey(language, v)
                    ModelEntry(key, all[key] ?: ModelState.NotInstalled, repo.spec(key)!!.sizeBytes, repo.spec(key)!!.nonCommercial)
                }
            },
            chosen = chosen,
            inUse = inUse,
            running = running,
        )
        LanguagesPage(
            ui,
            LanguagesActions(
                onDownload = { repo.download(it) },
                onCancel = repo::cancel,
                onChoose = { repo.choose(it) },
                onDelete = { key -> scope.launch { repo.delete(key) } },
                onSwitchAndDelete = { key, use -> if (repo.choose(use)) scope.launch { repo.delete(key) } },
            ),
        )
    }

    private fun show() = rule.setContent {
        OuverTheme(Motion(reduced = true)) {
            Column(Modifier.verticalScroll(rememberScrollState())) { Page() }
        }
    }

    private fun s(id: Int, vararg args: Any) = context.getString(id, *args)
    private fun name(key: ModelKey) = s(if (key.variant == ModelVariant.STANDARD) R.string.languages_standard else R.string.languages_accurate)
    private fun tag(key: ModelKey) = "model-${key.language.tag}/${key.variant.key}"

    /** The row's own button with [labelId], so the two "Standard" rows of English and Dutch never mix. */
    private fun button(key: ModelKey, labelId: Int): SemanticsNodeInteraction =
        rule.onNode(hasContentDescription(s(labelId, name(key))) and hasAnyAncestor(hasTestTag(tag(key))))

    private fun state(key: ModelKey) = repo.models.value[key]

    private fun waitFor(what: String, ms: Long = 20_000, check: () -> Boolean) {
        // A plain poll: the repository works off the main thread, and one test has no content to idle.
        val end = System.currentTimeMillis() + ms
        while (!check()) {
            if (System.currentTimeMillis() > end) throw AssertionError("timed out waiting for: $what (states ${repo.models.value})")
            Thread.sleep(25)
        }
    }

    private fun installed(key: ModelKey) = File(File(root, key.variant.folder(key.language)), ModelInstaller.MARKER).isFile

    private fun download(key: ModelKey) {
        button(key, R.string.languages_download).performClick()
        waitFor("$key installed") { state(key) == ModelState.Installed }
        rule.waitForIdle()
    }

    @Test
    fun downloadThenCancelThenDownloadAgain() {
        show()
        download(en)
        assertTrue("the small model's folder and marker exist", installed(en))
        button(en, R.string.languages_delete).assertExists()

        // Cancel: start the slow download, cancel while it runs; nothing of it is left.
        button(enBig, R.string.languages_download).performClick()
        waitFor("$enBig downloading") { (state(enBig) as? ModelState.Downloading)?.fraction?.let { it > 0f } == true }
        rule.waitForIdle()
        button(enBig, R.string.languages_cancel_download).performClick()
        waitFor("$enBig back to not downloaded") { state(enBig) == ModelState.NotInstalled }
        waitFor("staging removed") { !File(root, ".staging/${enBig.variant.folder(enBig.language)}").exists() }
        assertFalse("a cancelled model is not installed", installed(enBig))
        assertFalse("a cancelled model leaves no folder", File(root, enBig.variant.folder(enBig.language)).exists())

        // Then download it again, to the end.
        rule.waitForIdle()
        download(enBig)
        assertTrue(installed(enBig))
    }

    @Test
    fun aBadHashFailsAndLeavesNothing() {
        show()
        button(nl, R.string.languages_download).performClick()
        waitFor("$nl failed") { state(nl) is ModelState.Failed }
        assertEquals(ModelState.Failed(InstallError.HASH_MISMATCH), state(nl))
        assertFalse("a refused model is never installed", installed(nl))
        assertFalse("a refused model leaves no folder", File(root, nl.language.tag).exists())
        assertFalse("captions cannot use it", repo.choose(nl))
        rule.waitForIdle()
        rule.onNodeWithText(s(R.string.install_error_hash)).assertExists()
        // The row offers to try again.
        button(nl, R.string.languages_retry).assertExists()
    }

    @Test
    fun deleteAsksFirst() {
        inUse = Language.DUTCH // so English is not the language in use
        show()
        download(en)
        val title = s(R.string.languages_delete_title, s(R.string.languages_model_name, s(R.string.language_en_us), name(en)))
        // Cancel keeps the model.
        button(en, R.string.languages_delete).performClick()
        rule.onNodeWithText(title).assertExists()
        rule.onNodeWithText(s(R.string.voices_cancel)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(title).assertDoesNotExist()
        assertTrue("cancel keeps the model", installed(en))
        // Confirm deletes it.
        button(en, R.string.languages_delete).performClick()
        rule.onNodeWithText(s(R.string.languages_delete_confirm)).performClick()
        waitFor("$en deleted") { state(en) == ModelState.NotInstalled }
        assertFalse(installed(en))
        assertFalse(File(root, en.language.tag).exists())
        // Delete, then add again.
        rule.waitForIdle()
        download(en)
        assertTrue(installed(en))
    }

    @Test
    fun theModelInUseNeedsAnotherFirst() {
        show()
        download(en)
        val title = s(R.string.languages_in_use_title, s(R.string.languages_model_name, s(R.string.language_en_us), name(en)))
        val switch = s(R.string.languages_switch_delete)

        // Nothing else ready: only Cancel.
        button(en, R.string.languages_delete).performClick()
        rule.onNodeWithText(title).assertExists()
        rule.onNodeWithText(s(R.string.languages_in_use_none)).assertExists()
        rule.onNodeWithText(switch).assertDoesNotExist()
        rule.onNodeWithText(s(R.string.voices_cancel)).performClick()
        rule.waitForIdle()

        download(enBig)
        // While captions run: only Cancel, even with another model ready.
        running = true
        rule.waitForIdle()
        button(en, R.string.languages_delete).performClick()
        rule.onNodeWithText(s(R.string.languages_in_use_running)).assertExists()
        rule.onNodeWithText(switch).assertDoesNotExist()
        rule.onNodeWithText(s(R.string.voices_cancel)).performClick()
        rule.waitForIdle()
        assertTrue("nothing deleted while captions run", installed(en))

        // Stopped: switch to the other ready model, then the old one goes.
        running = false
        rule.waitForIdle()
        button(en, R.string.languages_delete).performClick()
        rule.onNodeWithText(s(R.string.languages_in_use_body)).assertExists()
        rule.onNodeWithText(switch).performClick()
        waitFor("$en deleted") { state(en) == ModelState.NotInstalled }
        assertEquals("captions use the replacement", ModelVariant.ACCURATE, repo.chosenVariant(Language.ENGLISH))
        assertEquals(File(root, enBig.variant.folder(Language.ENGLISH)), repo.modelDir(Language.ENGLISH))
        assertTrue(installed(enBig))
        assertEquals("the delete sheet is closed", 0, rule.onAllNodesWithText(title).fetchSemanticsNodes().size)
    }

    @Test
    fun theRepositoryRefusesUnsafeSteps() = runBlocking {
        // A model that is downloading cannot be deleted; a model that is not ready cannot be chosen.
        assertTrue(repo.download(enBig))
        assertFalse("one download at a time", repo.download(en))
        assertFalse("not deleted while downloading", repo.delete(enBig))
        assertFalse("not chosen before it is ready", repo.choose(enBig))
        repo.cancel()
        waitFor("cancelled") { state(enBig) == ModelState.NotInstalled }
        // Deleting the chosen model with no other ready falls back to the standard one.
        assertTrue(repo.download(en))
        waitFor("$en installed") { state(en) == ModelState.Installed }
        assertTrue(repo.delete(en))
        assertEquals(ModelVariant.STANDARD, repo.chosenVariant(Language.ENGLISH))
        assertEquals(null, repo.modelDir(Language.ENGLISH))
    }
}
