package org.ouver.app.recording

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.ouver.app.speech.VoskSpeechEngine
import org.ouver.core.audio.SamplesAudioSource
import org.ouver.core.speech.Language

/**
 * Runs one recorded take through the same Vosk engine the captions use and returns what it heard,
 * as the final results joined by spaces ("" when it heard nothing). The engine runs one take at a
 * time; callers must not share it with live captions.
 */
class TakeRecognizer(private val engine: VoskSpeechEngine) {

    suspend fun recognise(samples: ShortArray, language: Language): String = coroutineScope {
        val finals = mutableListOf<String>()
        // Subscribed before start, so no result emitted by the new run can be missed.
        val collector = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            engine.results.collect { if (it.isFinal) synchronized(finals) { finals += it.text.trim() } }
        }
        try {
            engine.start(SamplesAudioSource(samples), language)
            engine.state.first { it == VoskSpeechEngine.State.IDLE }
            engine.failure.value?.let { throw it }
        } finally {
            collector.cancel()
        }
        synchronized(finals) { finals.filter { it.isNotEmpty() }.joinToString(" ") }
    }
}
