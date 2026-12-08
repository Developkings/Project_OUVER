package org.ouver.app.speak

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import org.ouver.core.predict.SpeakLanguage
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** Whether the phone can speak in the chosen language without the network. */
enum class VoiceState {
    /** The speech engine is still starting. */
    CHECKING,

    /** An offline voice for the language is installed and chosen. */
    READY,

    /** The engine works, but has no installed offline voice for the language. */
    NO_VOICE,

    /** No speech engine answered (none installed, or it refused to start). */
    NO_ENGINE,
}

/** Says text aloud. The app uses [AndroidSpeaker]; instrumented tests put a fake in its place. */
interface Speaker {
    /** State of the voice for the language last passed to [use]. */
    val voice: StateFlow<VoiceState>

    /** Which languages have an installed offline voice; empty until the engine has started. */
    val offline: StateFlow<Set<SpeakLanguage>>

    /** Chooses the offline voice for [language], or reports that there is none. */
    fun use(language: SpeakLanguage)

    /** Looks at the installed voices again, as after the user added one in Android settings. */
    fun refresh()

    /** Says [text], stopping anything still being said. True when the engine said it, or began to and was stopped. */
    suspend fun speak(text: String): Boolean

    fun shutdown()
}

/**
 * Android's own text-to-speech engine, with offline voices only: a voice that needs the network or
 * is not installed is never chosen, so nothing typed leaves the phone (SPEC.md 5).
 */
class AndroidSpeaker(context: Context) : Speaker {
    private val _voice = MutableStateFlow(VoiceState.CHECKING)
    override val voice: StateFlow<VoiceState> = _voice.asStateFlow()

    private val _offline = MutableStateFlow<Set<SpeakLanguage>>(emptySet())
    override val offline: StateFlow<Set<SpeakLanguage>> = _offline.asStateFlow()

    @Volatile private var ready = false
    @Volatile private var language = SpeakLanguage.ENGLISH
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private val started = ConcurrentHashMap.newKeySet<String>()
    private val nextId = AtomicLong()

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        if (status == TextToSpeech.SUCCESS) {
            ready = true
            refresh()
        } else {
            _voice.value = VoiceState.NO_ENGINE
        }
    }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {
                started.add(utteranceId)
            }

            override fun onDone(utteranceId: String) = finish(utteranceId, true)

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) = finish(utteranceId, false)

            override fun onError(utteranceId: String, errorCode: Int) = finish(utteranceId, false)

            // QUEUE_FLUSH by a newer request: the earlier words were being said, so they count as said.
            override fun onStop(utteranceId: String, interrupted: Boolean) = finish(utteranceId, utteranceId in started)
        })
    }

    override fun use(language: SpeakLanguage) {
        this.language = language
        if (ready) choose()
    }

    override fun refresh() {
        if (!ready) return
        val voices = installedOffline()
        _offline.value = SpeakLanguage.entries.filterTo(HashSet()) { lang -> voices.any { matches(it, lang) } }
        choose()
    }

    override suspend fun speak(text: String): Boolean {
        if (!ready || _voice.value != VoiceState.READY || text.isBlank()) return false
        val id = "ouver-${nextId.incrementAndGet()}"
        val done = CompletableDeferred<Boolean>()
        waiting[id] = done
        val params = Bundle().apply { putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id) }
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, id) != TextToSpeech.SUCCESS) {
            waiting.remove(id)
            return false
        }
        // An engine that never reports back counts as having spoken once it started.
        val result = withTimeoutOrNull(timeoutFor(text)) { done.await() } ?: (id in started)
        waiting.remove(id)
        started.remove(id)
        return result
    }

    override fun shutdown() {
        tts.stop()
        tts.shutdown()
        waiting.values.forEach { it.complete(false) }
        waiting.clear()
    }

    private fun finish(id: String, ok: Boolean) {
        waiting[id]?.complete(ok)
    }

    private fun choose() {
        val candidates = installedOffline().filter { matches(it, language) }
        // The language's own country first ("pt-PT" before "pt-BR"), then the engine's best quality.
        val target = Locale.forLanguageTag(language.tag)
        val best = candidates.sortedWith(
            compareByDescending<Voice> { it.locale.country == target.country }.thenByDescending { it.quality },
        ).firstOrNull()
        _voice.value = if (best != null && tts.setVoice(best) == TextToSpeech.SUCCESS) VoiceState.READY else VoiceState.NO_VOICE
    }

    private fun installedOffline(): List<Voice> = runCatching { tts.voices.orEmpty() }.getOrDefault(emptySet()).filter {
        !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
    }

    private fun matches(voice: Voice, language: SpeakLanguage) = voice.locale.language == Locale.forLanguageTag(language.tag).language

    private companion object {
        /** Generous: about 150 ms per character, at least 15 s. */
        fun timeoutFor(text: String) = maxOf(15_000L, text.length * 150L)
    }
}
