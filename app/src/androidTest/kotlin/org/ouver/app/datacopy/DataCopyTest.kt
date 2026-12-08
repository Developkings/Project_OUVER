package org.ouver.app.datacopy

import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.AppGraph
import org.ouver.app.dictionary.DictionaryDatabase
import org.ouver.app.dictionary.DictionaryStore
import org.ouver.app.dictionary.SaveResult
import org.ouver.app.history.HistoryDatabase
import org.ouver.app.speak.WordsDatabase
import org.ouver.app.voice.VoiceDatabase
import org.ouver.core.datacopy.DataCopyFormat
import org.ouver.core.datacopy.DataCopyFormat.Refusal
import org.ouver.core.datacopy.SafetyCopies
import org.ouver.core.predict.SpeakLanguage
import org.ouver.core.trainer.BestTakeStore
import org.ouver.core.trainer.ProgressCodec
import org.ouver.core.trainer.ProgressStore
import org.ouver.core.trainer.TrainerLanguage
import org.ouver.core.voice.VoiceRules
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlin.math.PI
import kotlin.math.sin

/**
 * M11 Done when 1 and 2 on the real stores: a copy saved here and loaded on a clean phone brings back
 * every part; damaged, cut-off, other-app and newer files are refused with nothing changed; older parts
 * migrate; checking a file without confirming changes nothing; a load leaves a safety copy; and the
 * failure paths (refused write while saving, a load cut off mid-way or by a closed app, loading twice,
 * delete then load again, a cancelled picker).
 *
 * These tests replace the app's own data on the test emulator, as a load would. Downloaded models and
 * paired devices are outside the copy and are never touched.
 */
@RunWith(AndroidJUnit4::class)
class DataCopyTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private var now = START_MS
    private val copy = DataCopy(context) { now++ }

    @Before
    fun setUp() = blocking {
        wipe()
        context.getSharedPreferences(DEVICES_PREFS, Context.MODE_PRIVATE).edit().putString(MARKER, "kept").commit()
    }

    @After
    fun tearDown() = blocking {
        copy.beforeStep = {}
        wipe()
        context.getSharedPreferences(DEVICES_PREFS, Context.MODE_PRIVATE).edit().remove(MARKER).commit()
    }

    // ---- Done when 1 ----

    @Test
    fun aCopyLoadedOnACleanPhoneRestoresEverything() = blocking {
        seed(A)
        val before = snapshot()
        val file = save()
        wipe()
        assertEquals(Snapshot.EMPTY, snapshot())

        val ready = copy.inspect { ByteArrayInputStream(file) } as DataCopy.Inspected.Ready
        assertEquals(CopyCounts(dictionary = 2, trainer = 2, words = 3, voices = 2, history = 3), ready.counts)
        assertEquals(DataCopyFormat.SCHEMA, ready.schema)
        assertEquals(DataCopy.Loaded.Ok, copy.load())
        assertEquals(before, snapshot())
        // Nothing to keep on a clean phone, so no safety copy; the paired devices are not in the copy.
        assertTrue(copy.safetyCopies().isEmpty())
        assertEquals("kept", context.getSharedPreferences(DEVICES_PREFS, Context.MODE_PRIVATE).getString(MARKER, null))
        assertNoWorkLeft()
    }

    @Test
    fun theStoresWorkAgainAfterALoad() = blocking {
        seed(A)
        val file = save()
        wipe()
        load(file)
        // The stores reopen their files on next use: the loaded words are there and new ones save.
        assertEquals(A.words.filter { it.first == SpeakLanguage.ENGLISH }.map { it.second }.sorted(), AppGraph.words(context).words(SpeakLanguage.ENGLISH).sorted())
        assertTrue(AppGraph.words(context).add(SpeakLanguage.ENGLISH, "after"))
        assertTrue(AppGraph.dictionary(context).add("after", SpeakLanguage.ENGLISH, takes(9)) is SaveResult.Saved)
    }

    @Test
    fun damagedCutOffOtherAppAndNewerFilesAreRefusedAndChangeNothing() = blocking {
        seed(A)
        val file = save()
        seed(B)
        val before = snapshot()

        val damaged = file.copyOf().also { it[it.size / 2] = (it[it.size / 2].toInt() xor 0x55).toByte() }
        val cut = file.copyOf(file.size * 2 / 3)
        val otherApp = rewrite(file) { m, _ -> m.copy(appId = "org.example.other") }
        val newer = rewrite(file) { m, _ -> m.copy(schema = DataCopyFormat.SCHEMA + 1) }
        val newerPart = rewrite(file) { m, _ -> m.copy(parts = m.parts + ("history" to HistoryDatabase.VERSION + 1)) }
        val newerTrainer = rewrite(file) { m, dir ->
            File(dir, "trainer/${ProgressStore.FILE_NAME}").writeText("app\torg.ouver.app\nkind\ttrainer-progress\nschema\t99\n")
            m
        }
        val brokenDb = rewrite(file) { m, dir ->
            File(dir, "db/${VoiceDatabase.FILE_NAME}").writeBytes(ByteArray(4096) { 7 })
            m
        }
        val notAZip = "hello".toByteArray()

        val cases = listOf(
            "damaged" to (damaged to Refusal.DAMAGED),
            "cut off" to (cut to Refusal.DAMAGED),
            "other app" to (otherApp to Refusal.OTHER_APP),
            "newer schema" to (newer to Refusal.NEWER),
            "newer database" to (newerPart to Refusal.NEWER),
            "newer trainer progress" to (newerTrainer to Refusal.NEWER),
            "broken database" to (brokenDb to Refusal.DAMAGED),
            "not a copy" to (notAZip to Refusal.NOT_A_COPY),
        )
        for ((name, case) in cases) {
            val (bytes, reason) = case
            assertEquals(name, DataCopy.Inspected.Refused(reason), copy.inspect { ByteArrayInputStream(bytes) })
            // A refused file leaves nothing to load.
            assertEquals(name, DataCopy.Loaded.Failed(DataCopy.LoadFailure.NOT_READY), copy.load())
        }
        // An unreadable pick (access withdrawn) is refused the same way.
        assertEquals(DataCopy.Inspected.Refused(Refusal.NOT_A_COPY), copy.inspect { throw IOException("gone") })
        assertEquals(before, snapshot())
        assertTrue(copy.safetyCopies().isEmpty())
        assertNoWorkLeft()
    }

    @Test
    fun olderPartsMigrate() = blocking {
        seed(A)
        val dataA = snapshot()
        val file = save()
        val older = rewrite(file) { m, dir ->
            // A history file of database version 1 (M04b, no speaker column) and schema 2 trainer progress.
            val db = File(dir, "db/${HistoryDatabase.FILE_NAME}")
            db.delete()
            SQLiteDatabase.openOrCreateDatabase(db, null).use {
                it.execSQL("CREATE TABLE IF NOT EXISTS `captions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timeMs` INTEGER NOT NULL, `text` TEXT NOT NULL, `language` TEXT NOT NULL)")
                it.execSQL("CREATE INDEX IF NOT EXISTS `index_captions_timeMs` ON `captions` (`timeMs`)")
                it.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
                it.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '$HISTORY_V1_HASH')")
                OLD_LINES.forEachIndexed { i, text -> it.execSQL("INSERT INTO captions (timeMs, text, language) VALUES (?, ?, 'en-US')", arrayOf<Any>(START_MS + i, text)) }
                it.version = 1
            }
            File(dir, "trainer/${ProgressStore.FILE_NAME}").writeText(
                "app\torg.ouver.app\nkind\ttrainer-progress\nschema\t2\nreached\ten\tsyl:d+a\t1733400000000\t3\t0\n",
            )
            m.copy(parts = m.parts + ("history" to 1) + (DataCopy.PART_TRAINER to 2))
        }
        wipe()
        val ready = copy.inspect { ByteArrayInputStream(older) } as DataCopy.Inspected.Ready
        assertEquals(OLD_LINES.size, ready.counts.history)
        assertEquals(DataCopy.Loaded.Ok, copy.load())

        val after = snapshot()
        assertEquals(OLD_LINES, after.history.map { it.substringBefore('|') })
        assertTrue(after.history.all { it.endsWith("|null") })
        assertEquals(HistoryDatabase.VERSION, dbVersion(HistoryDatabase.FILE_NAME))
        assertTrue(after.progress.startsWith("app\torg.ouver.app\nkind\ttrainer-progress\nschema\t${ProgressCodec.SCHEMA}\n"))
        assertTrue(after.progress.contains("reached\ten\tsyl:d+a\t1733400000000\t3\t0"))
        // The other parts came through as they were.
        assertEquals(dataA.voices, after.voices)
        assertEquals(dataA.recordings, after.recordings)
    }

    // ---- M09d: best takes and chosen words ----

    @Test
    fun bestTakesAndChosenWordsComeBackAfterALoad() = blocking {
        seed(A)
        seedBest()
        val before = snapshot()
        assertEquals(BEST_TAKES.size, before.best.size)
        val file = save()
        wipe()
        assertEquals(Snapshot.EMPTY, snapshot())

        load(file)
        val after = snapshot()
        assertEquals(before, after)
        assertTrue(after.progress.contains("best\ten\tda\t2\t1733400000005\n"))
        assertTrue(after.progress.contains("word\tpt\tpato\n"))
        // The restored takes are readable through the store, as the trainer reads them.
        BEST_TAKES.forEach { (lang, id) -> assertEquals(BEST_SAMPLES, bestStore().load(lang, id)?.size) }
        assertNoWorkLeft()
    }

    @Test
    fun aSchemaOneCopyLoadsAndLeavesNoBestTakes() = blocking {
        seed(A)
        val older = rewrite(save()) { m, dir ->
            // A version 1 copy (before M09d): no best-take folder and schema 3 progress.
            File(dir, "trainer/${ProgressStore.BEST_DIR}").deleteRecursively()
            File(dir, "trainer/${ProgressStore.FILE_NAME}").writeText(
                "app\torg.ouver.app\nkind\ttrainer-progress\nschema\t3\nreached\ten\tsyl:d+a\t1733400000000\t3\t0\n",
            )
            m.copy(schema = 1, parts = m.parts + (DataCopy.PART_TRAINER to 3))
        }
        seedBest()
        assertEquals(BEST_TAKES.size, snapshot().best.size)

        // The check reports the copy brought forward to the current schema.
        val ready = copy.inspect { ByteArrayInputStream(older) } as DataCopy.Inspected.Ready
        assertEquals(DataCopyFormat.SCHEMA, ready.schema)
        assertEquals(DataCopy.Loaded.Ok, copy.load())
        val after = snapshot()
        assertEquals(emptyMap<String, String>(), after.best)
        assertTrue(after.progress.startsWith("app\torg.ouver.app\nkind\ttrainer-progress\nschema\t${ProgressCodec.SCHEMA}\n"))
        assertFalse(after.progress.contains("\nbest\t"))
        assertTrue(after.progress.contains("reached\ten\tsyl:d+a\t1733400000000\t3\t0"))
        assertNoWorkLeft()
    }

    @Test
    fun aCopyWithADamagedBestTakeIsRefusedAndChangesNothing() = blocking {
        seed(A)
        seedBest()
        val file = save()
        val damaged = rewrite(file) { m, dir ->
            File(dir, "trainer/${ProgressStore.BEST_DIR}/en/da.wav").writeBytes("not a wav file".toByteArray())
            m
        }
        val badPath = rewrite(file) { m, dir ->
            File(dir, "trainer/${ProgressStore.BEST_DIR}/en/da.wav").copyTo(File(dir, "trainer/${ProgressStore.BEST_DIR}/en/../x/Da.wav"))
            m
        }
        val before = snapshot()
        for ((name, bytes) in listOf("damaged wav" to damaged, "bad path" to badPath)) {
            assertEquals(name, DataCopy.Inspected.Refused(Refusal.DAMAGED), copy.inspect { ByteArrayInputStream(bytes) })
            assertEquals(name, DataCopy.Loaded.Failed(DataCopy.LoadFailure.NOT_READY), copy.load())
        }
        assertEquals(before, snapshot())
        assertNoWorkLeft()
    }

    // ---- Done when 2 ----

    @Test
    fun checkingAFileWithoutConfirmingChangesNothing() = blocking {
        seed(A)
        val file = save()
        seed(B)
        val before = snapshot()
        assertTrue(copy.inspect { ByteArrayInputStream(file) } is DataCopy.Inspected.Ready)
        assertEquals(before, snapshot())
        copy.discard()
        assertEquals(DataCopy.Loaded.Failed(DataCopy.LoadFailure.NOT_READY), copy.load())
        assertEquals(before, snapshot())
        assertTrue(copy.safetyCopies().isEmpty())
        assertNoWorkLeft()
    }

    @Test
    fun aLoadLeavesASafetyCopyThatRestoresTheOldData() = blocking {
        seed(A)
        val dataA = snapshot()
        val fileA = save()
        wipe()
        seed(B)
        val dataB = snapshot()
        assertNotEquals(dataA, dataB)

        load(fileA)
        assertEquals(dataA, snapshot())
        val safety = copy.safetyCopies()
        assertEquals(1, safety.size)
        assertEquals(SafetyCopies.Reason.LOAD, safety[0].reason)
        assertTrue(File(copy.safetyDir, safety[0].name).length() > 0)

        // Restoring it brings back what was there before the load, and keeps its own safety copy.
        assertTrue(copy.inspectSafety(safety[0]) is DataCopy.Inspected.Ready)
        assertEquals(DataCopy.Loaded.Ok, copy.load(SafetyCopies.Reason.RESTORE))
        assertEquals(dataB, snapshot())
        assertEquals(listOf(SafetyCopies.Reason.RESTORE, SafetyCopies.Reason.LOAD), copy.safetyCopies().map { it.reason })
    }

    @Test
    fun onlyTheNewestThreeSafetyCopiesAreKept() = blocking {
        seed(A)
        val file = save()
        repeat(4) {
            assertTrue(copy.inspect { ByteArrayInputStream(file) } is DataCopy.Inspected.Ready)
            assertEquals(DataCopy.Loaded.Ok, copy.load())
        }
        assertEquals(SafetyCopies.KEEP, copy.safetyCopies().size)
        assertEquals(SafetyCopies.KEEP, copy.safetyDir.list()!!.size)
    }

    // ---- Failure paths ----

    @Test
    fun aRefusedWriteWhileSavingFailsAndLeavesNoWorkFiles() = blocking {
        seed(A)
        val before = snapshot()
        val result = copy.save(FailingStream(limit = 2048))
        assertTrue(result is DataCopy.Saved.Failed)
        assertEquals(before, snapshot())
        assertNoWorkLeft()
        // The next save works.
        val again = save()
        assertTrue(copy.inspect { ByteArrayInputStream(again) } is DataCopy.Inspected.Ready)
    }

    @Test
    fun aLoadThatFailsMidWayPutsEveryOldFileBack() = blocking {
        seed(A)
        val file = save()
        wipe()
        seed(B)
        val before = snapshot()
        // Fail at each step of the swap in turn: after every one the old data is whole.
        // 18 items (4 databases with 3 side files each, recordings, progress); 18 is before the settings, 19 after.
        for (step in listOf(0, 1, 4, 16, 17, 18, 19)) {
            assertTrue(copy.inspect { ByteArrayInputStream(file) } is DataCopy.Inspected.Ready)
            copy.beforeStep = { if (it == step) throw IOException("planted at $step") }
            assertEquals("step $step", DataCopy.Loaded.Failed(DataCopy.LoadFailure.WRITE_FAILED), copy.load())
            copy.beforeStep = {}
            assertEquals("step $step", before, snapshot())
            assertNoWorkLeft()
        }
    }

    @Test
    fun aLoadCutOffByAClosedAppIsUndoneAtTheNextStart() = blocking {
        seed(A)
        val file = save()
        wipe()
        seed(B)
        val before = snapshot()
        // 19 is after the settings were written: those are put back too.
        for (step in listOf(0, 3, 9, 16, 17, 18, 19)) {
            assertTrue(copy.inspect { ByteArrayInputStream(file) } is DataCopy.Inspected.Ready)
            copy.beforeStep = { if (it == step) throw KilledError() }
            try {
                copy.load()
                fail("step $step: the planted stop did not happen")
            } catch (e: KilledError) {
                // The process "died" here.
            }
            copy.beforeStep = {}
            AppGraph.closeStores()
            DataCopy(context).recover()
            assertEquals("step $step", before, snapshot())
            assertNoWorkLeft()
        }
    }

    @Test
    fun aFileCanBeLoadedTwice() = blocking {
        seed(A)
        val dataA = snapshot()
        val file = save()
        wipe()
        load(file)
        // The checked file is used up by a load; loading again needs a new check.
        assertEquals(DataCopy.Loaded.Failed(DataCopy.LoadFailure.NOT_READY), copy.load())
        load(file)
        assertEquals(dataA, snapshot())
        assertEquals(1, copy.safetyCopies().size)
    }

    @Test
    fun deletedDataComesBackWhenTheCopyIsLoadedAgain() = blocking {
        seed(A)
        val before = snapshot()
        val file = save()
        // Deleted through the stores, as the user would; the ids are read from the files.
        AppGraph.closeStores()
        val words = rows(DictionaryDatabase.FILE_NAME, "SELECT id FROM entries").map { it.toLong() }
        val people = rows(VoiceDatabase.FILE_NAME, "SELECT id FROM profiles").map { it.toLong() }
        words.forEach { assertTrue(AppGraph.dictionary(context).delete(it)) }
        people.forEach { assertTrue(AppGraph.voices(context).delete(it)) }
        assertTrue(AppGraph.words(context).remove(SpeakLanguage.ENGLISH, "hello"))
        assertNotEquals(before, snapshot())
        load(file)
        assertEquals(before, snapshot())
    }

    @Test
    fun aCancelledPickerChangesNothing() = blocking {
        seed(A)
        val before = snapshot()
        // Cancelling the picker gives the screen no file: nothing is checked or loaded.
        copy.discard()
        assertEquals(DataCopy.Loaded.Failed(DataCopy.LoadFailure.NOT_READY), copy.load())
        assertEquals(before, snapshot())
        assertTrue(copy.safetyCopies().isEmpty())
    }

    // ---- Data ----

    /** One set of user data, put through the real stores. */
    private class Seed(
        val history: List<String>,
        val voices: List<String>,
        val words: List<Pair<SpeakLanguage, String>>,
        val dictionary: List<String>,
        val progress: String,
        val prefs: Map<String, Map<String, Any>>,
    )

    private suspend fun seed(s: Seed) {
        val history = AppGraph.history(context)
        val start = history.count() ?: 0
        s.history.forEach { history.add(it, "en-US") }
        withTimeout(TIMEOUT_MS) { while ((history.count() ?: 0) < start + s.history.size) delay(POLL_MS) }
        s.voices.forEachIndexed { i, name ->
            val vectors = List(VoiceRules.ENROL_VECTORS) { v -> FloatArray(16) { (it + v + i).toFloat() / 16f } }
            checkNotNull(AppGraph.voices(context).save(name, 0xFF336699.toInt() + i, isWearer = i == 0, vectors))
        }
        s.words.forEach { (lang, word) -> assertTrue(AppGraph.words(context).add(lang, word)) }
        s.dictionary.forEachIndexed { i, text -> assertTrue(AppGraph.dictionary(context).add(text, SpeakLanguage.ENGLISH, takes(i)) is SaveResult.Saved) }
        File(context.filesDir, "${DataCopy.TRAINER_DIR}/${ProgressStore.FILE_NAME}").apply { parentFile?.mkdirs() }.writeText(s.progress)
        for ((name, values) in s.prefs) {
            val edit = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit()
            for ((k, v) in values) {
                @Suppress("UNCHECKED_CAST")
                when (v) {
                    is Boolean -> edit.putBoolean(k, v)
                    is Int -> edit.putInt(k, v)
                    is Long -> edit.putLong(k, v)
                    is Float -> edit.putFloat(k, v)
                    is String -> edit.putString(k, v)
                    is Set<*> -> edit.putStringSet(k, v as Set<String>)
                }
            }
            assertTrue(edit.commit())
        }
    }

    /** Everything a copy holds, read straight from the files. Recordings are compared by content. */
    private data class Snapshot(
        val history: List<String>,
        val voices: List<String>,
        val words: List<String>,
        val dictionary: List<String>,
        val recordings: Map<String, String>,
        val progress: String,
        val prefs: Map<String, Map<String, Any?>>,
        val best: Map<String, String>,
    ) {
        companion object {
            val EMPTY = Snapshot(emptyList(), emptyList(), emptyList(), emptyList(), emptyMap(), "", DataCopy.PREFS.associateWith { emptyMap() }, emptyMap())
        }
    }

    private suspend fun snapshot(): Snapshot {
        AppGraph.closeStores()
        val recordings = File(context.filesDir, DictionaryStore.DIR)
        val best = bestStore().dir
        return Snapshot(
            history = rows(HistoryDatabase.FILE_NAME, "SELECT text || '|' || IFNULL(speaker, 'null') FROM captions ORDER BY timeMs"),
            voices = rows(VoiceDatabase.FILE_NAME, "SELECT p.name || '|' || p.isWearer || '|' || p.color || '|' || (SELECT COUNT(*) FROM vectors v WHERE v.profileId = p.id) FROM profiles p ORDER BY p.name"),
            words = rows(WordsDatabase.FILE_NAME, "SELECT language || '|' || word FROM learned ORDER BY language, word"),
            dictionary = rows(DictionaryDatabase.FILE_NAME, "SELECT text || '|' || language FROM entries ORDER BY text"),
            recordings = if (!recordings.isDirectory) emptyMap() else recordings.walkTopDown().filter { it.isFile }
                .associate { it.relativeTo(recordings).path to DataCopyFormat.sha256(it) },
            progress = File(context.filesDir, "${DataCopy.TRAINER_DIR}/${ProgressStore.FILE_NAME}").let { if (it.isFile) it.readText() else "" },
            prefs = DataCopy.PREFS.associateWith { context.getSharedPreferences(it, Context.MODE_PRIVATE).all.mapValues { (_, v) -> if (v is Set<*>) v.map { it.toString() }.toSortedSet() else v } },
            best = if (!best.isDirectory) emptyMap() else best.walkTopDown().filter { it.isFile }
                .associate { it.relativeTo(best).invariantSeparatorsPath to DataCopyFormat.sha256(it) },
        )
    }

    private fun bestStore() = BestTakeStore(File(File(context.filesDir, DataCopy.TRAINER_DIR), ProgressStore.BEST_DIR))

    /** Best takes (WAVs through the real store) and chosen words, recorded in schema-current progress. */
    private fun seedBest() {
        BEST_TAKES.forEachIndexed { i, (lang, id) ->
            assertTrue(bestStore().save(lang, id, takes(20 + i)[0].copyOf(BEST_SAMPLES)))
        }
        val progress = File(context.filesDir, "${DataCopy.TRAINER_DIR}/${ProgressStore.FILE_NAME}")
        val old = ProgressCodec.decode(progress.readText()) as ProgressCodec.Decoded.Ok
        val text = ProgressCodec.encode(old.progress) + "best\ten\tda\t2\t1733400000005\nbest\tpt\tpa\t1\t1733400000006\nword\tpt\tpato\n"
        // Re-decode so the lines sit where the codec writes them.
        progress.writeText(ProgressCodec.encode((ProgressCodec.decode(text) as ProgressCodec.Decoded.Ok).progress))
    }

    private fun rows(file: String, sql: String): List<String> {
        val f = context.getDatabasePath(file)
        if (!f.isFile) return emptyList()
        return SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY, DatabaseErrorHandler { }).use { db ->
            db.rawQuery(sql, null).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        }
    }

    private fun dbVersion(file: String): Int =
        SQLiteDatabase.openDatabase(context.getDatabasePath(file).path, null, SQLiteDatabase.OPEN_READONLY).use { it.version }

    // ---- Steps ----

    private suspend fun save(): ByteArray {
        val out = ByteArrayOutputStream()
        val saved = copy.save(out)
        assertTrue("save failed: $saved", saved is DataCopy.Saved.Ok)
        return out.toByteArray()
    }

    private suspend fun load(file: ByteArray) {
        assertTrue(copy.inspect { ByteArrayInputStream(file) } is DataCopy.Inspected.Ready)
        assertEquals(DataCopy.Loaded.Ok, copy.load())
    }

    /** A copy of [file] with its folder or manifest changed by [edit], every hash made right again. */
    private fun rewrite(file: ByteArray, edit: (DataCopyFormat.Manifest, File) -> DataCopyFormat.Manifest): ByteArray {
        val dir = File(context.cacheDir, "datacopy-test-${System.nanoTime()}")
        try {
            val m = DataCopyFormat.read(ByteArrayInputStream(file), dir)
            val changed = edit(m, dir).copy(files = DataCopyFormat.sums(dir))
            return ByteArrayOutputStream().also { DataCopyFormat.write(it, changed, dir) }.toByteArray()
        } finally {
            dir.deleteRecursively()
        }
    }

    /** Removes everything a copy holds from this phone, as on a new install (models and pairing stay). */
    private suspend fun wipe() {
        AppGraph.closeStores()
        for (f in listOf(HistoryDatabase.FILE_NAME, VoiceDatabase.FILE_NAME, WordsDatabase.FILE_NAME, DictionaryDatabase.FILE_NAME)) context.deleteDatabase(f)
        File(context.filesDir, DictionaryStore.DIR).deleteRecursively()
        File(context.filesDir, DataCopy.TRAINER_DIR).deleteRecursively()
        for (name in DataCopy.PREFS) context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        File(context.filesDir, DataCopy.DIR).deleteRecursively()
    }

    private fun assertNoWorkLeft() {
        val root = File(context.filesDir, DataCopy.DIR)
        val left = root.list().orEmpty().filter { it != "safety" }
        assertEquals("work files left: $left", emptyList<String>(), left)
        assertFalse(copy.safetyDir.list().orEmpty().any { it.endsWith(".part") })
    }

    /** Three takes of a synthetic word: half a second of a tone, different per [seed]. */
    private fun takes(seed: Int) = List(3) { t ->
        ShortArray(8000) { i -> (8000 * sin(2 * PI * (300 + 50 * seed + 7 * t) * i / 16000.0)).toInt().toShort() }
    }

    private class FailingStream(private val limit: Int) : OutputStream() {
        private var written = 0
        override fun write(b: Int) {
            if (++written > limit) throw IOException("storage full")
        }
    }

    /** Stands in for the process being killed: an Error is not caught by the load's rollback. */
    private class KilledError : Error("killed")

    private fun blocking(block: suspend () -> Unit) = runBlocking { block() }

    private companion object {
        const val START_MS = 1_765_000_000_000L
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 50L
        const val DEVICES_PREFS = "devices"
        const val MARKER = "datacopy_test_marker"
        // Room's identity hash of history version 1, as in HistoryMigrationTest (app/schemas/.../1.json).
        const val HISTORY_V1_HASH = "2fd9774253f1811a729c5fc959dd8c87"
        val OLD_LINES = listOf("first old line", "second old line", "third old line")
        val BEST_TAKES = listOf(TrainerLanguage.EN to "da", TrainerLanguage.PT to "pa")
        const val BEST_SAMPLES = 4000

        val A = Seed(
            history = listOf("good morning", "how are you", "see you later"),
            voices = listOf("Wearer", "Ana"),
            words = listOf(SpeakLanguage.ENGLISH to "hello", SpeakLanguage.ENGLISH to "water", SpeakLanguage.PORTUGUESE to "olá"),
            dictionary = listOf("coffee", "tea"),
            // Progress at the current schema: a load migrates an older one, which would change the text.
            progress = "app\torg.ouver.app\nkind\ttrainer-progress\nschema\t${ProgressCodec.SCHEMA}\n" +
                "reached\ten\tsyl:d+a\t1733400000000\t3\t0\nreached\tpt\tsyl:p+a\t1733400000001\t1\t1\n",
            prefs = mapOf(
                // M12d: full screen, the app language and a language's model choice travel with the copy.
                "features" to mapOf(
                    "smartband" to true, "call_me_name" to "Ana", "relay_apps" to setOf("a.b", "c.d"),
                    "full_screen" to false, "app_language" to "de", "model_en-us" to "accurate",
                ),
                "dictionary" to mapOf("speak_mode" to "CONFIRM", "with_captions" to false),
                "trainer" to mapOf("test_int" to 3, "test_long" to 5_000_000_000L, "test_float" to 1.5f),
            ),
        )

        val B = Seed(
            history = listOf("a different day"),
            voices = listOf("Rui"),
            words = listOf(SpeakLanguage.GERMAN to "wasser"),
            dictionary = listOf("bread"),
            progress = "app\torg.ouver.app\nkind\ttrainer-progress\nschema\t${ProgressCodec.SCHEMA}\nreached\ten\tsyl:t+a\t1733400000002\t2\t0\n",
            prefs = mapOf("features" to mapOf("smartband" to false, "call_me_name" to "Rui")),
        )
    }
}
