package org.ouver.app.trainer

import android.content.Context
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.core.speech.AudioSource
import org.ouver.core.trainer.ExerciseLoader
import org.ouver.core.trainer.ExerciseSet
import org.ouver.core.trainer.ProgressStore
import org.ouver.core.trainer.TrainerLanguage
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * M09b Done when 4: the practice-aid notice shows before first use, and nothing is heard until it is
 * accepted. Failure paths: a damaged notice entry shows it again; the app closed while it shows
 * brings it back next time. The microphone is a silent fake that counts how often it is opened.
 */
@RunWith(AndroidJUnit4::class)
class TrainerNoticeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val executor = Executors.newSingleThreadExecutor()
    private val main = executor.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + main)
    private val opened = AtomicInteger()
    private lateinit var dir: File
    private lateinit var prefs: String

    @Before
    fun setUp() {
        dir = File(context.cacheDir, "notice-test-${UUID.randomUUID()}")
        prefs = "notice-test-${UUID.randomUUID()}"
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

    /** Silence, frame after frame, for as long as it is listened to. */
    private val silence = object : AudioSource {
        override val frames: Flow<ShortArray> = flow {
            while (true) {
                emit(ShortArray(FRAME))
                delay(FRAME_MS)
            }
        }
    }

    /** A new controller over the same files, as after the app was closed and opened again. */
    private fun controller() = TrainerController(
        ProgressStore(dir), { set }, TrainerSettings(context, prefs), NoHaptics, { true },
        source = { opened.incrementAndGet(); silence }, scope = scope,
    )

    private suspend fun <T> onMain(block: () -> T): T = withContext(main) { block() }

    /** Opens the trainer and waits until its exercises are loaded. */
    private suspend fun entered(): TrainerController {
        val c = onMain { controller() }
        onMain { c.enter() }
        withTimeout(10_000) { c.ui.first { it.loaded } }
        return c
    }

    @Test
    fun noticeShowsBeforeFirstUseAndNothingIsHeard() = runBlocking {
        val c = entered()
        assertTrue("notice shows on first use", c.ui.value.notice)
        onMain { c.listen() }
        delay(SETTLE_MS)
        assertFalse("not listening behind the notice", c.ui.value.listening)
        assertEquals("microphone never opened", 0, opened.get())
        onMain { c.leave() }
    }

    @Test
    fun acceptingStartsListeningAndIsRemembered() = runBlocking {
        val c = entered()
        onMain { c.acceptNotice() }
        withTimeout(10_000) { c.ui.first { it.listening } }
        assertFalse(c.ui.value.notice)
        onMain { c.leave() }
        assertFalse("not shown again after it was accepted", entered().ui.value.notice)
    }

    @Test
    fun damagedNoticeEntryShowsItAgain() = runBlocking {
        // A wrongly typed entry where a yes or no is expected.
        context.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit().putString(KEY, "damaged").commit()
        assertTrue("a damaged entry shows the notice", entered().ui.value.notice)
        assertEquals(0, opened.get())
    }

    @Test
    fun appClosedWhileTheNoticeShowsBringsItBack() = runBlocking {
        val c = entered()
        assertTrue(c.ui.value.notice)
        onMain { c.leave() }
        assertTrue("shown again next time", entered().ui.value.notice)
        assertEquals(0, opened.get())
    }

    @Test
    fun theAidLineShowsItAgainAndStopsListening() = runBlocking {
        TrainerSettings(context, prefs).setNoticeSeen()
        val c = entered()
        withTimeout(10_000) { c.ui.first { it.listening } }
        onMain { c.showNotice() }
        assertTrue(c.ui.value.notice)
        assertFalse("listening stops while the notice shows", c.ui.value.listening)
        onMain { c.leave() }
    }

    private companion object {
        const val KEY = "notice_seen"
        const val FRAME = 320
        const val FRAME_MS = 20L
        const val SETTLE_MS = 1_000L
        val SET = listOf(
            "format\t1",
            "language\ten",
            "id\tkind\tconsonant\tvowel\tscored\tdrawing\tstring",
            "da\tsyllable\td\ta\tyes\tmouth_d\ttrainer_test_da",
            "dog\tword\td\t-\tyes\tmouth_d\ttrainer_test_dog",
        ).joinToString("\n")
    }
}
