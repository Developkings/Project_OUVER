package org.ouver.app.speak

import android.Manifest
import android.os.Build
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.AppGraph
import org.ouver.app.device.KableLink
import org.ouver.app.device.SavedDevice
import org.ouver.core.device.FakePeripheral
import org.ouver.core.device.LinkState
import org.ouver.core.predict.SpeakLanguage
import org.ouver.core.predict.WordList
import org.ouver.core.protocol.DeviceInfo
import org.ouver.core.protocol.DeviceKind
import org.ouver.core.protocol.Key
import org.ouver.core.protocol.KeyAction
import org.ouver.core.protocol.KeySource
import org.ouver.core.protocol.Page
import org.ouver.core.protocol.PageKind
import java.util.concurrent.CopyOnWriteArrayList

/** A voice that records what it was asked to say. [gate], when set, holds each request until completed. */
class FakeSpeaker(state: VoiceState = VoiceState.READY) : Speaker {
    override val voice = MutableStateFlow(state)
    override val offline = MutableStateFlow(if (state == VoiceState.READY) setOf(SpeakLanguage.ENGLISH) else emptySet())
    val said = CopyOnWriteArrayList<String>()
    val languages = CopyOnWriteArrayList<SpeakLanguage>()

    @Volatile var works = true
    @Volatile var gate: CompletableDeferred<Unit>? = null

    override fun use(language: SpeakLanguage) {
        languages.add(language)
    }

    override fun refresh() = Unit

    override suspend fun speak(text: String): Boolean {
        gate?.await()
        if (!works || voice.value != VoiceState.READY) return false
        said.add(text)
        return true
    }

    override fun shutdown() = Unit
}

/**
 * Done when 2 of M07a: keys from a fake keyboard become the text that a fake voice says. The keyboard
 * is a [FakePeripheral] paired through the real DeviceManager, so the keys travel through the real
 * protocol code. No activity is open: keys work with the app in the background. Also the failure paths:
 * no voice, a failed or slow speech, a damaged word list, and a word store that cannot be written.
 */
@RunWith(AndroidJUnit4::class)
class SpeakKeysTest {

    @get:Rule
    val grant: GrantPermissionRule = GrantPermissionRule.grant(
        *buildList {
            if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray(),
    )

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val devices = AppGraph.devices(context)
    private val settings = SpeakSettings(context)
    private val device = SavedDevice("AA:BB:CC:DD:EE:07", "Bla")
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val stores = ArrayList<LearnedWordStore>()
    // Lines the controller would add to the captions conversation (M13a-5).
    private val saidLines = CopyOnWriteArrayList<String>()

    @Before
    fun setUp() = blocking {
        // A class run earlier in this process may have made the app's own controller; it would answer
        // the fake keys too, so only the test's controller may listen.
        AppGraph.dropSpeakForTest()
        devices.forget()
        settings.setLanguage(SpeakLanguage.ENGLISH)
        settings.useStandardWarning()
        context.deleteDatabase(TEST_DB)
    }

    @After
    fun tearDown() = blocking {
        scope.cancel()
        stores.forEach { it.close() }
        devices.forget()
        AppGraph.linkFactory = { address, scope -> KableLink(address, scope) }
        context.deleteDatabase(TEST_DB)
    }

    @Test
    fun keysFromAFakeKeyboardAreSaidByTheFakeVoice() = blocking {
        val voice = FakeSpeaker()
        val controller = controller(voice)
        val keyboard = pair(T9_KEYBOARD)
        // 4-3-5-5-6 is "hello"; 0 adds a space; 9-6-8-5-3 is "world"; B says it.
        press(keyboard, "43556", '0', "96753", 'B')
        waitUntil { voice.said.isNotEmpty() }
        assertEquals(listOf("Hello world"), voice.said)
        // Said, so the text is cleared and the phrase is in Recent.
        val ui = waitUi(controller) { it.compose.full.isEmpty() && it.recent.isNotEmpty() }
        assertEquals("Hello world", ui.recent.first().text)
        // The keyboard has no screen: no page is sent to it.
        assertTrue(keyboard.received.none { it is Page })
        // C says the warning message.
        press(keyboard, 'C')
        waitUntil { voice.said.size == 2 }
        assertEquals(context.getString(org.ouver.app.R.string.speak_warning_standard), voice.said[1])
    }

    @Test
    fun theDisplayShowsTheTextWithItsCandidates() = blocking {
        val controller = controller(FakeSpeaker())
        val display = pair(DISPLAY_WITH_KEYS)
        press(display, "2337")
        val ui = waitUi(controller) { it.compose.keys == "2337" }
        val wanted = ui.compose.candidates
        assertTrue("2337 offers several words: $wanted", wanted.size > 1)
        val page = waitFor { display.received.filterIsInstance<Page>().lastOrNull()?.takeIf { it.lines.last().startsWith(wanted[0]) } }
        assertEquals(PageKind.CANDIDATES, page.kind)
        assertTrue(page.lines.all { it.length <= DISPLAY_WITH_KEYS.columns })
        // The next-word key steps the candidates, and the page follows.
        press(display, '*')
        val next = waitFor { display.received.filterIsInstance<Page>().lastOrNull()?.takeIf { it.lines.last().startsWith(wanted[1]) } }
        assertEquals(PageKind.CANDIDATES, next.kind)
    }

    /**
     * M13a-5: Speak joined Captions, so typed text and the warning that were said show in the
     * conversation as the user's own line. Text that could not be said adds no line.
     */
    @Test
    fun saidTextAndTheWarningBecomeTheUsersLineAndFailedSpeechDoesNot() = blocking {
        val voice = FakeSpeaker()
        val controller = controller(voice)
        withContext(Dispatchers.Main) { controller.setText("Thank you"); controller.sayText() }
        waitUntil { saidLines.size == 1 }
        assertEquals("Thank you", saidLines[0])
        withContext(Dispatchers.Main) { controller.sayWarning() }
        waitUntil { saidLines.size == 2 }
        assertEquals(context.getString(org.ouver.app.R.string.speak_warning_standard), saidLines[1])
        voice.works = false
        withContext(Dispatchers.Main) { controller.setText("Not said"); controller.sayText() }
        waitUi(controller) { it.problem == SpeakProblem.SPEAK_FAILED }
        assertEquals(2, saidLines.size)
    }

    @Test
    fun withoutAnOfflineVoiceTheTextIsKeptAndTheUserIsTold() = blocking {
        val voice = FakeSpeaker(VoiceState.NO_VOICE)
        val controller = controller(voice)
        val keyboard = pair(T9_KEYBOARD)
        press(keyboard, "43556", 'B')
        val ui = waitUi(controller) { it.problem == SpeakProblem.NO_VOICE }
        assertEquals("Hello", ui.compose.full)
        assertTrue(voice.said.isEmpty())
        assertFalse(ui.canSpeak)
    }

    @Test
    fun aFailedSpeechKeepsTheTextAndNewWordsTypedDuringSpeechStay() = blocking {
        val voice = FakeSpeaker().apply { works = false }
        val controller = controller(voice)
        val keyboard = pair(T9_KEYBOARD)
        press(keyboard, "43556", 'B')
        var ui = waitUi(controller) { it.problem == SpeakProblem.SPEAK_FAILED }
        assertEquals("Hello", ui.compose.full)
        assertTrue(ui.recent.isEmpty())
        controller.dismissProblem()

        // Speech that is slow to finish: the user types on meanwhile, and those words are not lost.
        voice.works = true
        val gate = CompletableDeferred<Unit>().also { voice.gate = it }
        press(keyboard, 'B', '0', "96753")
        waitUi(controller) { it.compose.full == "Hello world" }
        gate.complete(Unit)
        ui = waitUi(controller) { it.recent.isNotEmpty() }
        assertEquals(listOf("Hello"), voice.said)
        assertEquals("Hello world", ui.compose.full)
    }

    @Test
    fun aDamagedWordListStillLetsTheUserSpell() = blocking {
        val controller = controller(FakeSpeaker(), loadList = { error("damaged") })
        val keyboard = pair(T9_KEYBOARD)
        waitUi(controller) { it.problem == SpeakProblem.LIST_FAILED }
        // Multi-tap: # then 4-4 (h), 4-4-4 (i), 0.
        press(keyboard, '#', "44")
        delay(TAP_GAP_MS)
        press(keyboard, "444", '0')
        val ui = waitUi(controller) { it.compose.full == "Hi " }
        assertTrue(ui.compose.multiTap)
    }

    @Test
    fun learnedWordsSurviveARestartAndARefusedWriteIsReported() = blocking {
        // Store: add, restart, find it; remove, then add again.
        val store = LearnedWordStore(context, open = ::openTest).also { stores.add(it) }
        assertTrue(store.add(SpeakLanguage.ENGLISH, "zyx"))
        store.close()
        assertEquals(listOf("zyx"), store.words(SpeakLanguage.ENGLISH))
        assertTrue(store.words(SpeakLanguage.GERMAN).isEmpty())
        assertTrue(store.remove(SpeakLanguage.ENGLISH, "zyx"))
        assertTrue(store.words(SpeakLanguage.ENGLISH).isEmpty())
        assertTrue(store.add(SpeakLanguage.ENGLISH, "zyx"))
        assertEquals(listOf("zyx"), store.words(SpeakLanguage.ENGLISH))
        store.close()

        // A damaged file is made again, and works.
        context.getDatabasePath(TEST_DB).writeText("this is not a database")
        assertTrue(store.words(SpeakLanguage.ENGLISH).isEmpty())
        assertTrue(store.add(SpeakLanguage.ENGLISH, "qof"))
        assertEquals(listOf("qof"), store.words(SpeakLanguage.ENGLISH))

        // Spelled on the keyboard, a new word is stored and offered after a restart of the controller.
        val first = controller(FakeSpeaker(), store)
        val keyboard = pair(T9_KEYBOARD)
        spellZyx(keyboard)
        waitUntil { runBlocking { store.words(SpeakLanguage.ENGLISH) }.contains("zyx") }
        scope.cancel()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val again = controller(FakeSpeaker(), store)
        press(keyboard, 'D', "999")
        assertEquals("Zyx", waitUi(again) { it.compose.keys == "999" }.compose.word)
        assertTrue(first.ui.value.problem == null)

        // A store that cannot be written: typing goes on, and the user is told.
        scope.cancel()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val broken = LearnedWordStore(context, open = { throw IllegalStateException("refused") })
        val third = controller(FakeSpeaker(), broken)
        press(keyboard, 'D')
        spellZyx(keyboard)
        val ui = waitUi(third) { it.problem == SpeakProblem.WORD_NOT_SAVED }
        assertEquals("Zyx ", ui.compose.full)
    }

    // ---------- helpers ----------

    private fun blocking(block: suspend CoroutineScope.() -> Unit) = runBlocking { block() }

    private fun openTest(c: android.content.Context): WordsDatabase =
        Room.databaseBuilder(c, WordsDatabase::class.java, TEST_DB).build()

    private suspend fun controller(
        voice: Speaker,
        store: LearnedWordStore = LearnedWordStore(context, open = ::openTest).also { stores.add(it) },
        /** Null: the app's own loader of the shipped lists. */
        loadList: ((SpeakLanguage) -> WordList)? = null,
    ): SpeakController {
        // What was said goes to this list instead of the captions conversation, so tests stay apart.
        val c = kotlinx.coroutines.withContext(Dispatchers.Main) {
            if (loadList == null) SpeakController(context, devices, settings, store, voice, scope, onSaid = { saidLines.add(it) })
            else SpeakController(context, devices, settings, store, voice, scope, loadList = loadList, onSaid = { saidLines.add(it) })
        }
        waitUi(c, LOAD_MS) { !it.loading }
        return c
    }

    private suspend fun pair(info: DeviceInfo): FakePeripheral {
        val fake = FakePeripheral(info)
        AppGraph.linkFactory = { _, _ -> fake }
        devices.pair(device)
        withTimeout(WAIT_MS) { devices.state.first { it is LinkState.Connected } }
        // The controller's key collector follows the new connection's events.
        delay(SETTLE_MS)
        return fake
    }

    /** Sends each character of each item as a key press, as the keyboard would. */
    private suspend fun press(keyboard: FakePeripheral, vararg keys: Any) {
        for (item in keys) {
            val chars = when (item) {
                is Char -> listOf(item)
                is String -> item.toList()
                else -> error("keys are chars or strings")
            }
            for (c in chars) {
                keyboard.sendEvent(Key(KeySource.T9, c.code, KeyAction.PRESSED))
                delay(KEY_GAP_MS)
            }
        }
    }

    /** # then z (9 four times), y (three), x (two), then 0 ends the word; # goes back to word choice. */
    private suspend fun spellZyx(keyboard: FakePeripheral) {
        press(keyboard, '#', "9999")
        delay(TAP_GAP_MS)
        press(keyboard, "999")
        delay(TAP_GAP_MS)
        press(keyboard, "99", '0', '#')
    }

    /** Fails with the last state seen, so a timeout says what was there instead. */
    private suspend fun waitUi(c: SpeakController, ms: Long = WAIT_MS, test: (SpeakUi) -> Boolean): SpeakUi =
        withTimeoutOrNull(ms) { c.ui.first(test) }
            ?: throw AssertionError("timed out; last ${c.ui.value}, link ${devices.state.value}")

    private suspend fun <T : Any> waitFor(value: () -> T?): T = withTimeoutOrNull(WAIT_MS) {
        var found = value()
        while (found == null) {
            delay(POLL_MS)
            found = value()
        }
        found
    } ?: throw AssertionError("timed out at ${Throwable().stackTrace.getOrNull(1)}")

    private suspend fun waitUntil(test: () -> Boolean) {
        waitFor { if (test()) Unit else null }
    }

    private companion object {
        const val TEST_DB = "words-test.db"
        const val WAIT_MS = 10_000L

        /** A list's first load right after the emulator boots took up to 12 s (later ones about 1 s). */
        const val LOAD_MS = 60_000L
        const val SETTLE_MS = 300L
        const val KEY_GAP_MS = 20L
        const val POLL_MS = 20L

        /** Longer than the composer's 1 s multi-tap window, so the next tap starts a new letter. */
        const val TAP_GAP_MS = 1_200L

        val T9_KEYBOARD = DeviceInfo(DeviceKind.BLA_T9, Triple(1, 0, 0), 0, 0, 0, 0, DeviceInfo.FEATURE_KEYS)
        val DISPLAY_WITH_KEYS = FakePeripheral.DISPLAY_INFO.copy(features = DeviceInfo.FEATURE_DISPLAY or DeviceInfo.FEATURE_KEYS)
    }
}
