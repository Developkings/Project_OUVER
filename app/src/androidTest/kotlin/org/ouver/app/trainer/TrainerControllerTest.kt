package org.ouver.app.trainer

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.audio.MicrophoneUnavailableException
import org.ouver.core.audio.WavReader
import org.ouver.core.speech.AudioSource
import org.ouver.core.trainer.ExerciseLoader
import org.ouver.core.trainer.ExerciseSet
import org.ouver.core.trainer.ProgressStore
import org.ouver.core.trainer.TrainerLanguage
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * M09a Done when 3, the trainer's phase-2 paths, on a device: the app closed mid-exercise, and the
 * microphone busy or refused. The microphone is replaced by recorded takes (tests/fixtures/audio/
 * trainer), so the controller runs its real meter, segmenter, analysis, map and store.
 */
@RunWith(AndroidJUnit4::class)
class TrainerControllerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val assets = InstrumentationRegistry.getInstrumentation().context.assets
    // One thread, as the main thread is in the app: the controller's state is not shared across threads.
    private val executor = Executors.newSingleThreadExecutor { Thread(it, MAIN_THREAD) }
    private val main = executor.asCoroutineDispatcher()
    private val errors = java.util.Collections.synchronizedList(ArrayList<String>())
    private val scope = CoroutineScope(SupervisorJob() + main + kotlinx.coroutines.CoroutineExceptionHandler { _, e -> errors += e.toString() })
    private lateinit var dir: File
    private lateinit var prefs: String

    @Before
    fun setUp() {
        dir = File(context.cacheDir, "trainer-test-${UUID.randomUUID()}")
        prefs = "trainer-test-${UUID.randomUUID()}"
        // M09b: these paths start after the practice-aid notice was accepted (TrainerNoticeTest covers it).
        TrainerSettings(context, prefs).setNoticeSeen()
    }

    @After
    fun tearDown() {
        scope.cancel()
        executor.shutdownNow()
        dir.deleteRecursively()
        context.deleteSharedPreferences(prefs)
    }

    private val set: ExerciseSet by lazy {
        val result = ExerciseLoader.load(SET, TrainerLanguage.EN)
        (result as? ExerciseLoader.Result.Ok)?.set ?: error("test set refused: $result")
    }

    private object NoHaptics : Haptics {
        override val available = false
        override fun play(pattern: LongArray) = Unit
    }

    private fun controller(hasMic: () -> Boolean = { true }, source: () -> AudioSource): Pair<TrainerController, ProgressStore> {
        val store = ProgressStore(dir)
        return TrainerController(store, { set }, TrainerSettings(context, prefs), NoHaptics, hasMic, source = source, scope = scope) to store
    }

    private suspend fun <T> onMain(block: () -> T): T = withContext(main) { block() }

    private suspend fun TrainerController.await(what: String, ms: Long = 10_000, test: (TrainerUi) -> Boolean): TrainerUi {
        // The states passed through, so a timeout says where the controller stopped.
        val seen = java.util.Collections.synchronizedList(ArrayList<String>())
        val watch = scope.launch {
            ui.collect { u ->
                val s = "L${u.listening.b()}A${u.analysing.b()}S${(u.reading?.sounding == true).b()}R${(u.result != null).b()}"
                if (seen.lastOrNull() != s) seen += s
            }
        }
        return try {
            withTimeout(ms) { ui.first(test) }
        } catch (e: Exception) {
            throw AssertionError("timed out waiting for $what; last state ${ui.value}; states ${seen.joinToString(" ")}", e)
        } finally {
            watch.cancel()
        }
    }

    private fun Boolean.b() = if (this) 1 else 0

    /**
     * A take between stretches of its own quietest 40 ms (the room it was recorded in), cut in
     * 320-sample frames. Frames up to [pauseAt] go out at once; the rest wait for [gate].
     */
    private class TakeSource(take: ShortArray, private val pauseAt: Int, private val gate: CompletableDeferred<Unit>?) : AudioSource {
        val sentAfterGate = AtomicInteger()
        val samples: ShortArray

        /** The threads the frames were taken on: the live meter and segmenter run on the same ones. */
        val threads: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

        init {
            val room = quietest(take)
            val pad = ShortArray(ROOM_SAMPLES) { room[it % room.size] }
            samples = pad + take + pad
        }

        override val frames: Flow<ShortArray> = flow {
            var i = 0
            while (i < samples.size) {
                if (gate != null && i >= pauseAt) {
                    gate.await()
                    sentAfterGate.incrementAndGet()
                }
                threads += Thread.currentThread().name
                emit(samples.copyOfRange(i, minOf(i + FRAME, samples.size)))
                i += FRAME
                // About real time, so the controller sees the frames arrive as from a microphone.
                delay(FRAME_MS)
            }
        }

        private fun quietest(take: ShortArray): ShortArray {
            var best = 0
            var bestEnergy = Long.MAX_VALUE
            var start = 0
            while (start + WINDOW <= take.size) {
                var e = 0L
                for (j in start until start + WINDOW) e += take[j].toLong() * take[j]
                if (e < bestEnergy) {
                    bestEnergy = e
                    best = start
                }
                start += WINDOW / 2
            }
            return take.copyOfRange(best, best + WINDOW)
        }
    }

    private fun take(name: String): ShortArray = assets.open("trainer/$name.wav").use { WavReader.readSamples(it) }

    /** Control for the next test: the same take, not cut off, gives a result and saves the reached sound. */
    @Test
    fun aWholeTakeGivesAResult() = runBlocking {
        val source = TakeSource(take(TAKE), Int.MAX_VALUE, null)
        val (c, store) = controller { source }
        // How long the analysis of the whole take takes on this device, for the failure message.
        val t0 = System.nanoTime()
        org.ouver.core.trainer.AttemptAnalyzer.analyze(source.samples)
        val analyzeMs = (System.nanoTime() - t0) / 1_000_000
        android.util.Log.i("TrainerControllerTest", "analysis of the padded take: $analyzeMs ms")
        val t1 = System.nanoTime()
        onMain { c.enter() }
        val done = try {
            c.await("a result (analysis alone $analyzeMs ms)", ms = 60_000) { it.result != null }
        } catch (e: AssertionError) {
            throw AssertionError("${e.message}; coroutine errors $errors", e)
        }
        val takeMs = source.samples.size / 16L
        val resultMs = (System.nanoTime() - t1) / 1_000_000
        // The take's sound ends one room stretch before the end of the samples.
        val endMs = (source.samples.size - ROOM_SAMPLES) / 16L
        android.util.Log.i("TrainerControllerTest", "result $resultMs ms after start, ${resultMs - endMs} ms after the take's end, for $takeMs ms of audio")
        // The meter and segmenter work every 20 ms; on the main thread they hold up the screen and fall behind.
        assertFalse("meter ran on the main thread: ${source.threads}", MAIN_THREAD in source.threads)
        assertEquals("da", done.exercise?.id)
        assertTrue("the take of da matches da: ${done.result}", done.result!!.decision.matched)
        // The save runs after the result, on its own: polled, as it changes no state the screen shows.
        withTimeout(5_000) { while (!store.file.exists()) delay(50) }
        onMain { c.leave() }
    }

    /** Done when 3: the app closed mid-exercise drops the attempt, unscored, and lets the microphone go. */
    @Test
    fun closingMidExerciseDropsTheAttempt() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val whole = take(TAKE)
        // Cut in the middle of the take: the pop and the start of the vowel are heard, the rest is not.
        val source = TakeSource(whole, ROOM_SAMPLES + whole.size / 2, gate)
        val (c, store) = controller { source }
        onMain { c.enter() }
        c.await("the sound to be heard") { it.reading?.sounding == true }
        onMain { c.leave() }
        val after = c.ui.value
        assertFalse("not listening after leaving", after.listening)
        assertNull("no reading kept", after.reading)
        // The rest of the take comes; nothing may hear it.
        gate.complete(Unit)
        delay(SETTLE_MS)
        assertEquals("no frame read after leaving", 0, source.sentAfterGate.get())
        val ui = c.ui.value
        assertNull("no result for a cut-off attempt", ui.result)
        assertFalse(ui.analysing)
        assertFalse("nothing saved", store.file.exists())
        assertTrue("nothing reached", ui.progress.of(TrainerLanguage.EN).reached.isEmpty())
    }

    /** Done when 3: a busy microphone shows its card and nothing is heard; trying again once free listens. */
    @Test
    fun aBusyMicrophoneShowsItsCardAndTryAgainListens() = runBlocking {
        var busy = true
        val gate = CompletableDeferred<Unit>()
        val good = TakeSource(take(TAKE), 0, gate)
        val (c, _) = controller {
            if (busy) throw MicrophoneUnavailableException("held by another app") else good
        }
        onMain { c.enter() }
        val shown = c.await("the busy card") { it.mic == MicProblem.BUSY }
        assertFalse(shown.listening)
        assertNull(shown.result)
        busy = false
        onMain { c.listen() }
        val again = c.await("listening again") { it.listening }
        assertNull("the card goes once the microphone opens", again.mic)
        onMain { c.leave() }
    }

    /** Done when 3: a refused microphone shows its card and the microphone is never opened; allowing it listens. */
    @Test
    fun aRefusedMicrophoneIsNeverOpened() = runBlocking {
        var allowed = false
        val opened = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        val good = TakeSource(take(TAKE), 0, gate)
        val (c, _) = controller(hasMic = { allowed }) { opened.incrementAndGet(); good }
        onMain { c.enter() }
        val shown = c.await("the refused card") { it.mic == MicProblem.DENIED }
        delay(SETTLE_MS)
        assertEquals("the microphone is not opened without permission", 0, opened.get())
        assertFalse(c.ui.value.listening)
        // The refusal from the permission dialog itself keeps the card.
        onMain { c.micDenied() }
        assertEquals(MicProblem.DENIED, c.ui.value.mic)
        assertNotNull(shown.exercise)
        allowed = true
        onMain { c.enter() }
        val again = c.await("listening once allowed") { it.listening }
        assertNull(again.mic)
        // "listening" is set before the recorder's coroutine opens the source, so wait for the open.
        withTimeout(5_000) { while (opened.get() == 0) delay(20) }
        delay(SETTLE_MS)
        assertEquals(1, opened.get())
        onMain { c.leave() }
    }

    // M09d Done when 4: best takes and the comparison references.

    /** A controller with a clock that moves on each read, and the given model voice. */
    private fun controllerM09d(
        voice: ModelVoice,
        writer: (File, ByteArray) -> Unit = ProgressStore::writeAndSync,
        source: () -> AudioSource,
    ): Pair<TrainerController, ProgressStore> {
        val store = ProgressStore(dir, writer)
        var now = 1_000L
        return TrainerController(
            store, { set }, TrainerSettings(context, prefs), NoHaptics, { true }, source = source, scope = scope,
            clock = { now += 1_000; now }, modelVoice = voice,
        ) to store
    }

    /** Plants a best take of da at [tier], recorded at [atMs], with [samples] as its recording. */
    private fun plantBest(store: ProgressStore, tier: Int, atMs: Long, samples: ShortArray) {
        val lp = org.ouver.core.trainer.LanguageProgress(best = mapOf("da" to org.ouver.core.trainer.BestTake(tier, atMs)))
        assertEquals(ProgressStore.Saved.Ok, store.save(org.ouver.core.trainer.TrainerProgress(mapOf(TrainerLanguage.EN to lp))))
        assertTrue(store.best.save(TrainerLanguage.EN, "da", samples))
    }

    /** The best take of da as the progress file records it, read without touching the store's files. */
    private fun ProgressStore.bestOnDisk(): org.ouver.core.trainer.BestTake? {
        val text = runCatching { file.readText() }.getOrNull() ?: return null
        val d = org.ouver.core.trainer.ProgressCodec.decode(text) as? org.ouver.core.trainer.ProgressCodec.Decoded.Ok ?: return null
        return d.progress.of(TrainerLanguage.EN).best["da"]
    }

    /** One take of da through the controller, from listening to its result. */
    private suspend fun TrainerController.oneTake(what: String): TrainerUi {
        val ui = await(what, ms = 60_000) { it.result != null }
        assertTrue("the take of da matches da: ${ui.result}", ui.result!!.decision.matched)
        return ui
    }

    /** Done when 4: the first heard take becomes the best; an equal take does not replace it. */
    @Test
    fun theBestTakeIsKeptAndNotReplacedByAnEqualOne() = runBlocking {
        val (c, store) = controllerM09d(NoModelVoice) { TakeSource(take(TAKE), Int.MAX_VALUE, null) }
        onMain { c.enter() }
        val first = c.oneTake("the first take").progress.of(TrainerLanguage.EN).best["da"]
        assertEquals("a matched take is tier 2", 2, first?.tier)
        val file = store.best.file(TrainerLanguage.EN, "da")
        withTimeout(5_000) { while (store.bestOnDisk() != first || !file.isFile) delay(50) }
        val bytes = file.readBytes()
        // A second take just as good: the best take and its recording stay as they are.
        onMain { c.tryAgain() }
        c.await("listening again") { it.result == null }
        val second = c.oneTake("the second take")
        assertEquals("an equal take does not replace the best", first, second.progress.of(TrainerLanguage.EN).best["da"])
        delay(SETTLE_MS)
        assertEquals(first, store.bestOnDisk())
        assertTrue("the recording is the first take's", bytes.contentEquals(file.readBytes()))
        onMain { c.leave() }
    }

    /** Done when 4: a better take replaces the best one, record and recording together. */
    @Test
    fun aBetterTakeReplacesTheBestOne() = runBlocking {
        val (c, store) = controllerM09d(NoModelVoice) { TakeSource(take(TAKE), Int.MAX_VALUE, null) }
        val old = ShortArray(8_000) { (it % 50 * 100).toShort() }
        plantBest(store, tier = 1, atMs = 500L, samples = old)
        onMain { c.enter() }
        val best = c.oneTake("a better take").progress.of(TrainerLanguage.EN).best["da"]
        assertEquals(2, best?.tier)
        val file = store.best.file(TrainerLanguage.EN, "da")
        withTimeout(5_000) { while (store.bestOnDisk() != best) delay(50) }
        val saved = file.inputStream().use { WavReader.readSamples(it) }
        assertFalse("the recording was replaced", saved.contentEquals(old))
        onMain { c.leave() }
    }

    /**
     * Failure path: the disk refuses the best take's recording. The message shows, the take is not
     * recorded as best (screen and file), the reached sound is still saved, and no work file is left.
     */
    @Test
    fun aRefusedBestTakeWriteShowsTheMessageAndRecordsNoBest() = runBlocking {
        val refuseWav: (File, ByteArray) -> Unit = { f, bytes ->
            if (f.name.endsWith(".wav.tmp")) throw IOException("storage full") else ProgressStore.writeAndSync(f, bytes)
        }
        val (c, store) = controllerM09d(NoModelVoice, refuseWav) { TakeSource(take(TAKE), Int.MAX_VALUE, null) }
        onMain { c.enter() }
        c.oneTake("a take whose recording is refused")
        val failed = c.await("the save-failed message") { it.message == TrainerMessage.SAVE_FAILED }
        assertNull("the screen shows no best take", failed.progress.of(TrainerLanguage.EN).best["da"])
        delay(SETTLE_MS)
        assertNull("the file records no best take", store.bestOnDisk())
        assertTrue("the reached sound is still saved", store.file.readText().contains("reached\ten\t"))
        val langDir = store.best.file(TrainerLanguage.EN, "da").parentFile!!
        assertEquals("no recording or work file left", emptyList<String>(), langDir.list().orEmpty().toList())
        onMain { c.leave() }
    }

    /**
     * Done when 4: with no offline voice the message shows and the best take is used. The take
     * becomes the best, so the reference is the best take it replaced.
     */
    @Test
    fun withNoOfflineVoiceTheBestTakeIsUsed() = runBlocking {
        val asked = AtomicInteger()
        val noVoice = object : ModelVoice {
            override suspend fun say(language: TrainerLanguage, text: String, key: String): ShortArray? {
                asked.incrementAndGet()
                return null
            }
        }
        val (c, store) = controllerM09d(noVoice) { TakeSource(take(TAKE), Int.MAX_VALUE, null) }
        // The planted best take is a real take of da, so it has a strip to compare with.
        plantBest(store, tier = 1, atMs = 500L, samples = take(TAKE))
        onMain { c.enter() }
        val result = c.oneTake("a take to compare")
        assertTrue("the result offers Compare", result.canCompare)
        onMain { c.compare() }
        val best = c.await("the best take as reference") { it.compare?.loading == false }.compare!!
        assertEquals(TrainerPage.COMPARE, c.ui.value.page)
        assertTrue("the model voice is offered: da is not reached before this take", best.modelOffered)
        assertEquals(CompareReference.BEST, best.reference)
        assertEquals("the replaced best take is the reference", 500L, best.referenceAtMs)
        assertNotNull(best.comparison)
        onMain { c.compareWith(CompareReference.MODEL) }
        val fallback = c.await("the no-voice fallback") { it.compare?.loading == false }.compare!!
        assertTrue("the voice was asked", asked.get() > 0)
        assertTrue("the message shows", fallback.noVoice)
        assertTrue(context.getString(org.ouver.app.R.string.trainer_no_voice, "English").contains("English"))
        assertEquals("the best take is used", CompareReference.BEST, fallback.reference)
        assertEquals(500L, fallback.referenceAtMs)
        assertNotNull(fallback.referenceStrip)
        assertFalse(fallback.noBest)
        // Back to the result, and nothing was listened to while comparing.
        onMain { c.closeCompare() }
        assertEquals(TrainerPage.PRACTICE, c.ui.value.page)
        assertNotNull(c.ui.value.result)
        onMain { c.leave() }
    }

    private companion object {
        const val TAKE = "zira-stop-dah-medium"
        const val MAIN_THREAD = "trainer-test-main"
        const val FRAME = 320
        const val FRAME_MS = 20L
        const val WINDOW = 640
        const val ROOM_SAMPLES = 12_800
        const val SETTLE_MS = 1_500L

        // The test set of tests/fixtures/trainer/exercises-test-en.tsv, inline so the app's assets stay as they are.
        val SET = listOf(
            "format\t1",
            "language\ten",
            "id\tkind\tconsonant\tvowel\tscored\tdrawing\tstring",
            "da\tsyllable\td\ta\tyes\tmouth_d\ttrainer_test_da",
            "ta\tsyllable\tt\ta\tyes\tmouth_t\ttrainer_test_ta",
            "sa\tsyllable\ts\ta\tyes\tmouth_s\ttrainer_test_sa",
            "tha\tsyllable\tth\ta\tno\tmouth_th\ttrainer_test_tha",
            "dog\tword\td\t-\tyes\tmouth_d\ttrainer_test_dog",
            "toe\tword\tt\to\tyes\tmouth_t\ttrainer_test_toe",
            "thin\tword\tth\t-\tno\tmouth_th\ttrainer_test_thin",
        ).joinToString("\n")
    }
}
