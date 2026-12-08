package org.ouver.app.trainer

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.ouver.core.audio.PcmWav
import org.ouver.core.audio.Resample
import org.ouver.core.audio.WavReader
import org.ouver.core.audio.WavWriter
import org.ouver.core.trainer.TrainerLanguage
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * The voice that says a model of a sound not reached yet (M09d). It must work with nothing sent off
 * the phone, so only an offline voice is used. Replaceable in tests.
 */
interface ModelVoice {
    /**
     * [text] said by the phone's voice for [language], as 16 kHz mono samples. [key] names the
     * result in the cache. Null when the phone has no offline voice for the language, or it failed.
     */
    suspend fun say(language: TrainerLanguage, text: String, key: String): ShortArray?
}

/** No model voice at all: the trainer then always falls back to the best take. */
object NoModelVoice : ModelVoice {
    override suspend fun say(language: TrainerLanguage, text: String, key: String): ShortArray? = null
}

/**
 * The model voice from Android's text-to-speech engine, written to a file with `synthesizeToFile`,
 * brought to 16 kHz and kept in the app's cache folder, so each sound is made once. The cache holds
 * only the engine's own speech, never the user's voice; Android may clear it at any time.
 */
class AndroidModelVoice(context: Context) : ModelVoice {
    private val app = context.applicationContext
    private val cache get() = File(app.cacheDir, CACHE_DIR)
    private val lock = Mutex()
    private var engine: TextToSpeech? = null
    private val pending = HashMap<String, CompletableDeferred<Boolean>>()

    override suspend fun say(language: TrainerLanguage, text: String, key: String): ShortArray? = lock.withLock {
        require(KEY.matches(key)) { "bad cache key" }
        val cached = File(File(cache, language.code), "$key.wav")
        withContext(Dispatchers.IO) { readCached(cached) }?.let { return@withLock it }
        val tts = engine() ?: return@withLock null
        val voice = offlineVoice(tts, language) ?: return@withLock null
        val raw = File(cache, "engine-$key.wav")
        try {
            if (!synthesize(tts, voice, text, raw)) return@withLock null
            withContext(Dispatchers.IO) {
                val wav = PcmWav.read(raw.readBytes())
                val samples = Resample.to16k(wav.samples, wav.rateHz)
                cached.parentFile?.mkdirs()
                cached.writeBytes(WavWriter.toBytes(samples))
                samples
            }
        } catch (e: IOException) {
            Log.w(TAG, "Model voice unreadable", e)
            null
        } finally {
            raw.delete()
        }
    }

    private fun readCached(f: File): ShortArray? = try {
        if (f.isFile) f.inputStream().use { WavReader.readSamples(it) } else null
    } catch (e: IOException) {
        f.delete()
        null
    }

    /** Starts the engine once; null when the phone has none or it would not start in time. */
    private suspend fun engine(): TextToSpeech? {
        engine?.let { return it }
        val ready = CompletableDeferred<Boolean>()
        val tts = withContext(Dispatchers.Main) { TextToSpeech(app) { status -> ready.complete(status == TextToSpeech.SUCCESS) } }
        if (withTimeoutOrNull(START_TIMEOUT_MS) { ready.await() } != true) {
            tts.shutdown()
            return null
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {}
            override fun onDone(utteranceId: String) = finish(utteranceId, true)
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) = finish(utteranceId, false)
            override fun onError(utteranceId: String, errorCode: Int) = finish(utteranceId, false)
        })
        engine = tts
        return tts
    }

    private fun finish(id: String, ok: Boolean) {
        synchronized(pending) { pending.remove(id) }?.complete(ok)
    }

    /**
     * An installed voice of the language that needs no network. Portuguese needs a voice of Portugal:
     * a Brazilian voice would model other sounds (M09d, testers from Portugal).
     */
    private fun offlineVoice(tts: TextToSpeech, language: TrainerLanguage): Voice? {
        val voices = try {
            tts.voices.orEmpty()
        } catch (e: RuntimeException) {
            // Some engines throw here while their voice data is being updated.
            return null
        }
        return voices.filter { v ->
            v.locale.language == LOCALES.getValue(language).language &&
                (language != TrainerLanguage.PT || v.locale.country == "PT") &&
                !v.isNetworkConnectionRequired &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in v.features.orEmpty()
        }.maxWithOrNull(compareBy<Voice>({ it.locale == LOCALES.getValue(language) }, { it.quality }))
    }

    private suspend fun synthesize(tts: TextToSpeech, voice: Voice, text: String, out: File): Boolean {
        out.parentFile?.mkdirs()
        val id = "ouver-${System.nanoTime()}"
        val done = CompletableDeferred<Boolean>()
        synchronized(pending) { pending[id] = done }
        val started = withContext(Dispatchers.Main) {
            tts.setVoice(voice) == TextToSpeech.SUCCESS && tts.synthesizeToFile(text, Bundle(), out, id) == TextToSpeech.SUCCESS
        }
        if (!started) {
            synchronized(pending) { pending.remove(id) }
            return false
        }
        val ok = withTimeoutOrNull(SPEAK_TIMEOUT_MS) { done.await() } == true
        if (!ok) synchronized(pending) { pending.remove(id) }
        return ok && out.isFile
    }

    private companion object {
        const val TAG = "ModelVoice"
        const val CACHE_DIR = "model-voice"
        const val START_TIMEOUT_MS = 5_000L
        const val SPEAK_TIMEOUT_MS = 10_000L
        val KEY = Regex("[a-z0-9_]+")
        val LOCALES = mapOf(TrainerLanguage.EN to Locale.US, TrainerLanguage.PT to Locale("pt", "PT"))
    }
}
