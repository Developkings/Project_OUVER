package org.ouver.app.dictionary

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.AppGraph
import org.ouver.app.speak.FakeSpeaker
import org.ouver.app.speak.LearnedWordStore
import org.ouver.app.speak.SpeakController
import org.ouver.app.speak.SpeakSettings
import org.ouver.app.speak.WordsDatabase
import org.ouver.core.predict.SpeakLanguage
import org.ouver.core.speech.AudioSource
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * M08 Done when 2 and 3 on the real store, matcher and speech path, with synthetic "words" (tone
 * sequences, as in core's DictionaryTest) in place of a voice:
 * - teach, then match: a new take of a taught word is matched and spoken;
 * - delete, then add again: the recordings go, the word is no longer heard, and it can be taught again;
 * - a refused write leaves no half entry, and a new start removes what an interrupted save left;
 * - a damaged recording, and two saves of the same word at once;
 * - with "confirm before speaking" on, the fake voice says nothing until Speak.
 */
@RunWith(AndroidJUnit4::class)
class DictionaryStoreTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.filesDir, "dictionary-test")
    private val settings = DictionarySettings(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val stores = ArrayList<DictionaryStore>()
    private val spoken = CopyOnWriteArrayList<String>()

    @Before
    fun setUp() {
        clean()
        settings.setWithCaptions(true)
        settings.setMode(SpeakMode.AFTER_PAUSE)
    }

    @After
    fun tearDown() = blocking {
        scope.cancel()
        stores.forEach { it.close() }
        clean()
        settings.setWithCaptions(true)
        settings.setMode(SpeakMode.AFTER_PAUSE)
    }

    @Test
    fun aTaughtWordIsMatchedAndSpokenAfterThePause() = blocking {
        val store = store()
        val hello = (store.add("hello", SpeakLanguage.ENGLISH, takes(HELLO, 1)) as SaveResult.Saved).id
        assertTrue(store.add("water", SpeakLanguage.ENGLISH, takes(WATER, 2)) is SaveResult.Saved)
        assertEquals(6, store.files().size)
        val voice = FakeSpeaker()
        val live = live(store) { text, _ -> voice.speak(text) }
        waitUntil { live.qualities.value.size == 2 }

        hear(live, take(HELLO, seed = 901, stretch = 1.03, pitch = 1.01))
        val p = waitFor { live.ui.value.pending }
        assertEquals(hello, p.id)
        assertFalse(p.confirm)
        // Spoken by itself after the pause, then written as a caption line.
        waitFor { voice.said.firstOrNull() }
        assertEquals(listOf("hello"), voice.said)
        waitFor { spoken.firstOrNull() }
        assertEquals(listOf("hello"), spoken)

        // An untaught sound shows nothing and says nothing (after the quiet time following speech).
        delay(DictionaryLive.QUIET_AFTER_MS + 200)
        hear(live, take(listOf(2500.0, 200.0, 2500.0, 200.0), seed = 77))
        delay(SETTLE_MS)
        assertNull(live.ui.value.pending)
        assertEquals(1, voice.said.size)
    }

    @Test
    fun deleteRemovesTheRecordingsAndTheWordCanBeTaughtAgain() = blocking {
        val store = store()
        val id = (store.add("hello", SpeakLanguage.ENGLISH, takes(HELLO, 1)) as SaveResult.Saved).id
        assertTrue(store.add("water", SpeakLanguage.ENGLISH, takes(WATER, 2)) is SaveResult.Saved)
        val live = live(store) { _, _ -> true }
        waitUntil { live.qualities.value.size == 2 }
        val folder = store.entries.first { it.isNotEmpty() && it.any { e -> e.id == id } }.first { it.id == id }.takes.first().file.parentFile!!

        assertTrue(store.delete(id))
        assertFalse(folder.exists())
        assertEquals(3, store.files().size)
        assertTrue(store.entries.value.none { it.id == id })
        assertFalse("a second delete finds nothing", store.delete(id))
        // The deleted word is no longer heard.
        waitUntil { live.qualities.value.size == 1 }
        hear(live, take(HELLO, seed = 902))
        delay(SETTLE_MS)
        assertTrue("deleted word matched: ${live.ui.value.pending}", live.ui.value.pending?.id != id)

        // Taught again: a new entry, with its own recordings, that matches.
        val again = (store.add("hello", SpeakLanguage.ENGLISH, takes(HELLO, 3)) as SaveResult.Saved).id
        assertTrue(again != id)
        assertEquals(6, store.files().size)
        waitUntil { live.qualities.value.size == 2 }
        hear(live, take(HELLO, seed = 903, stretch = 0.97))
        assertEquals(again, waitFor { live.ui.value.pending }.id)
    }

    @Test
    fun aRefusedWriteLeavesNoHalfEntry() = blocking {
        var writes = 0
        val failing = { f: File, s: ShortArray ->
            // The third take cannot be written, after two were.
            if (++writes == 3) throw IOException("disk full")
            DictionaryStore.writeWavFile(f, s)
        }
        val store = store(writeWav = failing)
        assertEquals(SaveResult.Failed, store.add("hello", SpeakLanguage.ENGLISH, takes(HELLO, 1)))
        assertTrue("files left: ${store.files()}", store.files().isEmpty())
        delay(SETTLE_MS)
        assertTrue(store.entries.value.isEmpty())

        // The next save works and holds only its own takes.
        val id = (store.add("hello", SpeakLanguage.ENGLISH, takes(HELLO, 2)) as SaveResult.Saved).id
        assertEquals(3, store.files().size)

        // A correction whose new take cannot be written keeps the word as it was.
        val entry = waitFor { store.entries.value.firstOrNull { it.id == id && it.takes.size == 3 } }
        writes = 2
        val edit = entry.takes.map { EditTake.Keep(it.file) as EditTake } + EditTake.New(take(HELLO, seed = 50))
        assertEquals(SaveResult.Failed, store.update(id, "hullo", SpeakLanguage.ENGLISH, edit))
        assertEquals(3, store.files().size)
        delay(SETTLE_MS)
        val after = store.entries.value.single()
        assertEquals("hello", after.text)
        assertEquals(entry.takes.map { it.file }, after.takes.map { it.file })
    }

    @Test
    fun aSaveCutOffMidWayIsRemovedAtTheNextStart() = blocking {
        val first = store()
        assertTrue(first.add("hello", SpeakLanguage.ENGLISH, takes(HELLO, 1)) is SaveResult.Saved)
        first.close()
        // What an app closed mid-save leaves: a folder with no rows, and a stray file in a real folder.
        val orphan = File(root, "orphan").apply { mkdirs() }
        File(orphan, "1-x.wav").writeBytes(ByteArray(100))
        val real = first.files().first().parentFile!!
        File(real, "stray.wav").writeBytes(ByteArray(100))

        val second = store()
        waitFor { second.loaded.value.takeIf { it } }
        assertFalse(orphan.exists())
        assertFalse(File(real, "stray.wav").exists())
        assertEquals(3, second.files().size)
        assertEquals(1, second.entries.value.size)
    }

    @Test
    fun aDamagedRecordingIsSkippedAndTheWordStillMatches() = blocking {
        val store = store()
        assertTrue(store.add("hello", SpeakLanguage.ENGLISH, takes(HELLO, 1)) is SaveResult.Saved)
        assertTrue(store.add("water", SpeakLanguage.ENGLISH, takes(WATER, 2)) is SaveResult.Saved)
        val entry = waitFor { store.entries.value.firstOrNull { it.text == "hello" } }
        val broken = entry.takes.first()
        broken.file.writeBytes("not a wave file".toByteArray())
        assertNull(store.read(broken))
        assertNotNull(store.read(entry.takes[1]))

        val live = live(store) { _, _ -> true }
        waitUntil { live.qualities.value.size == 2 }
        hear(live, take(HELLO, seed = 904, stretch = 1.02))
        assertEquals(entry.id, waitFor { live.ui.value.pending }.id)
    }

    @Test
    fun twoSavesOfTheSameWordAtOnceKeepOne() = blocking {
        val store = store()
        val a = async(Dispatchers.IO) { store.add("hello", SpeakLanguage.ENGLISH, takes(HELLO, 1)) }
        val b = async(Dispatchers.IO) { store.add("Hello", SpeakLanguage.ENGLISH, takes(HELLO, 2)) }
        val results = listOf(a.await(), b.await())
        assertEquals(1, results.count { it is SaveResult.Saved })
        assertEquals(1, results.count { it == SaveResult.Duplicate })
        assertEquals(3, store.files().size)
        // The same text in another language is another word.
        assertTrue(store.add("hello", SpeakLanguage.GERMAN, takes(HELLO, 3)) is SaveResult.Saved)
    }

    /** Done when 3: with "confirm before speaking" on, the fake voice says nothing until Speak. */
    @Test
    fun withConfirmOnNothingIsSpokenWithoutTheConfirm() = blocking {
        settings.setMode(SpeakMode.CONFIRM)
        val store = store()
        assertTrue(store.add("hello", SpeakLanguage.ENGLISH, takes(HELLO, 1)) is SaveResult.Saved)
        assertTrue(store.add("water", SpeakLanguage.ENGLISH, takes(WATER, 2)) is SaveResult.Saved)
        // The real "speak for me" path: SpeakController with a fake voice.
        val voice = FakeSpeaker()
        val controller = withContext(Dispatchers.Main) {
            SpeakController(context, AppGraph.devices(context), SpeakSettings(context), LearnedWordStore(context, open = ::openWords), voice, scope)
        }
        val live = live(store, controller::sayPhrase)
        waitUntil { live.qualities.value.size == 2 }

        // Matched, then left alone well past the pause: nothing is said.
        hear(live, take(WATER, seed = 905))
        val p = waitFor { live.ui.value.pending }
        assertTrue(p.confirm)
        delay((DictionaryLive.PAUSE_SECONDS + 2) * 1_000L)
        assertTrue("said without a confirm: ${voice.said}", voice.said.isEmpty())
        assertNotNull(live.ui.value.pending)

        // "Not now": still nothing.
        withContext(Dispatchers.Main) { live.cancel() }
        delay(SETTLE_MS)
        assertTrue(voice.said.isEmpty())

        // Matched again, then Speak: said once, in Recent, and as a caption line.
        hear(live, take(WATER, seed = 906, stretch = 1.04))
        waitFor { live.ui.value.pending }
        withContext(Dispatchers.Main) { live.speakNow() }
        waitFor { voice.said.firstOrNull() }
        assertEquals(listOf("water"), voice.said)
        waitFor { controller.ui.value.recent.firstOrNull { it.text == "water" } }
        assertEquals(listOf("water"), spoken)
        context.deleteDatabase(WORDS_DB)
    }

    /** "Confirm first" chosen while a word counts down: it then waits for Speak too. */
    @Test
    fun confirmChosenDuringThePauseHoldsTheWord() = blocking {
        val store = store()
        assertTrue(store.add("hello", SpeakLanguage.ENGLISH, takes(HELLO, 1)) is SaveResult.Saved)
        assertTrue(store.add("water", SpeakLanguage.ENGLISH, takes(WATER, 2)) is SaveResult.Saved)
        val voice = FakeSpeaker()
        val live = live(store) { text, _ -> voice.speak(text) }
        waitUntil { live.qualities.value.size == 2 }
        // The switch happens on the main thread as soon as the word is pending, so it always lands
        // inside the 2 s pause; polling from this thread could miss the pause when the device lags.
        val seen = CompletableDeferred<PendingWord>()
        scope.launch {
            val p = live.ui.first { it.pending != null }.pending!!
            settings.setMode(SpeakMode.CONFIRM)
            seen.complete(p)
        }
        hear(live, take(HELLO, seed = 907))
        assertFalse(withTimeout(WAIT_MS) { seen.await() }.confirm)
        delay((DictionaryLive.PAUSE_SECONDS + 2) * 1_000L)
        assertTrue("said after switching to confirm: ${voice.said}", voice.said.isEmpty())
        assertTrue(live.ui.value.pending?.confirm == true)
    }

    /** The app closed or left mid-take: that take is dropped, earlier takes stay, nothing is stored. */
    @Test
    fun leavingMidRecordingKeepsNothing() = blocking {
        val store = store()
        var endless = false
        var seed = 0
        val source = {
            object : AudioSource {
                // A whole take that then ends, or a microphone that keeps going until it is stopped.
                override val frames = flow {
                    val samples = take(HELLO, seed = 600 + seed++)
                    var i = 0
                    while (endless || i < samples.size) {
                        val frame = ShortArray(FRAME) { k -> samples[(i + k) % samples.size] }
                        emit(frame)
                        i += FRAME
                        delay(FRAME_MS)
                    }
                }
            }
        }
        val teacher = withContext(Dispatchers.Main) { WordTeacher(store, source = source, scope = scope) }
        withContext(Dispatchers.Main) {
            teacher.startNew(SpeakLanguage.ENGLISH)
            teacher.setText("hello")
        }
        repeat(3) {
            withContext(Dispatchers.Main) { teacher.record() }
            waitUntil { !teacher.ui.value.recording }
        }
        assertEquals(3, teacher.ui.value.takes.size)

        // A fourth take, cut off when the app goes to the background.
        endless = true
        withContext(Dispatchers.Main) { teacher.record() }
        // Long enough to be kept as a take if it were not dropped (over a second of the word).
        delay(1_200)
        assertTrue(teacher.ui.value.recording)
        withContext(Dispatchers.Main) { teacher.discardRecording() }
        delay(SETTLE_MS)
        assertFalse(teacher.ui.value.recording)
        assertEquals(3, teacher.ui.value.takes.size)

        // Closed mid-take before Save: nothing is stored.
        withContext(Dispatchers.Main) { teacher.record() }
        waitUntil { teacher.ui.value.recording && teacher.ui.value.levels.isNotEmpty() }
        withContext(Dispatchers.Main) { teacher.close() }
        delay(SETTLE_MS)
        assertFalse(teacher.ui.value.open)
        assertTrue(store.files().isEmpty())
        assertTrue(store.entries.value.isEmpty())
    }

    // ---------- helpers ----------

    /** JUnit needs test methods that return nothing. */
    private fun blocking(block: suspend CoroutineScope.() -> Unit) = runBlocking { block() }

    private fun store(writeWav: (File, ShortArray) -> Unit = DictionaryStore::writeWavFile) =
        DictionaryStore(context, fileName = DB, root = root, writeWav = writeWav).also { stores.add(it) }

    private suspend fun live(store: DictionaryStore, speak: suspend (String, SpeakLanguage) -> Boolean) = withContext(Dispatchers.Main) {
        DictionaryLive(store, settings, speak, onSpoken = { spoken.add(it) }, scope = scope)
    }.also { l -> waitUntil { l.active.value } }

    private suspend fun hear(live: DictionaryLive, samples: ShortArray) = withContext(Dispatchers.Main) { live.hear(samples) }

    private fun openWords(c: android.content.Context): WordsDatabase = Room.databaseBuilder(c, WordsDatabase::class.java, WORDS_DB).build()

    private fun clean() {
        context.deleteDatabase(DB)
        context.deleteDatabase(WORDS_DB)
        root.deleteRecursively()
    }

    private suspend fun <T : Any> waitFor(value: () -> T?): T = withTimeoutOrNull(WAIT_MS) {
        var found = value()
        while (found == null) {
            delay(POLL_MS)
            found = value()
        }
        found
    } ?: throw AssertionError("timed out at lines ${Throwable().stackTrace.filter { it.className.contains("DictionaryStoreTest") }.map { it.lineNumber }}")

    private suspend fun waitUntil(test: () -> Boolean) {
        waitFor { if (test()) Unit else null }
    }

    /** Three takes of a word, each said a little differently. */
    private fun takes(tones: List<Double>, seed: Int) = listOf(
        take(tones, seed * 10 + 1),
        take(tones, seed * 10 + 2, stretch = 1.08, pitch = 1.02),
        take(tones, seed * 10 + 3, stretch = 0.94, pitch = 0.98),
    )

    /** A synthetic word: tones with harmonics, a little noise, and a tenth of a second of quiet each side. */
    private fun take(tones: List<Double>, seed: Int, stretch: Double = 1.0, pitch: Double = 1.0): ShortArray {
        val r = Random(seed)
        val segment = (0.16 * stretch * 16_000).toInt()
        val pad = 1_600
        val out = ShortArray(pad * 2 + segment * tones.size)
        for ((k, f0) in tones.withIndex()) {
            val f = f0 * pitch
            for (n in 0 until segment) {
                val t = n / 16_000.0
                val v = 6000 * sin(2 * PI * f * t) + 3000 * sin(2 * PI * 2 * f * t) + 1500 * sin(2 * PI * 3 * f * t)
                out[pad + k * segment + n] = v.toInt().toShort()
            }
        }
        for (i in out.indices) out[i] = (out[i] + (r.nextDouble() * 2 - 1) * 300).toInt().coerceIn(-32768, 32767).toShort()
        return out
    }

    private companion object {
        const val DB = "dictionary-test.db"
        const val WORDS_DB = "words-dict-test.db"
        const val WAIT_MS = 15_000L
        const val POLL_MS = 20L
        const val SETTLE_MS = 600L
        const val FRAME = 320
        const val FRAME_MS = 20L
        val HELLO = listOf(300.0, 500.0, 800.0)
        val WATER = listOf(400.0, 1200.0, 400.0)
    }
}
