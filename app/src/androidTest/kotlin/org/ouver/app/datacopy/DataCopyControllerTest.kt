package org.ouver.app.datacopy

import android.content.Context
import android.net.Uri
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
import org.ouver.core.datacopy.DataCopyFormat.Refusal
import java.io.File

/**
 * The Data copy page's actions (M11), on file Uris in place of the system picker: a cancelled picker
 * does nothing, a save writes the file and remembers when, a refused write ends in a message, a damaged
 * file is refused, Cancel on the review drops the file, and Replace loads it and restarts the app.
 * The store-level paths (all-or-nothing, safety copies, migration) are in [DataCopyTest].
 */
@RunWith(AndroidJUnit4::class)
class DataCopyControllerTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "datacopy-controller-test")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var restarts = 0
    private lateinit var controller: DataCopyController

    @Before
    fun setUp() {
        dir.deleteRecursively()
        dir.mkdirs()
        prefs().edit().clear().commit()
        controller = DataCopyController(context, DataCopy(context), scope) { restarts++ }
    }

    @After
    fun tearDown() {
        scope.cancel()
        dir.deleteRecursively()
        prefs().edit().clear().commit()
        // A load from these tests may leave a safety copy of the emulator's test data; it is not needed.
        File(context.filesDir, DataCopy.DIR).deleteRecursively()
    }

    @Test
    fun aCancelledPickerDoesNothing() {
        val before = controller.ui.value
        controller.save(null)
        controller.check(null)
        assertEquals(before, controller.ui.value)
        assertTrue(dir.list().orEmpty().isEmpty())
    }

    @Test
    fun aSaveWritesTheFileAndRemembersWhen() = blocking {
        val file = File(dir, controller.suggestedName())
        controller.save(Uri.fromFile(file))
        val ui = idle()
        assertEquals(CopyMessage.Saved, ui.message)
        assertNotNull(ui.lastSavedMs)
        assertTrue(file.length() > 0)
        // A new page instance reads the time back.
        assertEquals(ui.lastSavedMs, DataCopyController(context, DataCopy(context), scope) {}.ui.value.lastSavedMs)
    }

    @Test
    fun aRefusedWriteEndsInAMessage() = blocking {
        controller.save(Uri.fromFile(File(dir, "missing-folder/copy.zip")))
        val ui = idle()
        assertEquals(CopyMessage.SaveFailed, ui.message)
        assertNull(ui.lastSavedMs)
        assertFalse(File(dir, "missing-folder").exists())
    }

    @Test
    fun aDamagedFileIsRefusedWithAMessage() = blocking {
        val file = File(dir, "damaged.zip").apply { writeBytes(ByteArray(512) { it.toByte() }) }
        controller.check(Uri.fromFile(file))
        val ui = idle()
        assertEquals(CopyMessage.Refused(Refusal.NOT_A_COPY), ui.message)
        assertNull(ui.review)
    }

    @Test
    fun cancelOnTheReviewDropsTheFileAndReplaceRestarts() = blocking {
        val file = File(dir, "copy.zip")
        controller.save(Uri.fromFile(file))
        idle()

        controller.check(Uri.fromFile(file))
        assertNotNull(idle().review)
        controller.cancelReview()
        assertNull(controller.ui.value.review)
        controller.confirm()
        assertNull(controller.ui.value.work)
        assertEquals(0, restarts)

        controller.check(Uri.fromFile(file))
        assertNotNull(idle().review)
        controller.confirm()
        withTimeout(TIMEOUT_MS) { while (restarts == 0) kotlinx.coroutines.delay(POLL_MS) }
        assertEquals(1, restarts)
    }

    private suspend fun idle(): DataCopyUi = withTimeout(TIMEOUT_MS) {
        controller.ui.first { it.work == null && (it.message != null || it.review != null) }
    }

    private fun prefs() = context.getSharedPreferences(DataCopyController.PREFS, Context.MODE_PRIVATE)

    private fun blocking(block: suspend () -> Unit) = runBlocking { block() }

    private companion object {
        const val TIMEOUT_MS = 20_000L
        const val POLL_MS = 50L
    }
}
