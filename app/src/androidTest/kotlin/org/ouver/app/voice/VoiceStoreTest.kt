package org.ouver.app.voice

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import org.ouver.core.voice.VoiceMath
import org.ouver.core.voice.VoiceRules
import java.io.File

/**
 * M04c Done when 4, first half: deleting a profile removes its vectors from the database, and their
 * bytes from the files on disk. Also the store's refusals and delete-then-add-again.
 */
@RunWith(AndroidJUnit4::class)
class VoiceStoreTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Before
    fun fresh() {
        context.deleteDatabase(FILE)
    }

    @After
    fun stop() {
        scope.cancel()
        context.deleteDatabase(FILE)
    }

    private fun store() = VoiceStore(context, scope = scope, fileName = FILE)

    /** Four vectors that all start with the marker bytes, so the files can be searched for them. */
    private fun vectors(seed: Float) = List(VoiceRules.ENROL_VECTORS) { i ->
        FloatArray(DIM) { j -> if (j < MARKER.size) MARKER[j] else seed + i + j / 1000f }
    }

    private val markerBytes = VoiceMath.toBytes(MARKER)

    /** True when any of the store's files (the database and its journal) holds the marker. */
    private fun filesHoldMarker(s: VoiceStore): Boolean {
        val db = s.file()
        val files = db.parentFile?.listFiles { f -> f.name.startsWith(db.name) }.orEmpty()
        return files.any { contains(it.readBytes(), markerBytes) }
    }

    private fun contains(haystack: ByteArray, needle: ByteArray): Boolean {
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) if (haystack[i + j] != needle[j]) continue@outer
            return true
        }
        return false
    }

    @Test
    fun deletingAProfileRemovesItsVectorsFromTheFile() = runBlocking {
        val s = store()
        val id = saved(s.save("Ana", COLOR, isWearer = false, vectors(1f)))
        assertEquals(VoiceRules.ENROL_VECTORS, s.vectorCount(id))
        // The search finds the vectors while they are stored, so a miss later means they are gone.
        assertTrue("marker not found in the stored file", filesHoldMarker(s))

        assertTrue("delete refused", s.delete(id))
        assertEquals(0, s.vectorCount(id))
        assertEquals(0, s.vectorCount())
        // Room's list can still deliver the query it started after the save; the next one drops the voice.
        withTimeout(TIMEOUT_MS) { s.voices.first { list -> list.none { it.id == id } } }
        s.close()
        assertFalse("deleted vector bytes are still in the files", filesHoldMarker(s))
    }

    @Test
    fun deleteThenAddAgainAndRename() = runBlocking {
        val s = store()
        val first = saved(s.save("Ana", COLOR, isWearer = false, vectors(1f)))
        assertTrue(s.delete(first))
        assertFalse("a second delete of the same id", s.delete(first))
        val second = saved(s.save("Ana", COLOR, isWearer = false, vectors(2f)))
        assertEquals(VoiceRules.ENROL_VECTORS, s.vectorCount())
        assertTrue(s.rename(second, "Ana Maria", COLOR2))
        val ana = withTimeout(TIMEOUT_MS) { s.voices.first { list -> list.any { it.name == "Ana Maria" } } }.single()
        assertEquals(COLOR2, ana.color)
        assertEquals(VoiceRules.ENROL_VECTORS, ana.profile.vectors.size)
        s.close()
    }

    @Test
    fun aNewWearerReplacesTheOldAndItsVectors() = runBlocking {
        val s = store()
        val old = saved(s.save("", COLOR, isWearer = true, vectors(1f)))
        val new = saved(s.save("", COLOR, isWearer = true, vectors(3f)))
        assertEquals(0, s.vectorCount(old))
        assertEquals(VoiceRules.ENROL_VECTORS, s.vectorCount(new))
        assertEquals(VoiceRules.ENROL_VECTORS, s.vectorCount())
        s.close()
    }

    @Test
    fun invalidInputIsRefusedAndNothingIsKept() = runBlocking {
        val s = store()
        assertNull("no name", s.save("  ", COLOR, isWearer = false, vectors(1f)))
        assertNull("too few vectors", s.save("Ana", COLOR, isWearer = false, vectors(1f).drop(1)))
        assertNull("mixed lengths", s.save("Ana", COLOR, isWearer = false, vectors(1f).mapIndexed { i, v -> if (i == 0) v.copyOf(DIM - 1) else v }))
        assertEquals(0, s.vectorCount())
        assertFalse(s.rename(UNKNOWN_ID, "Bo", COLOR))
        s.close()
    }

    private fun saved(id: Long?): Long {
        assertNotNull("the save was refused", id)
        return id!!
    }

    private companion object {
        const val FILE = "voices-test.db"
        const val DIM = 128
        val MARKER = floatArrayOf(1234.5677f, -8765.4321f, 31.415926f)
        const val COLOR = 0xFF9BE0A0.toInt()
        const val COLOR2 = 0xFFFFA8CF.toInt()
        const val UNKNOWN_ID = 9_999L
        const val TIMEOUT_MS = 10_000L
    }
}
