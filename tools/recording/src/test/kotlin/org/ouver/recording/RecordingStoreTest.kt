package org.ouver.recording

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.ouver.core.speech.Language
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

class RecordingStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun take(index: Int, n: Int, speaker: Int = 1, session: Int = 1, heard: String? = null) =
        Take(speaker, session, Language.ENGLISH, index, "p$index", PromptKind.WORD, n, 100, heard)

    private fun samples(seed: Int) = ShortArray(1_600) { (it * seed).toShort() }

    @Test
    fun keptTakesSurviveAReload() {
        val root = tmp.newFolder()
        val store = RecordingStore(root)
        assertEquals(emptyList<Take>(), store.load())
        store.keep(take(1, 1), samples(3))
        store.keep(take(1, 2), samples(5))
        val again = RecordingStore(root)
        assertEquals(listOf(take(1, 1), take(1, 2)), again.load())
        assertEquals(2, again.pending().size)
        assertTrue(again.sizeBytes() > 2 * 3_200)
    }

    @Test
    fun keepingTheSameTakeAgainReplacesIt() {
        val store = RecordingStore(tmp.newFolder()).also { it.load() }
        store.keep(take(1, 1), samples(3))
        store.keep(take(1, 1).copy(durationMs = 999), samples(7))
        assertEquals(1, store.takes().size)
        assertEquals(999, store.takes()[0].durationMs)
    }

    @Test
    fun failedWriteChangesNothingAndLeavesNoFile() {
        val root = tmp.newFolder()
        val store = RecordingStore(root).also { it.load() }
        store.keep(take(1, 1), samples(3))
        // A file where the speaker's folder should be makes the WAV write fail.
        File(root, "takes/s02").writeText("in the way")
        try {
            store.keep(take(1, 1, speaker = 2), samples(3))
            fail("write did not fail")
        } catch (e: IOException) {
            // expected
        }
        assertEquals(listOf(take(1, 1)), store.takes())
        assertEquals(listOf(take(1, 1)), RecordingStore(root).load())
        assertTrue(root.walk().none { it.name.endsWith(".tmp") })
    }

    @Test
    fun failedTakeListWriteRemovesTheNewWav() {
        val root = tmp.newFolder()
        val store = RecordingStore(root).also { it.load() }
        // A folder named like the take list's temporary file makes the list write fail.
        File(root, Manifest.FILE + ".tmp").mkdirs()
        File(root, Manifest.FILE + ".tmp/x").writeText("x")
        try {
            store.keep(take(1, 1), samples(3))
            fail("write did not fail")
        } catch (e: IOException) {
            // expected
        }
        assertEquals(emptyList<Take>(), store.takes())
        assertFalse(store.file(take(1, 1)).exists())
    }

    @Test
    fun damagedTakeListIsKeptAsideNotOverwritten() {
        val root = tmp.newFolder()
        File(root, Manifest.FILE).writeText("garbage")
        val store = RecordingStore(root)
        assertEquals(emptyList<Take>(), store.load())
        val aside = store.damagedCopy
        assertNotNull(aside)
        assertEquals("garbage", aside!!.readText())
        store.keep(take(1, 1), samples(3))
        assertEquals("garbage", aside.readText())
    }

    @Test
    fun takesWithoutTheirWavAreDropped() {
        val root = tmp.newFolder()
        val store = RecordingStore(root).also { it.load() }
        store.keep(take(1, 1), samples(3))
        store.keep(take(2, 1), samples(3))
        store.file(take(2, 1)).delete()
        assertEquals(listOf(take(1, 1)), RecordingStore(root).load())
        assertNull(RecordingStore(root).damagedCopy)
    }

    @Test
    fun heardTextIsSavedAndClearsPending() {
        val root = tmp.newFolder()
        val store = RecordingStore(root).also { it.load() }
        store.keep(take(1, 1), samples(3))
        assertTrue(store.setHeard(take(1, 1).key, "p one"))
        assertFalse(store.setHeard("9/9/9/9", "x"))
        assertEquals(emptyList<Take>(), store.pending())
        assertEquals("p one", RecordingStore(root).load().single().heard)
    }

    @Test
    fun exportWritesOneZipAndReplacesTheLastOne() {
        val store = RecordingStore(tmp.newFolder()).also { it.load() }
        val dir = tmp.newFolder("exports")
        try {
            store.export(dir, "a.zip")
            fail("empty export allowed")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("no takes"))
        }
        store.keep(take(1, 1, heard = "p1"), samples(3))
        store.keep(take(1, 1, speaker = 2), samples(4))
        store.export(dir, "a.zip")
        val zip = store.export(dir, "b.zip")
        assertEquals(listOf("b.zip"), dir.list()!!.toList())
        SessionArchive.read(zip).use { a ->
            assertEquals(store.takes(), a.takes)
            assertArrayEquals(samples(4), a.samples(take(1, 1, speaker = 2)))
        }
    }

    @Test
    fun failedExportLeavesNoFile() {
        val root = tmp.newFolder()
        val store = RecordingStore(root).also { it.load() }
        store.keep(take(1, 1), samples(3))
        store.file(take(1, 1)).delete() // the take vanished after loading
        val dir = tmp.newFolder("exports")
        try {
            store.export(dir, "a.zip")
            fail("export of a missing file succeeded")
        } catch (e: IOException) {
            // expected
        }
        assertEquals(emptyList<String>(), dir.list()!!.toList())
    }

    @Test
    fun takesKeptFromTwoThreadsAreAllSaved() {
        val root = tmp.newFolder()
        val store = RecordingStore(root).also { it.load() }
        val threads = (1..2).map { speaker ->
            thread { for (n in 1..5) store.keep(take(1, n, speaker = speaker), samples(n)) }
        }
        threads.forEach { it.join() }
        assertEquals(10, RecordingStore(root).load().size)
    }

    @Test
    fun sessionChoiceFollowsSpeakersSessionsAndLanguages() {
        val en = Language.ENGLISH
        val pt = Language.PORTUGUESE
        assertEquals(SessionChoice(1, 1, pt), SessionChoice.resume(emptyList(), pt))
        val all = listOf(take(1, 1, speaker = 1, session = 1), take(1, 1, speaker = 1, session = 2), take(1, 1, speaker = 3, session = 1))
        assertEquals(SessionChoice(3, 1, en), SessionChoice.resume(all, pt))
        assertEquals(listOf(1, 3), SessionChoice.speakers(all))
        assertEquals(4, SessionChoice.nextSpeaker(all))
        assertEquals(listOf(1, 2), SessionChoice.sessions(all, 1))
        assertEquals(3, SessionChoice.nextSession(all, 1))
        assertEquals(1, SessionChoice.nextSession(all, 7))
        // A session with English takes does not turn Portuguese: a new session starts.
        assertEquals(SessionChoice(1, 3, pt), SessionChoice(1, 2, en).withLanguage(all, pt))
        // An empty session simply changes language.
        assertEquals(SessionChoice(1, 3, pt), SessionChoice(1, 3, en).withLanguage(all, pt))
        assertEquals(SessionChoice(1, 2, en), SessionChoice(3, 1, en).withSpeaker(all, 1))
        assertEquals(SessionChoice(5, 1, pt), SessionChoice(3, 1, pt).withSpeaker(all, 5))
        assertEquals(SessionChoice(1, 1, en), SessionChoice(1, 2, pt).withSession(all, 1))
    }

    @Test
    fun progressWalksPromptsInOrderFiveTakesEach() {
        val prompts = listOf(Prompt("a", PromptKind.WORD), Prompt("b", PromptKind.SYLLABLE))
        assertEquals(SessionProgress.Position(1, 1), SessionProgress.next(prompts, emptyList()))
        val four = (1..4).map { take(1, it) }
        assertEquals(SessionProgress.Position(1, 5), SessionProgress.next(prompts, four))
        val five = four + take(1, 5)
        assertEquals(SessionProgress.Position(2, 1), SessionProgress.next(prompts, five))
        assertEquals(5, SessionProgress.taken(five, 1))
        val all = five + (1..5).map { take(2, it) }
        assertNull(SessionProgress.next(prompts, all))
    }
}
