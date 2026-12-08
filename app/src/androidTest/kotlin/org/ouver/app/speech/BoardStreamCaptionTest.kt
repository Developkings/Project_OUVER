package org.ouver.app.speech

import android.Manifest
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.AppGraph
import org.ouver.app.device.KableLink
import org.ouver.app.device.SavedDevice
import org.ouver.app.model.HttpsFetcher
import org.ouver.core.audio.BoardAudioSource
import org.ouver.core.device.Channel
import org.ouver.core.device.FakePeripheral
import org.ouver.core.device.LinkState
import org.ouver.core.model.InstallResult
import org.ouver.core.model.ModelCatalog
import org.ouver.core.model.ModelInstaller
import org.ouver.core.protocol.MicMode
import org.ouver.core.protocol.Mode
import org.ouver.core.speech.AudioSource
import org.ouver.core.speech.Caption
import org.ouver.core.speech.Language
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.util.Collections
import kotlin.random.Random

/**
 * Captions from the Ouver display's microphone (M06 Done when 2). [FakePeripheral], behind the app's
 * DeviceManager, plays the board stream recorded from the demo recording by the firmware's own code
 * (`firmware/tools/board-stream.c`, `board-stream-10001.bin`), at the board's timing; [BoardAudioSource]
 * decodes it for the Vosk engine. The caption must be the one the phone microphone path gives for the
 * same recording (VoskWavTest), also with 5% of the blocks lost on the way.
 */
@RunWith(AndroidJUnit4::class)
class BoardStreamCaptionTest {

    @get:Rule
    val grant: GrantPermissionRule = GrantPermissionRule.grant(
        *buildList {
            if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray(),
    )

    private val appContext = InstrumentationRegistry.getInstrumentation().targetContext
    private val testContext = InstrumentationRegistry.getInstrumentation().context
    private val devices = AppGraph.devices(appContext)
    private val fake = FakePeripheral()
    private val display = SavedDevice("AA:BB:CC:DD:EE:06", "Ouver")

    // The text VoskWavTest expects of the phone path for the same recording. The small model is unstable
    // on this clip: the WAV alone with 1 s of silence before it gives "no" for "nah", and the board's
    // stream (ADPCM plus its cut pauses) gives "cyril" for one "zero" (M06 diagnostic). So the board
    // path must come within MAX_WORD_EDITS words of it; a codec, gap or tail fault changes far more.
    private val expected = "one zero zero zero one nah no to i know zero one eight zero three"

    private fun assertCloseToExpected(heard: String) {
        val edits = wordEdits(expected.split(' '), heard.split(' ').filter { it.isNotEmpty() })
        assertTrue("heard \"$heard\", $edits word edits from \"$expected\"", edits <= MAX_WORD_EDITS)
    }

    /** Words to insert, delete or replace to turn [a] into [b] (Levenshtein distance over words). */
    private fun wordEdits(a: List<String>, b: List<String>): Int {
        var row = IntArray(b.size + 1) { it }
        for (i in 1..a.size) {
            val next = IntArray(b.size + 1)
            next[0] = i
            for (j in 1..b.size) {
                next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            row = next
        }
        return row[b.size]
    }

    /** One AUDIO packet of the recorded stream and the 20 ms frame at which the board sent it. */
    private class Recorded(val frame: Long, val packet: ByteArray)

    @Before
    fun setUp() = blocking {
        devices.forget()
        AppGraph.linkFactory = { _, _ -> fake }
    }

    @After
    fun tearDown() = blocking {
        devices.forget()
        AppGraph.linkFactory = { address, scope -> KableLink(address, scope) }
    }

    private fun blocking(block: suspend CoroutineScope.() -> Unit) = runBlocking { block() }

    @Test
    fun recordedBoardStreamGivesTheExpectedCaption() = blocking {
        assertCloseToExpected(captionOf(recorded()))
    }

    @Test
    fun recordedBoardStreamWithFivePercentLostGivesTheExpectedCaption() = blocking {
        val all = recorded()
        // A fixed seed, so every run loses the same blocks: 5% of them, never the first.
        val lost = (1 until all.size).shuffled(Random(6)).take(Math.round(all.size * 0.05).toInt()).toSet()
        assertEquals(18, lost.size)
        assertCloseToExpected(captionOf(all.filterIndexed { i, _ -> i !in lost }))
    }

    @Test
    fun aSourceStartedBeforeTheDisplayConnectsGetsItsStreamOnceConnected() = blocking {
        // Captions may start while the display is still connecting: the mode waits for the link.
        val job = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) { BoardAudioSource(devices).frames.collect { } }
        delay(200) // MODE stream sent while no display is connected
        devices.pair(display)
        withTimeout(WAIT_MS) { while (Mode(MicMode.STREAM) !in fake.received) delay(50) }
        job.cancelAndJoin()
        withTimeout(WAIT_MS) { while (fake.received.last() != Mode(MicMode.OFF)) delay(50) }
        // Stopped: a new connection is not asked for audio.
        devices.disconnect()
        val before = fake.received.size
        devices.connect()
        withTimeout(WAIT_MS) { devices.state.first { it is LinkState.Connected } }
        delay(300)
        assertTrue(fake.received.drop(before).none { it == Mode(MicMode.STREAM) })
    }

    /** Plays [packets] to the app at the board's timing and returns the final captions Vosk gave. */
    private suspend fun CoroutineScope.captionOf(packets: List<Recorded>): String {
        val installer = ModelInstaller(File(appContext.filesDir, "models"), HttpsFetcher)
        if (!installer.isInstalled(Language.ENGLISH)) {
            val result = withTimeout(600_000) {
                withContext(Dispatchers.IO) { installer.install(ModelCatalog.forLanguage(Language.ENGLISH)) }
            }
            assertTrue("model install failed: $result", result is InstallResult.Installed)
        }
        devices.pair(display)
        withTimeout(WAIT_MS) { devices.state.first { it is LinkState.Connected } }

        // The run ends at the silence that follows the last burst, so the engine finishes its sentence.
        val played = CompletableDeferred<Unit>()
        val board = BoardAudioSource(devices)
        val source = object : AudioSource {
            override val frames = board.frames.transformWhile { frame ->
                emit(frame)
                !(played.isCompleted && frame.size == TAIL_SAMPLES && frame.all { it.toInt() == 0 })
            }
        }
        val engine = VoskSpeechEngine { if (installer.isInstalled(it)) installer.modelDir(it) else null }
        val captions = Collections.synchronizedList(mutableListOf<Caption>())
        val collector = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) { engine.results.collect { captions += it } }
        engine.start(source, Language.ENGLISH)
        withTimeout(WAIT_MS) { while (Mode(MicMode.STREAM) !in fake.received) delay(20) }

        withContext(Dispatchers.Default) {
            var at = packets.first().frame
            for (p in packets) {
                delay((p.frame - at) * FRAME_MS)
                at = p.frame
                fake.notify(Channel.AUDIO, p.packet)
            }
        }
        played.complete(Unit)
        withTimeout(120_000) { engine.state.first { it == VoskSpeechEngine.State.IDLE } }
        collector.cancel()
        engine.close()

        assertNull("engine failed: ${engine.failure.value}", engine.failure.value)
        // Ending the source tells the board to stop sending audio.
        withTimeout(WAIT_MS) { while (fake.received.last() != Mode(MicMode.OFF)) delay(20) }
        return captions.filter { it.isFinal }.joinToString(" ") { it.text }.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
    }

    /** Reads the recorded stream: records of [frame u32 LE][length u16 LE][packet]. */
    private fun recorded(): List<Recorded> {
        val out = ArrayList<Recorded>()
        DataInputStream(testContext.assets.open("board-stream-10001.bin").buffered()).use { input ->
            while (true) {
                val frame = try {
                    Integer.reverseBytes(input.readInt()).toLong() and 0xFFFFFFFFL
                } catch (_: EOFException) {
                    break
                }
                val length = java.lang.Short.reverseBytes(input.readShort()).toInt() and 0xFFFF
                out += Recorded(frame, ByteArray(length).also { input.readFully(it) })
            }
        }
        assertEquals(365, out.size)
        return out
    }

    private companion object {
        const val WAIT_MS = 10_000L
        const val FRAME_MS = 20L
        /** BoardAudioSource's default tail: 800 ms at 16 kHz. */
        const val TAIL_SAMPLES = 12_800
        /** 2 of 15 words; the diagnostic runs differed by 1. */
        const val MAX_WORD_EDITS = 2
    }
}
