package org.ouver.core.output

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import org.ouver.core.protocol.Page
import org.ouver.core.protocol.PageKind
import org.ouver.core.text.DisplayProfile
import org.ouver.core.text.TextWrap

/**
 * The text an output should show now: the sentence being heard, or the one just settled.
 * [prefix] is the speaker's label as [org.ouver.core.voice.SpeakerPrefix] gives it, "" for none.
 */
data class Shown(val text: String, val isFinal: Boolean, val prefix: String = "") {
    /** What a display or monocle shows, before it is wrapped to that device: the label, then the words. */
    val line: String get() = prefix + text
}

/**
 * Somewhere captions go besides the phone screen: the Ouver display, the USB monocle, a smartband.
 * [show] may suspend (a radio or cable write) and may throw; the fan-out keeps outputs apart.
 */
interface CaptionOutput {
    suspend fun show(shown: Shown)
}

/**
 * Sends captions to every output at once. Each output has its own queue that keeps only the newest
 * caption, so a slow output never holds up a fast one and never falls behind the speech, and an output
 * that fails does not stop the others.
 */
class CaptionFanOut(private val scope: CoroutineScope, private val onFailure: (CaptionOutput, Exception) -> Unit = { _, _ -> }) {

    private class Lane(val output: CaptionOutput, val latest: MutableStateFlow<Shown?>, val job: Job)

    private val lanes = LinkedHashMap<CaptionOutput, Lane>()

    /** Starts sending to [output]; it first gets the newest caption offered, if any. */
    @Synchronized
    fun add(output: CaptionOutput) {
        if (output in lanes) return
        val latest = MutableStateFlow(current)
        val job = scope.launch {
            latest.filterNotNull().collect { shown ->
                try {
                    output.show(shown)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    onFailure(output, e)
                }
            }
        }
        lanes[output] = Lane(output, latest, job)
    }

    @Synchronized
    fun remove(output: CaptionOutput) {
        lanes.remove(output)?.job?.cancel()
    }

    @Synchronized
    fun outputs(): List<CaptionOutput> = lanes.keys.toList()

    private var current: Shown? = null

    /** Offers a caption to every output; returns at once. */
    @Synchronized
    fun offer(shown: Shown) {
        current = shown
        for (lane in lanes.values) lane.latest.value = shown
    }
}

/** Captions on a protocol display (the Ouver display): the last screenful, as a caption page. */
object CaptionPages {
    fun pageFor(text: String, profile: DisplayProfile, label: String = ""): Page? {
        if (!profile.hasScreen) return null
        return Page(lines = TextWrap.lastPage(text, profile), kind = PageKind.CAPTION, label = label)
    }
}
