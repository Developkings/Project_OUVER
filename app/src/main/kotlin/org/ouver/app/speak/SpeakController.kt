package org.ouver.app.speak

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.ouver.app.R
import org.ouver.app.device.DeviceManager
import org.ouver.app.service.CaptionSession
import org.ouver.core.device.LinkState
import org.ouver.core.predict.CandidatePage
import org.ouver.core.predict.ComposeAction
import org.ouver.core.predict.ComposeState
import org.ouver.core.predict.Composer
import org.ouver.core.predict.Dictionary
import org.ouver.core.predict.SpeakLanguage
import org.ouver.core.predict.WordList
import org.ouver.core.protocol.Key
import org.ouver.core.protocol.Page
import org.ouver.core.text.DisplayProfile

/** Something the Speak screen tells the user about. Each maps to one message in strings.xml. */
enum class SpeakProblem {
    /** The engine refused or failed to say the text. The text is kept. */
    SPEAK_FAILED,

    /** Asked to speak (a key or the warning button) while no offline voice is ready. The text is kept. */
    NO_VOICE,

    /** A new word could not be stored; it is offered for this session only. */
    WORD_NOT_SAVED,

    /** The language's word list could not be read; spelling with multi-tap still works. */
    LIST_FAILED,
}

/** A phrase that was said, for the Recent list. Kept in memory only, never stored. */
data class Said(val text: String, val atMs: Long)

data class SpeakUi(
    val compose: ComposeState = ComposeState(),
    val language: SpeakLanguage = SpeakLanguage.ENGLISH,
    /** The language's word list is still loading. */
    val loading: Boolean = true,
    val voice: VoiceState = VoiceState.CHECKING,
    val offline: Set<SpeakLanguage> = emptySet(),
    val recent: List<Said> = emptyList(),
    /** The warning that is said: the user's own, or the standard one. */
    val warning: String = "",
    /** True when [warning] is the user's own. */
    val ownWarning: Boolean = false,
    /** A device that sends keys is connected. */
    val keyboard: Boolean = false,
    val problem: SpeakProblem? = null,
) {
    val canSpeak get() = voice == VoiceState.READY
}

/**
 * Speaking for the user (SPEC.md, "Speaking for the user"): keys from the connected device, or text
 * typed on the phone, become words through the [Composer]; the words are said with the phone's own
 * offline voice, and while typing the display shows the text with its candidates. Keyboards send keys
 * only; the text is made here. Nothing typed is logged or leaves the phone.
 *
 * All composer work runs on the main thread, which the key events, the screen and the speaker share.
 */
class SpeakController(
    context: Context,
    private val devices: DeviceManager,
    private val settings: SpeakSettings,
    private val words: LearnedWordStore,
    private val speaker: Speaker,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val clock: () -> Long = SystemClock::uptimeMillis,
    private val wallClock: () -> Long = System::currentTimeMillis,
    /** Tests hand in a damaged or small list here. */
    private val loadList: (SpeakLanguage) -> WordList = WordList::load,
    /** Text that was said, for the captions conversation (M13a-5: Speak is part of Captions). */
    private val onSaid: (String) -> Unit = CaptionSession::typedLine,
) {
    private val app = context.applicationContext
    private val composer = Composer(Dictionary(settings.language.value, WordList.EMPTY), onLearn = ::store)

    private val _ui = MutableStateFlow(SpeakUi(language = settings.language.value))
    val ui: StateFlow<SpeakUi> = _ui.asStateFlow()

    /** The newest candidates page; only the latest is sent when pages come faster than the link. */
    private val pages = MutableStateFlow<Page?>(null)
    private var loadJob: Job? = null

    /** Words learned while a list loads; the store read may miss them, so the new dictionary adds them. */
    private val learnedWhileLoading = ArrayList<String>()

    init {
        load(settings.language.value)
        speaker.use(settings.language.value)
        scope.launch { speaker.voice.collect { v -> _ui.update { it.copy(voice = v) } } }
        scope.launch { speaker.offline.collect { o -> _ui.update { it.copy(offline = o) } } }
        scope.launch { settings.warning.collect { publishWarning() } }
        scope.launch {
            devices.state.collect { s ->
                _ui.update { it.copy(keyboard = (s as? LinkState.Connected)?.info?.hasKeys == true) }
            }
        }
        scope.launch { devices.events.filterIsInstance<Key>().collect { onKey(it) } }
        scope.launch { pages.filterNotNull().collectLatest { devices.send(it) } }
    }

    fun onKey(key: Key) {
        val action = composer.onKey(key, clock())
        changed(toDisplay = true)
        when (action) {
            is ComposeAction.Speak -> say(action.text, record = true)
            ComposeAction.SpeakWarning -> sayWarning()
            ComposeAction.None -> Unit
        }
    }

    /** The phone's own text field: the whole text as the user edited it. */
    fun setText(text: String) {
        composer.setText(text)
        changed(toDisplay = true)
    }

    fun clear() = setText("")

    /** "Say it": says the text; it is cleared once it was said, and kept when it was not. */
    fun sayText() {
        val text = composer.state.full.trim()
        if (text.isNotEmpty()) say(text, record = true)
    }

    fun sayWarning() = say(_ui.value.warning, record = false)

    /** Says a Recent phrase again; the text being typed stays. */
    fun sayAgain(said: Said) = say(said.text, record = true)

    fun setLanguage(language: SpeakLanguage) {
        if (language == settings.language.value) return
        settings.setLanguage(language)
        _ui.update { it.copy(language = language) }
        speaker.use(language)
        load(language)
    }

    /** Looks for installed voices again, as when the screen comes back from Android settings. */
    fun refreshVoices() = speaker.refresh()

    fun saveWarning(text: String): Boolean = settings.setWarning(text)

    fun useStandardWarning() = settings.useStandardWarning()

    fun dismissProblem() = _ui.update { it.copy(problem = null) }

    private fun say(text: String, record: Boolean) {
        if (text.isBlank()) return
        scope.launch {
            val ok = speaker.speak(text)
            if (!ok) {
                val why = if (_ui.value.canSpeak) SpeakProblem.SPEAK_FAILED else SpeakProblem.NO_VOICE
                _ui.update { it.copy(problem = why) }
                return@launch
            }
            onSaid(text)
            if (!record) return@launch
            // Clears only if the user has not typed on since: new words are never thrown away.
            if (composer.state.full.trim() == text) {
                composer.clear()
                changed(toDisplay = true)
            }
            addRecent(text)
        }
    }

    /**
     * Says a word the sound dictionary matched (M08), in the word's own language; the Speak screen's
     * language is chosen again afterwards. Call on the main thread. True when it was said.
     */
    suspend fun sayPhrase(text: String, language: SpeakLanguage): Boolean {
        if (text.isBlank()) return false
        val current = settings.language.value
        if (language != current) speaker.use(language)
        val ok = try {
            speaker.speak(text)
        } finally {
            if (language != current) speaker.use(current)
        }
        if (ok) {
            addRecent(text)
        } else {
            _ui.update { it.copy(problem = if (_ui.value.canSpeak) SpeakProblem.SPEAK_FAILED else SpeakProblem.NO_VOICE) }
        }
        return ok
    }

    private fun addRecent(text: String) {
        val said = Said(text, wallClock())
        _ui.update { ui -> ui.copy(recent = (listOf(said) + ui.recent.filter { it.text != text }).take(MAX_RECENT)) }
    }

    private fun load(language: SpeakLanguage) {
        loadJob?.cancel()
        _ui.update { it.copy(loading = true) }
        learnedWhileLoading.clear()
        loadJob = scope.launch {
            val list = withContext(Dispatchers.IO) {
                try {
                    loadList(language)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            }
            val learned = withContext(Dispatchers.IO) { words.words(language) }
            val dictionary = Dictionary(language, list ?: WordList.EMPTY, learned)
            // learn() skips words the list or the store already hold.
            learnedWhileLoading.forEach { dictionary.learn(it) }
            learnedWhileLoading.clear()
            composer.setDictionary(dictionary)
            _ui.update { it.copy(loading = false, problem = if (list == null) SpeakProblem.LIST_FAILED else it.problem) }
            // The display gets the candidates the loaded list gives for keys typed while it loaded;
            // with nothing typed, the display keeps what it shows (captions).
            changed(toDisplay = composer.state.full.isNotEmpty())
        }
    }

    private fun store(language: SpeakLanguage, word: String) {
        if (_ui.value.loading && language == _ui.value.language) learnedWhileLoading.add(word)
        scope.launch {
            if (!withContext(Dispatchers.IO) { words.add(language, word) }) {
                _ui.update { it.copy(problem = SpeakProblem.WORD_NOT_SAVED) }
            }
        }
    }

    private fun publishWarning() {
        val own = settings.warning.value
        _ui.update { it.copy(warning = own ?: app.getString(R.string.speak_warning_standard), ownWarning = own != null) }
    }

    private fun changed(toDisplay: Boolean) {
        val state = composer.state
        _ui.update { it.copy(compose = state) }
        if (!toDisplay) return
        val info = (devices.state.value as? LinkState.Connected)?.info ?: return
        if (!info.hasDisplay) return
        CandidatePage.build(state, DisplayProfile(info.columns, info.rows))?.let { pages.value = it }
    }

    private companion object {
        const val MAX_RECENT = 10
    }
}
