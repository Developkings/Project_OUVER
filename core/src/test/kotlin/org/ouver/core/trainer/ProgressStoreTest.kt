package org.ouver.core.trainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class ProgressStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private val calibration = VowelCalibration(
        TrainerLanguage.EN,
        mapOf("i" to VowelPoint(300.0, 2300.0), "e" to VowelPoint(500.0, 1900.0), "a" to VowelPoint(750.0, 1250.0),
            "o" to VowelPoint(480.0, 880.0), "u" to VowelPoint(320.0, 900.0)),
    )
    private val progress = TrainerProgress()
        .with(TrainerLanguage.EN, LanguageProgress(
            reached = mapOf("syl:d+a" to Reached(1733400000000, 3, false), "syl:t+a" to Reached(1733400001000, 1, true), "word:dog" to Reached(5, 1, false)),
            practised = mapOf("syl:th+a" to 2),
            calibration = calibration,
            sibilants = SibilantCalibration(5200.0, 3100.0),
        ))
        .with(TrainerLanguage.PT, LanguageProgress(reached = mapOf("syl:+a" to Reached(7, 1, false))))

    private fun store(writer: (File, ByteArray) -> Unit = ProgressStore::writeAndSync) = ProgressStore(tmp.root, writer, clock = { 42 })

    @Test
    fun progressSurvivesASaveAndALoad() {
        assertEquals(ProgressStore.Saved.Ok, store().save(progress))
        assertEquals(ProgressStore.Loaded.Fresh(progress), store().load())
        assertEquals(ProgressStore.Loaded.Fresh(TrainerProgress()), ProgressStore(File(tmp.root, "none")).load())
    }

    /** Done when 3: a refused write leaves the old progress whole, no half file, and says why. */
    @Test
    fun aRefusedWriteKeepsTheOldProgressWhole() {
        val old = TrainerProgress().with(TrainerLanguage.EN, LanguageProgress(reached = mapOf("syl:d+a" to Reached(1, 1, false))))
        assertEquals(ProgressStore.Saved.Ok, store().save(old))
        val before = store().file.readBytes()

        val failing = store { file, bytes ->
            file.writeBytes(bytes.copyOf(bytes.size / 2)) // half written, then the disk refuses
            throw IOException("No space left on device")
        }
        val result = failing.save(progress)
        assertEquals(ProgressStore.Saved.Failed("No space left on device"), result)
        assertTrue("old file unchanged", before.contentEquals(store().file.readBytes()))
        assertEquals(listOf(ProgressStore.FILE_NAME), tmp.root.list()!!.toList())
        assertEquals(ProgressStore.Loaded.Fresh(old), store().load())
    }

    @Test
    fun aHalfFileLeftByACrashIsNeverTrusted() {
        assertEquals(ProgressStore.Saved.Ok, store().save(progress))
        File(tmp.root, ProgressStore.FILE_NAME + ".tmp").writeText("app\torg.ouver.app\nkind\ttrainer-pro")
        assertEquals(ProgressStore.Loaded.Fresh(progress), store().load())
        assertFalse(File(tmp.root, ProgressStore.FILE_NAME + ".tmp").exists())
    }

    /** Done when 3: damaged data is moved aside, kept, and the trainer starts empty with a reason. */
    @Test
    fun damagedProgressIsSetAsideNotLost() {
        val damaged = listOf(
            "not progress at all",
            ProgressCodec.encode(progress).replace("\t3\t0", "\tthree\t0"),
            ProgressCodec.encode(progress).replace("cal\ten\tu\t", "cal\ten\tx\t"),
            ProgressCodec.encode(progress).substringBefore("cal\ten\to"),
            // sh above s cannot be a calibration.
            ProgressCodec.encode(progress).replace("sib\ten\t5200.0\t3100.0", "sib\ten\t3100.0\t5200.0"),
        )
        for ((n, text) in damaged.withIndex()) {
            val dir = tmp.newFolder("d$n")
            File(dir, ProgressStore.FILE_NAME).writeText(text)
            val loaded = ProgressStore(dir, clock = { 42 }).load()
            assertTrue("$n: $loaded", loaded is ProgressStore.Loaded.SetAside)
            loaded as ProgressStore.Loaded.SetAside
            assertEquals(TrainerProgress(), loaded.progress)
            assertFalse(loaded.newer)
            assertNotNull(loaded.setAside)
            assertEquals(text, loaded.setAside!!.readText())
            assertFalse(File(dir, ProgressStore.FILE_NAME).exists())
        }
    }

    @Test
    fun progressFromANewerVersionIsSetAside() {
        File(tmp.root, ProgressStore.FILE_NAME).writeText("app\torg.ouver.app\nkind\ttrainer-progress\nschema\t${ProgressCodec.SCHEMA + 1}\nnew\tthing\n")
        val loaded = store().load() as ProgressStore.Loaded.SetAside
        assertTrue(loaded.newer)
        assertEquals(File(tmp.root, "trainer-progress.txt.set-aside-42"), loaded.setAside)
    }

    /** Done when 3: older data is migrated to the current schema and saved. */
    @Test
    fun olderProgressIsMigrated() {
        File(tmp.root, ProgressStore.FILE_NAME).writeText(
            "app\torg.ouver.app\nkind\ttrainer-progress\nschema\t1\nreached\ten\tsyl:d+a\nreached\tpt\tword:pato\n",
        )
        val loaded = store().load()
        val expected = TrainerProgress()
            .with(TrainerLanguage.EN, LanguageProgress(reached = mapOf("syl:d+a" to Reached(0, 1, false))))
            .with(TrainerLanguage.PT, LanguageProgress(reached = mapOf("word:pato" to Reached(0, 1, false))))
        assertEquals(ProgressStore.Loaded.Migrated(expected, from = 1, saved = true), loaded)
        assertTrue(store().file.readText().contains("schema\t${ProgressCodec.SCHEMA}"))
        assertEquals(ProgressStore.Loaded.Fresh(expected), store().load())
    }

    /** Schema 2 had no s and sh line: everything else is kept, and s and sh wait for the user. */
    @Test
    fun schemaTwoProgressIsMigratedWithoutSibilants() {
        val withoutSib = progress.with(TrainerLanguage.EN, progress.of(TrainerLanguage.EN).copy(sibilants = null))
        val text = ProgressCodec.encode(withoutSib).replace("schema\t${ProgressCodec.SCHEMA}", "schema\t2")
        File(tmp.root, ProgressStore.FILE_NAME).writeText(text)
        assertEquals(ProgressStore.Loaded.Migrated(withoutSib, from = 2, saved = true), store().load())
        // A sib line in a schema 2 file is not something that version wrote: damage.
        val dir = tmp.newFolder("sib2")
        File(dir, ProgressStore.FILE_NAME).writeText(ProgressCodec.encode(progress).replace("schema\t${ProgressCodec.SCHEMA}", "schema\t2"))
        assertTrue(ProgressStore(dir).load() is ProgressStore.Loaded.SetAside)
    }

    // ---- M09d: best takes and chosen words ----

    private val withBest = progress.with(TrainerLanguage.EN, progress.of(TrainerLanguage.EN).copy(
        best = mapOf("da" to BestTake(2, 1733400002000), "ta" to BestTake(0, 9)),
        words = listOf("paper", "sun", "ladder"),
    ))

    private fun take(n: Int) = ShortArray(n) { (it % 50 * 100).toShort() }

    @Test
    fun bestTakesAndChosenWordsSurviveASaveAndALoad() {
        val s = store()
        assertTrue(s.best.save(TrainerLanguage.EN, "da", take(800)))
        assertTrue(s.best.save(TrainerLanguage.EN, "ta", take(400)))
        assertEquals(ProgressStore.Saved.Ok, s.save(withBest))
        assertEquals(ProgressStore.Loaded.Fresh(withBest), store().load())
        assertTrue(take(800).contentEquals(store().best.load(TrainerLanguage.EN, "da")))
        // The words keep the order they were chosen in.
        assertEquals(listOf("paper", "sun", "ladder"), (store().load() as ProgressStore.Loaded.Fresh).progress.of(TrainerLanguage.EN).words)
    }

    /** Schema 3 had no best takes or words: it migrates as it is. */
    @Test
    fun schemaThreeProgressIsMigrated() {
        File(tmp.root, ProgressStore.FILE_NAME).writeText(ProgressCodec.encode(progress).replace("schema\t${ProgressCodec.SCHEMA}", "schema\t3"))
        assertEquals(ProgressStore.Loaded.Migrated(progress, from = 3, saved = true), store().load())
        // A best or word line in a schema 3 file is not something that version wrote: damage.
        val dir = tmp.newFolder("best3")
        File(dir, ProgressStore.FILE_NAME).writeText(ProgressCodec.encode(withBest).replace("schema\t${ProgressCodec.SCHEMA}", "schema\t3"))
        assertTrue(ProgressStore(dir).load() is ProgressStore.Loaded.SetAside)
    }

    @Test
    fun badBestAndWordLinesAreDamage() {
        val good = ProgressCodec.encode(withBest)
        for (bad in listOf(good.replace("best\ten\tda\t2", "best\ten\tda\t7"), good.replace("best\ten\tda\t2\t", "best\ten\tD-A\t2\t"),
                good + "word\ten\tsun\n", good.replace("word\ten\tsun", "word\ten\t../x"))) {
            assertTrue(bad, ProgressCodec.decode(bad) is ProgressCodec.Decoded.Damaged)
        }
    }

    /** Guardrail: best takes are deleted with their progress when it is set aside. */
    @Test
    fun bestTakesAreDeletedWhenTheProgressIsSetAside() {
        val s = store()
        assertTrue(s.best.save(TrainerLanguage.EN, "da", take(800)))
        assertEquals(ProgressStore.Saved.Ok, s.save(withBest))
        s.file.writeText("garbage")
        assertTrue(store().load() is ProgressStore.Loaded.SetAside)
        assertFalse(File(tmp.root, ProgressStore.BEST_DIR).exists())
    }

    /** A take with no record is deleted, and a record with no take is dropped and saved without it. */
    @Test
    fun takesAndRecordsThatDoNotMatchAreDropped() {
        val s = store()
        assertTrue(s.best.save(TrainerLanguage.EN, "da", take(800)))
        assertTrue(s.best.save(TrainerLanguage.EN, "orphan", take(10)))
        assertTrue(s.best.save(TrainerLanguage.PT, "pa", take(10)))
        File(s.best.dir, "en/half.wav.tmp").writeText("cut off")
        assertEquals(ProgressStore.Saved.Ok, s.save(withBest)) // records da (file) and ta (no file)
        val loaded = store().load() as ProgressStore.Loaded.Fresh
        assertEquals(mapOf("da" to BestTake(2, 1733400002000)), loaded.progress.of(TrainerLanguage.EN).best)
        assertEquals(listOf("da.wav"), File(s.best.dir, "en").list()!!.toList())
        assertFalse(File(s.best.dir, "pt/pa.wav").exists())
        assertEquals(loaded, store().load())
    }

    @Test
    fun aRefusedTakeWriteKeepsTheOldTake() {
        assertTrue(store().best.save(TrainerLanguage.EN, "da", take(800)))
        val failing = ProgressStore(tmp.root, { f, b -> f.writeBytes(b.copyOf(10)); throw IOException("full") })
        assertFalse(failing.best.save(TrainerLanguage.EN, "da", take(300)))
        assertTrue(take(800).contentEquals(store().best.load(TrainerLanguage.EN, "da")))
        assertEquals(listOf("da.wav"), File(store().best.dir, "en").list()!!.toList())
    }

    @Test
    fun aTakeIsReplacedOnlyByABetterOne() {
        fun d(c: String?, v: String?, heard: Boolean = true) = Decision("d", "a", c, v, true, true, heard)
        assertEquals(2, BestTakes.tier(d("d", "a")))
        assertEquals(1, BestTakes.tier(d("t", "a")))
        assertEquals(1, BestTakes.tier(d("d", "o")))
        assertEquals(0, BestTakes.tier(d("t", "o")))
        assertEquals(null, BestTakes.tier(d(null, null, heard = false)))
        assertTrue(BestTakes.replaces(0, null))
        assertTrue(BestTakes.replaces(2, BestTake(1, 0)))
        assertFalse(BestTakes.replaces(1, BestTake(1, 0)))
        assertFalse(BestTakes.replaces(0, BestTake(2, 0)))
        assertFalse(BestTakes.replaces(null, null))
    }
}
