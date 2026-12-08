package org.ouver.app.dictionary

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.ouver.app.service.CaptionSession
import org.ouver.core.dictionary.DtwWordMatcher
import org.ouver.core.dictionary.TaughtWord
import org.ouver.core.dictionary.WordMatch
import org.ouver.core.dictionary.WordMatcher
import org.ouver.core.dictionary.WordQuality
import org.ouver.core.predict.SpeakLanguage

/** A matched word waiting to be spoken: counting down ([confirm] false) or waiting for the user's Speak. */
data class PendingWord(val id: Long, val text: String, val language: SpeakLanguage, val percent: Int, val confirm: Boolean, val secondsLeft: Int) {
    override fun toString(): String = "PendingWord(id=$id, confirm=$confirm, secondsLeft=$secondsLeft)"
}

/** One thing the dictionary heard, for the Test screen's "Last tries". Kept in memory only. */
sealed interface DictTry {
    val atMs: Long

    data class Matched(val text: String, val percent: Int, override val atMs: Long) : DictTry {
        override fun toString(): String = "Matched(percent=$percent)"
    }

    data class Unsure(override val atMs: Long) : DictTry
}

data class LiveUi(
    val pending: PendingWord? = null,
    val tries: List<DictTry> = emptyList(),
    /** A matched word is being said now. */
    val speaking: Boolean = false,
)

/**
 * The sound dictionary at work (M08): sentences from the caption service are matched against the
 * taught words, a sure match is shown and then spoken after a pause or a confirm, and an unsure one
 * shows nothing. It listens only while [active]: words are taught and "Use while captions run" is on,
 * or the Test screen is open. Which sentences reach [hear] is the caption service's choice: with the
 * wearer's voice recorded, only theirs.
 *
 * Everything here runs on the main thread except matching, which runs on one background worker so
 * matches come in order and never overlap a reload of the words.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DictionaryLive(
    private val store: DictionaryStore,
    private val settings: DictionarySettings,
    private val speak: suspend (String, SpeakLanguage) -> Boolean,
    private val onSpoken: (String) -> Unit = CaptionSession::dictionaryLine,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val matcher: WordMatcher = DtwWordMatcher(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val worker = Dispatchers.Default.limitedParallelism(1)
    private val testing = MutableStateFlow(false)

    private val _ui = MutableStateFlow(LiveUi())
    val ui: StateFlow<LiveUi> = _ui.asStateFlow()

    private val _qualities = MutableStateFlow<Map<Long, WordQuality>>(emptyMap())

    /** Each word's quality, for "Often unsure" in the list and on the word's page. */
    val qualities: StateFlow<Map<Long, WordQuality>> = _qualities.asStateFlow()

    /** True while the dictionary should hear sentences. */
    val active: StateFlow<Boolean> = combine(store.entries, settings.withCaptions, testing) { entries, withCaptions, test ->
        entries.isNotEmpty() && (withCaptions || test)
    }.stateIn(scope, SharingStarted.Eagerly, false)

    private var countdown: Job? = null

    /** Sentences that end before this time are ignored: the phone's own voice saying a word. */
    private var quietUntil = 0L

    init {
        scope.launch {
            store.entries.collectLatest { entries ->
                // A deleted word is never shown or spoken again.
                _ui.value.pending?.let { p -> if (entries.none { it.id == p.id }) cancel() }
                _qualities.value = withContext(worker) {
                    val words = entries.map { e -> TaughtWord(e.id, e.text, e.takes.mapNotNull(store::read)) }
                    matcher.load(words)
                    entries.mapNotNull { e -> matcher.quality(e.id)?.let { e.id to it } }.toMap()
                }
            }
        }
        scope.launch { active.collect { if (!it) cancel() } }
    }

    /** The Test screen is open: listen even with "Use while captions run" off. */
    fun setTesting(on: Boolean) {
        testing.value = on
    }

    /** A sentence's audio (16 kHz mono). Call on the main thread. */
    fun hear(samples: ShortArray) {
        if (!active.value || clock() < quietUntil || _ui.value.speaking) return
        scope.launch {
            val m = withContext(worker) { matcher.match(samples) }
            if (!active.value) return@launch
            when (m) {
                is WordMatch.Sure -> matched(m)
                is WordMatch.Unsure -> addTry(DictTry.Unsure(clock()))
                WordMatch.Nothing -> Unit
            }
        }
    }

    /** "Speak now" or "Speak". */
    fun speakNow() {
        val p = _ui.value.pending ?: return
        countdown?.cancel()
        scope.launch { say(p) }
    }

    /** "Cancel" or "Not now": the word stays silent. */
    fun cancel() {
        countdown?.cancel()
        countdown = null
        _ui.update { it.copy(pending = null) }
    }

    private fun matched(m: WordMatch.Sure) {
        val entry = store.entries.value.firstOrNull { it.id == m.id } ?: return
        addTry(DictTry.Matched(entry.text, m.percent, clock()))
        countdown?.cancel()
        val confirm = settings.mode.value == SpeakMode.CONFIRM
        val p = PendingWord(entry.id, entry.text, entry.language, m.percent, confirm, if (confirm) 0 else PAUSE_SECONDS)
        _ui.update { it.copy(pending = p) }
        // Confirm first: nothing more happens until the user taps Speak.
        if (confirm) return
        countdown = scope.launch {
            for (s in PAUSE_SECONDS downTo 1) {
                _ui.update { ui -> if (ui.pending?.id == p.id) ui.copy(pending = p.copy(secondsLeft = s)) else ui }
                delay(1_000)
            }
            // "Confirm first" chosen during the pause: the word now waits for Speak instead.
            if (settings.mode.value == SpeakMode.CONFIRM) {
                _ui.update { ui -> if (ui.pending?.id == p.id) ui.copy(pending = p.copy(confirm = true, secondsLeft = 0)) else ui }
                return@launch
            }
            say(p)
        }
    }

    private suspend fun say(p: PendingWord) {
        // Cancelled, or replaced by a newer match, in the meantime.
        if (_ui.value.pending?.id != p.id) return
        _ui.update { it.copy(pending = null, speaking = true) }
        quietUntil = Long.MAX_VALUE
        val ok = try {
            speak(p.text, p.language)
        } finally {
            quietUntil = clock() + QUIET_AFTER_MS
            _ui.update { it.copy(speaking = false) }
        }
        if (ok) onSpoken(p.text)
    }

    private fun addTry(t: DictTry) = _ui.update { it.copy(tries = (listOf(t) + it.tries).take(MAX_TRIES)) }

    companion object {
        /** "Speaking in 2 seconds" (M08 mockup frame 4). */
        const val PAUSE_SECONDS = 2

        /** Sentences that end this soon after the phone spoke are its own voice, not the wearer's. */
        const val QUIET_AFTER_MS = 2_000L

        const val MAX_TRIES = 5
    }
}
