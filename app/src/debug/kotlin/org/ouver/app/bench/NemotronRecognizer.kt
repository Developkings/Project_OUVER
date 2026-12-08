package org.ouver.app.bench

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.io.Closeable
import java.io.File

/**
 * NVIDIA Nemotron 3.5 ASR Streaming 0.6B (sherpa-onnx int8 export, 560 ms chunks) for the captions
 * model bench (M09e item 4). Debug builds only. The model files are copied to the phone by hand
 * (docs/handouts/milestone-09e.md) and never ship.
 */
class NemotronRecognizer private constructor(private val recognizer: OnlineRecognizer) : Closeable {

    /** One run of audio: feed it, then read the text. Not shared between threads. */
    inner class Run(language: String) : Closeable {
        private val stream: OnlineStream = recognizer.createStream("").also {
            // The model's prompt dictionary maps "pt-PT" (and "pt") to European Portuguese; "auto" detects.
            it.setOption("language", language)
        }
        private val floats = FloatArray(MAX_FEED)

        /** Feeds 16 kHz samples and decodes whatever is ready. */
        fun feed(samples: ShortArray) {
            var at = 0
            while (at < samples.size) {
                val n = minOf(MAX_FEED, samples.size - at)
                for (i in 0 until n) floats[i] = samples[at + i] / 32768f
                stream.acceptWaveform(if (n == MAX_FEED) floats else floats.copyOf(n), SAMPLE_RATE)
                at += n
                decodeReady()
            }
        }

        /** The text so far, with the model's language tag (for example "<pt-PT>") removed. */
        fun text(): String = cleanText(recognizer.getResult(stream).text)

        /** Ends the audio: pads the last chunk with quiet so its words are decoded, and returns the text. */
        fun finish(): String {
            stream.acceptWaveform(FloatArray(TAIL_SAMPLES), SAMPLE_RATE)
            stream.inputFinished()
            decodeReady()
            return text()
        }

        private fun decodeReady() {
            while (recognizer.isReady(stream)) recognizer.decode(stream)
        }

        override fun close() = stream.release()
    }

    fun start(language: String): Run = Run(language)

    /** Recognises a whole clip in one run. */
    fun transcribe(samples: ShortArray, language: String): String =
        start(language).use { run -> run.feed(samples); run.finish() }

    override fun close() = recognizer.release()

    companion object {
        const val SAMPLE_RATE = 16_000
        private const val MAX_FEED = 3_200 // 200 ms per call, like the microphone's frames
        private const val TAIL_SAMPLES = SAMPLE_RATE // 1 s: more than one 560 ms chunk

        /** The files the bench needs in the model folder; the archive's other files are not used. */
        val FILES = listOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt")

        /** The files of [FILES] that are missing or empty in [dir]. */
        fun missingFiles(dir: File): List<String> = FILES.filter { File(dir, it).length() <= 0L }

        /** Loads the model from [dir]. Slow (seconds) and large (hundreds of MB): never on the main thread. */
        fun load(dir: File, threads: Int): NemotronRecognizer {
            val missing = missingFiles(dir)
            require(missing.isEmpty()) { "Missing in $dir: ${missing.joinToString()}" }
            val config = OnlineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = File(dir, FILES[0]).path,
                        decoder = File(dir, FILES[1]).path,
                        joiner = File(dir, FILES[2]).path,
                    ),
                    tokens = File(dir, FILES[3]).path,
                    numThreads = threads,
                ),
                // The bench reads one clip or one live run as a whole; no splitting into sentences.
                enableEndpoint = false,
            )
            return NemotronRecognizer(OnlineRecognizer(null, config))
        }

        /** Drops language tags such as "<pt-PT>" that auto-detect can leave, and extra spaces. */
        fun cleanText(text: String): String = text.replace(Regex("<[a-zA-Z-]+>"), " ").replace(Regex("\\s+"), " ").trim()
    }
}
