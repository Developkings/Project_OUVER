package org.ouver.app.datacopy

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.ouver.app.AppGraph
import org.ouver.app.ui.MainActivity
import org.ouver.core.datacopy.DataCopyFormat.Refusal
import org.ouver.core.datacopy.SafetyCopies
import java.io.File
import java.io.IOException

/** A file the user picked (or a safety copy), checked and waiting for Replace or Cancel. */
data class CopyReview(
    val createdMs: Long,
    val schema: Int,
    val counts: CopyCounts,
    /** Set when the file is a safety copy being restored; null for a file the user picked. */
    val safety: SafetyCopies.Entry?,
)

/** One safety copy row: when, why and how large. */
data class SafetyRow(val entry: SafetyCopies.Entry, val bytes: Long)

/** What the last action ended with, shown as a message on the Data copy page. */
sealed interface CopyMessage {
    data object Saved : CopyMessage
    data object SaveFailed : CopyMessage
    data class Refused(val reason: Refusal) : CopyMessage
    data class LoadFailed(val reason: DataCopy.LoadFailure) : CopyMessage
}

enum class CopyWork { SAVING, CHECKING, LOADING }

data class DataCopyUi(
    /** What a copy saved now would hold; null until first read. */
    val counts: CopyCounts? = null,
    val dataBytes: Long? = null,
    val modelBytes: Long? = null,
    val lastSavedMs: Long? = null,
    val safety: List<SafetyRow> = emptyList(),
    val work: CopyWork? = null,
    val review: CopyReview? = null,
    val message: CopyMessage? = null,
)

/**
 * The Data copy page's state and actions (M11). One instance for the app, so a rotation or a trip to
 * the file picker keeps the check in progress and the review on screen.
 *
 * Files come from the Storage Access Framework: the user picks where a copy goes and which file to
 * load, so no storage permission is needed and nothing leaves the phone unless the user chooses a
 * place that syncs.
 */
class DataCopyController internal constructor(
    context: Context,
    private val copy: DataCopy,
    private val scope: CoroutineScope,
    /** After a load the app starts again, so every screen and store reads the new data. */
    private val restart: () -> Unit,
) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _ui = MutableStateFlow(DataCopyUi(lastSavedMs = prefs.getLong(KEY_LAST_SAVED, 0L).takeIf { it > 0 }))
    val ui: StateFlow<DataCopyUi> = _ui.asStateFlow()

    /** Reads the counts, sizes and safety copies again; called when the page opens. */
    fun refresh() {
        scope.launch {
            val counts = copy.liveCounts()
            val data = copy.dataBytes()
            val models = withContext(Dispatchers.IO) { size(AppGraph.modelRoot(app)) }
            val safety = withContext(Dispatchers.IO) { copy.safetyCopies().map { SafetyRow(it, copy.safetyBytes(it)) } }
            _ui.update { it.copy(counts = counts, dataBytes = data, modelBytes = models, safety = safety) }
        }
    }

    /** The name the save picker suggests, such as ouver-copy-2026-12-06.zip. */
    fun suggestedName(nowMs: Long = System.currentTimeMillis()): String =
        "ouver-copy-%1\$tY-%1\$tm-%1\$td.zip".format(nowMs)

    /** Writes a copy into the document the user created. A failed save removes that document again. */
    fun save(uri: Uri?) {
        if (uri == null || _ui.value.work != null) return
        start(CopyWork.SAVING)
        scope.launch {
            val saved = try {
                val out = withContext(Dispatchers.IO) { app.contentResolver.openOutputStream(uri, "wt") } ?: throw IOException("no stream")
                out.use { copy.save(it) }
            } catch (e: IOException) {
                DataCopy.Saved.Failed(e.message ?: "write failed")
            } catch (e: SecurityException) {
                DataCopy.Saved.Failed("access withdrawn")
            }
            if (saved is DataCopy.Saved.Ok) {
                val now = System.currentTimeMillis()
                prefs.edit().putLong(KEY_LAST_SAVED, now).apply()
                _ui.update { it.copy(work = null, lastSavedMs = now, message = CopyMessage.Saved) }
            } else {
                // A half-written file must not look like a copy later.
                withContext(Dispatchers.IO) { deleteDocument(uri) }
                _ui.update { it.copy(work = null, message = CopyMessage.SaveFailed) }
            }
            refresh()
        }
    }

    /** Checks the file the user picked. Nothing on the phone changes; a whole file opens the review. */
    fun check(uri: Uri?) {
        if (uri == null || _ui.value.work != null) return
        start(CopyWork.CHECKING)
        scope.launch {
            val result = try {
                copy.inspect { app.contentResolver.openInputStream(uri) ?: throw IOException("no stream") }
            } catch (e: SecurityException) {
                DataCopy.Inspected.Refused(Refusal.NOT_A_COPY)
            }
            show(result, null)
        }
    }

    /** Checks a safety copy for restoring, exactly as a picked file is checked. */
    fun checkSafety(entry: SafetyCopies.Entry) {
        if (_ui.value.work != null) return
        start(CopyWork.CHECKING)
        scope.launch { show(copy.inspectSafety(entry), entry) }
    }

    private fun show(result: DataCopy.Inspected, safety: SafetyCopies.Entry?) {
        when (result) {
            is DataCopy.Inspected.Ready -> _ui.update { it.copy(work = null, review = CopyReview(result.createdMs, result.schema, result.counts, safety)) }
            is DataCopy.Inspected.Refused -> _ui.update { it.copy(work = null, message = CopyMessage.Refused(result.reason)) }
        }
    }

    /** Cancel on the review: the checked file is dropped and nothing changes. */
    fun cancelReview() {
        if (_ui.value.work != null) return
        _ui.update { it.copy(review = null) }
        scope.launch { copy.discard() }
    }

    /** Replace on the review: a safety copy first, then the load; on success the app starts again. */
    fun confirm() {
        val review = _ui.value.review ?: return
        if (_ui.value.work != null) return
        start(CopyWork.LOADING)
        scope.launch {
            val reason = if (review.safety != null) SafetyCopies.Reason.RESTORE else SafetyCopies.Reason.LOAD
            when (val loaded = copy.load(reason)) {
                DataCopy.Loaded.Ok -> restart()
                is DataCopy.Loaded.Failed -> {
                    copy.discard()
                    _ui.update { it.copy(work = null, review = null, message = CopyMessage.LoadFailed(loaded.reason)) }
                    refresh()
                }
            }
        }
    }

    fun dismissMessage() = _ui.update { it.copy(message = null) }

    private fun start(work: CopyWork) = _ui.update { it.copy(work = work, message = null) }

    private fun deleteDocument(uri: Uri) {
        try {
            DocumentsContract.deleteDocument(app.contentResolver, uri)
        } catch (e: Exception) {
            // Some providers do not delete; the empty or partial file stays, and the message says so.
        }
    }

    private fun size(f: File): Long = if (!f.exists()) 0 else f.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    companion object {
        /** Only when the last copy was saved. Not part of a copy, so loading one never changes it. */
        const val PREFS = "datacopy"
        private const val KEY_LAST_SAVED = "last_saved_ms"

        @Volatile
        private var instance: DataCopyController? = null

        fun get(context: Context): DataCopyController =
            instance ?: synchronized(this) {
                instance ?: run {
                    val app = context.applicationContext
                    DataCopyController(app, DataCopy(app), CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) { restartApp(app) }
                }.also { instance = it }
            }

        /**
         * Starts the main screen in a new task and ends this process. Named directly: debug builds have
         * a second launcher entry (the recording test).
         */
        private fun restartApp(app: Context) {
            app.startActivity(Intent.makeRestartActivityTask(ComponentName(app, MainActivity::class.java)))
            Runtime.getRuntime().exit(0)
        }
    }
}
