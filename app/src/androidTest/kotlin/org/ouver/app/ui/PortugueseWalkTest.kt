package org.ouver.app.ui

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.audio.MicrophoneUnavailableException
import org.ouver.app.trainer.CompareReference
import org.ouver.app.trainer.Haptics
import org.ouver.app.trainer.MicProblem
import org.ouver.app.trainer.TrainerController
import org.ouver.app.trainer.TrainerPage
import org.ouver.app.trainer.TrainerSets
import org.ouver.app.trainer.TrainerSettings
import org.ouver.app.trainer.TrainerUi
import org.ouver.app.ui.design.Motion
import org.ouver.app.ui.design.OuverTheme
import org.ouver.core.audio.WavReader
import org.ouver.core.speech.AudioSource
import org.ouver.core.trainer.ProgressStore
import org.ouver.core.trainer.TrainerLanguage
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/**
 * M09d Done when 5, the Portuguese walk of the trainer path: the trainer runs with its real
 * Portuguese exercise and practice-word sets in pt-PT, a recorded take stands in for the
 * microphone, and every page and state of the path is shown in turn. Each must show no English.
 */
@RunWith(AndroidJUnit4::class)
class PortugueseWalkTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "walk-main") }
    private val main = executor.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + main)
    private lateinit var dir: File
    private lateinit var prefs: String

    /** The next microphone: a take, or a busy microphone. */
    @Volatile private var busy = false

    @Before
    fun setUp() {
        dir = File(context.cacheDir, "walk-${UUID.randomUUID()}")
        prefs = "walk-${UUID.randomUUID()}"
        TrainerSettings(context, prefs).setLanguage(TrainerLanguage.PT)
    }

    @After
    fun tearDown() {
        scope.cancel()
        executor.shutdownNow()
        dir.deleteRecursively()
        context.deleteSharedPreferences(prefs)
    }

    private object NoHaptics : Haptics {
        override val available = false
        override fun play(pattern: LongArray) = Unit
    }

    /** A recorded take with a short stretch of silence around it, in 20 ms frames at about real time. */
    private class Take(take: ShortArray) : AudioSource {
        private val samples = ShortArray(PAD) + take + ShortArray(PAD)
        override val frames: Flow<ShortArray> = flow {
            var i = 0
            while (i < samples.size) {
                emit(samples.copyOfRange(i, minOf(i + FRAME, samples.size)))
                i += FRAME
                delay(FRAME_MS)
            }
        }
    }

    private val take by lazy { instrumentation.context.assets.open("trainer/$TAKE.wav").use { WavReader.readSamples(it) } }

    private fun controller() = TrainerController(
        store = ProgressStore(dir),
        loadSet = { TrainerSets.load(context.assets, it) },
        settings = TrainerSettings(context, prefs),
        haptics = NoHaptics,
        hasMic = { true },
        source = { if (busy) throw MicrophoneUnavailableException("held by another app") else Take(take) },
        scope = scope,
        loadWords = { TrainerSets.load(context.assets, it, TrainerSets.practicePath(it)) },
        textOf = { TrainerSets.text(context, it) },
    )

    private fun actions(c: TrainerController) = TrainerActions(
        onLanguage = { on { c.setLanguage(it) } }, onPage = { on { c.showPage(it) } }, onNext = { on(c::next) },
        onTryAgain = { on(c::tryAgain) }, onPractised = { on(c::practised) }, onSkip = { on(c::skip) },
        onPractise = { on { c.practise(it) } }, onSelect = { on { c.select(it) } }, onRecordStep = { on { c.recordStep(it) } },
        onStopStep = { on(c::stopStep) }, onSaveCalibration = { on(c::saveCalibration) }, onAllowMic = {},
        onRetryMic = { on(c::listen) }, onVibrate = { on { c.setVibrate(it) } }, onDismissMessage = { on(c::dismissMessage) },
        onAcceptNotice = { on(c::acceptNotice) }, onShowNotice = { on(c::showNotice) }, onCompare = { on(c::compare) },
        onCompareWith = { on { c.compareWith(it) } }, onCloseCompare = { on(c::closeCompare) },
        onToggleWord = { on { c.toggleWord(it) } }, onPractiseWords = { on(c::practiseWords) },
    )

    /** The controller runs on its own thread, as the app's runs on the main thread. */
    private fun on(block: () -> Unit) { executor.execute(block) }

    private suspend fun step(block: () -> Unit) = withContext(main) { block() }

    private suspend fun TrainerController.until(what: String, ms: Long = 60_000, test: (TrainerUi) -> Boolean): TrainerUi =
        try { withTimeout(ms) { ui.first(test) } } catch (e: Exception) { throw AssertionError("timed out waiting for $what; last state ${ui.value}", e) }

    @Test
    fun theTrainerPathShowsNoEnglish() = runBlocking {
        val c = controller()
        var undo: () -> Unit = {}
        rule.runOnUiThread { undo = ScreenText.useLocale(rule.activity, ScreenText.PT) }
        try { walk(c) } finally { rule.runOnUiThread { undo() } }
    }

    private suspend fun walk(c: TrainerController) {
        rule.setContent {
            ScreenText.InLocale(ScreenText.PT) {
                OuverTheme(Motion(reduced = true)) {
                    val ui by c.ui.collectAsState()
                    TrainerScreen(ui, actions(c))
                }
            }
        }
        val englishOnly = ScreenText.englishOnly(context)
        val left = LinkedHashMap<String, List<String>>()
        val seen = HashSet<String>()
        fun look(where: String) {
            val shown = ScreenText.all(rule)
            assertTrue("$where shows nothing", shown.isNotEmpty())
            seen += shown
            ScreenText.english(shown, englishOnly).takeIf { it.isNotEmpty() }?.let { left[where] = it }
        }

        step { c.enter() }
        c.until("the notice") { it.loaded && it.notice }
        look("the practice-aid notice")

        step { c.acceptNotice() }
        c.until("listening") { it.listening }
        look("practice, listening")

        val result = c.until("a result") { it.result != null }
        look("practice, result (${result.result?.decision})")

        step { c.compare() }
        c.until("compare") { it.page == TrainerPage.COMPARE && it.compare != null }
        look("compare, best take")
        step { c.compareWith(CompareReference.MODEL) }
        rule.waitForIdle()
        look("compare, model voice")
        step { c.closeCompare() }

        step { c.showPage(TrainerPage.MAP) }
        c.until("the map") { it.page == TrainerPage.MAP }
        look("sounds map")
        result.exercise?.let { e -> step { c.select(e.unitKey) }; look("sounds map, a sound chosen") }

        step { c.showPage(TrainerPage.WORDS) }
        c.until("my words") { it.page == TrainerPage.WORDS }
        look("my words")

        step { c.showPage(TrainerPage.CALIBRATION) }
        c.until("calibration") { it.page == TrainerPage.CALIBRATION }
        look("calibration")

        // Practice still shows the result, which waits for Try again before it listens.
        busy = true
        step { c.showPage(TrainerPage.PRACTICE); c.tryAgain() }
        c.until("the busy microphone") { it.mic == MicProblem.BUSY }
        look("microphone busy")
        step { c.micDenied() }
        c.until("the refused microphone") { it.mic == MicProblem.DENIED }
        look("microphone refused")

        step { c.leave() }
        // The walk saw the Portuguese texts, not an empty or English screen.
        assertTrue("no Portuguese seen: $seen", seen.any { "Toque" in it || "Diga" in it || "Tente" in it })
        assertEquals("English left on the trainer path in Portuguese: $left", emptyMap<String, List<String>>(), left)
    }

    private companion object {
        const val TAKE = "george-held-a-medium"
        const val FRAME = 320
        const val FRAME_MS = 20L
        const val PAD = 8_000
    }
}
