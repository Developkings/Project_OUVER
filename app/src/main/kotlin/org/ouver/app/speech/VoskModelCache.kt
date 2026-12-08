package org.ouver.app.speech

import org.vosk.Model
import java.io.File

/**
 * The loaded Vosk language model, kept while the app's process lives (M09e item 1). Loading takes
 * 2-7 s on a phone; before this cache each caption start loaded it again, because the model belonged
 * to the caption service's engine and was freed when captions stopped.
 *
 * One model is kept: the one used last. Engines take it with [acquire] and give it back with [release];
 * a model is closed only when no engine still uses it and another language has replaced it, so native
 * code never runs on a freed model.
 */
object VoskModelCache {
    private class Entry(val path: String, val model: Model) {
        var users = 0
        var replaced = false
    }

    private var current: Entry? = null
    private val old = ArrayList<Entry>()

    /** The model in [dir], loaded now if it is not the kept one. Blocks while it loads. */
    @Synchronized
    fun acquire(dir: File): Model {
        val path = dir.absolutePath
        val entry = current?.takeIf { it.path == path } ?: load(path)
        entry.users++
        return entry.model
    }

    /** Gives back a model taken with [acquire]. */
    @Synchronized
    fun release(model: Model) {
        val entry = (listOf(current) + old).firstOrNull { it?.model === model } ?: return
        entry.users--
        if (entry.replaced && entry.users <= 0) {
            old.remove(entry)
            entry.model.close()
        }
    }

    /** Loads the model in [dir] ahead of the first caption start, off the main thread. */
    fun preload(dir: File) = release(acquire(dir))

    private fun load(path: String): Entry {
        // Loaded first: when it fails, the kept model stays as it was.
        val model = Model(path)
        current?.let { prev ->
            prev.replaced = true
            if (prev.users <= 0) prev.model.close() else old += prev
        }
        return Entry(path, model).also { current = it }
    }
}
