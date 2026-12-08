package org.ouver.app.bench

import android.os.Debug
import android.os.SystemClock
import org.ouver.core.speech.VoskResultParser
import org.vosk.Model
import org.vosk.Recognizer
import java.io.Closeable
import java.io.File
import java.util.Locale

/** One model's reading of one clip. [processMs] is the time spent recognising, not the clip's length. */
data class ModelReading(val model: String, val text: String, val processMs: Long, val audioMs: Long, val peakPssMb: Int) {
    /** Real-time factor: below 1 is faster than the audio plays. */
    val rtf: Double get() = if (audioMs > 0) processMs.toDouble() / audioMs else 0.0
}

/** A model load: how long it took and the app's memory right after it. */
data class LoadReading(val model: String, val ms: Long, val pssAfterMb: Int)

/**
 * Samples the app's proportional set size (PSS: the memory the system counts against the app, native
 * model memory included) every [periodMs] while a step runs, and keeps the highest value.
 */
class PeakMemory(private val periodMs: Long = 200) : Closeable {
    @Volatile private var running = true
    @Volatile var peakKb: Long = Debug.getPss()
        private set
    private val thread = Thread({
        while (running) {
            peakKb = maxOf(peakKb, Debug.getPss())
            try { Thread.sleep(periodMs) } catch (_: InterruptedException) { break }
        }
    }, "bench-memory").apply { isDaemon = true; start() }

    val peakMb: Int get() = (peakKb / 1024).toInt()

    override fun close() {
        running = false
        thread.interrupt()
        thread.join(1_000)
        peakKb = maxOf(peakKb, Debug.getPss())
    }

    companion object {
        fun nowMb(): Int = (Debug.getPss() / 1024).toInt()

        /** Runs [block] and returns its result with the time it took and the peak memory during it. */
        inline fun <T> measure(block: () -> T): Triple<T, Long, Int> {
            val memory = PeakMemory()
            val start = SystemClock.elapsedRealtime()
            val result = try { block() } finally { memory.close() }
            return Triple(result, SystemClock.elapsedRealtime() - start, memory.peakMb)
        }
    }
}

/**
 * Vosk small-pt on a whole clip, with its own model (not the captions' shared one), so its load time
 * is measured cold like Nemotron's. Same recognizer settings as the captions: 16 kHz, words only.
 */
class VoskClip private constructor(private val model: Model) : Closeable {

    fun transcribe(samples: ShortArray): String {
        val finals = mutableListOf<String>()
        Recognizer(model, SAMPLE_RATE.toFloat()).use { rec ->
            var at = 0
            while (at < samples.size) {
                val n = minOf(FRAME, samples.size - at)
                val frame = samples.copyOfRange(at, at + n)
                if (rec.acceptWaveForm(frame, n)) finals += VoskResultParser.text(rec.result)
                at += n
            }
            finals += VoskResultParser.text(rec.finalResult)
        }
        return finals.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
    }

    override fun close() = model.close()

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val FRAME = 1_600

        fun load(dir: File): VoskClip = VoskClip(Model(dir.path))
    }
}

/** The bench's report lines. Kept in the app's own storage only, never in the log (docs/rules.md 3). */
object BenchFormat {
    private fun f(v: Double, digits: Int) = String.format(Locale.ROOT, "%.${digits}f", v)

    fun load(r: LoadReading) = "load\t${r.model}\t${r.ms} ms\tPSS after ${r.pssAfterMb} MB"

    fun reading(clip: String, audioMs: Long, r: ModelReading) =
        "clip\t$clip\t${f(audioMs / 1000.0, 2)} s\t${r.model}\tRTF ${f(r.rtf, 3)}\t${r.processMs} ms\tpeak PSS ${r.peakPssMb} MB\t«${r.text}»"
}
