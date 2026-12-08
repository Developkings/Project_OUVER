package org.ouver.core.trainer

import org.ouver.core.signal.Fft
import kotlin.math.PI
import kotlin.math.cos

/**
 * One analysis step of 5 ms. Levels are dB relative to full scale over 10 ms (5 ms for the high
 * band, so a stop's release is placed within a few milliseconds).
 *
 * @property voiced the voice is on: periodic low band (YIN) clearly above the room's noise.
 * @property hissRatio share of the energy between 2 and 8 kHz, 0..1; high for s, sh and aspiration.
 * @property hissPeakHz frequency of the strongest part of the smoothed spectrum between 1.5 and 7.8 kHz.
 */
data class Frame(
    val timeMs: Double,
    val db: Double,
    val lowDb: Double,
    val highDb: Double,
    val voiced: Boolean,
    val pitchHz: Double?,
    val aperiodicity: Double,
    val hissRatio: Double,
    val hissPeakHz: Double,
)

/** Splits 16 kHz audio into [Frame]s. Used for whole attempts and, through [TrainerMeter], live. */
class FrameAnalyzer(private val yin: Yin = Yin()) {

    /** Per-frame values computed before the noise floor of the whole clip is known. */
    private class Raw(val t: Double, val db: Double, val lowDb: Double, val highDb: Double,
                      val pitch: Yin.Estimate?, val hissRatio: Double, val peak: Double)

    fun analyze(samples: ShortArray): List<Frame> {
        val x = Dsp.toDoubles(samples)
        val low = Dsp.lowPass(x, LOW_CUTOFF_HZ)
        val high = Dsp.highPass(x, HIGH_CUTOFF_HZ)
        val raws = ArrayList<Raw>()
        var c = HALF_FFT
        while (c + yin.span(YIN_WINDOW) - YIN_WINDOW / 2 <= x.size && c + HALF_FFT <= x.size) {
            raws += measure(x, low, high, c)
            c += HOP
        }
        if (raws.isEmpty()) return emptyList()
        val floor = percentile(raws.map { it.lowDb }, 0.1)
        val voiceFloor = maxOf(ABSOLUTE_VOICE_FLOOR_DB, floor + VOICE_ABOVE_FLOOR_DB)
        return raws.map { r ->
            val voiced = r.pitch != null && r.pitch.aperiodicity < MAX_APERIODICITY && r.lowDb > voiceFloor
            Frame(r.t, r.db, r.lowDb, r.highDb, voiced, if (voiced) r.pitch!!.hz else null,
                r.pitch?.aperiodicity ?: 1.0, r.hissRatio, r.peak)
        }
    }

    private fun measure(x: DoubleArray, low: DoubleArray, high: DoubleArray, c: Int): Raw {
        val db = Dsp.db(Dsp.rms(x, c - 80, 160))
        val lowDb = Dsp.db(Dsp.rms(low, c - 80, 160))
        val highDb = Dsp.db(Dsp.rms(high, c - 40, 80))
        val pitch = yin.estimate(low, c - YIN_WINDOW / 2, YIN_WINDOW)
        val (ratio, peak) = hiss(x, c - HALF_FFT)
        return Raw(c * 1000.0 / Dsp.RATE, db, lowDb, highDb, pitch, ratio, peak)
    }

    companion object {
        const val HOP = 80
        const val HOP_MS = 5.0
        private const val YIN_WINDOW = 320
        private const val FFT_SIZE = 512
        private const val HALF_FFT = FFT_SIZE / 2
        private const val LOW_CUTOFF_HZ = 1000.0
        private const val HIGH_CUTOFF_HZ = 2000.0
        private const val MAX_APERIODICITY = 0.3
        private const val ABSOLUTE_VOICE_FLOOR_DB = -60.0
        private const val VOICE_ABOVE_FLOOR_DB = 10.0
        private val HANN = DoubleArray(FFT_SIZE) { 0.5 - 0.5 * cos(2 * PI * it / (FFT_SIZE - 1)) }

        /**
         * Share of energy at 2-8 kHz and the peak of the spectrum, smoothed over about 500 Hz, between
         * 1.5 and 7.8 kHz, for the [FFT_SIZE] samples from [start].
         */
        fun hiss(x: DoubleArray, start: Int): Pair<Double, Double> {
            val frame = DoubleArray(FFT_SIZE) { i -> (x.getOrNull(start + i) ?: 0.0) * HANN[i] }
            val p = Fft.powerSpectrum(frame, FFT_SIZE)
            val binHz = Dsp.RATE.toDouble() / FFT_SIZE
            var total = 0.0
            var high = 0.0
            for (k in p.indices) {
                val hz = k * binHz
                if (hz >= 80) total += p[k]
                if (hz >= 2000) high += p[k]
            }
            val ratio = if (total <= 1e-15) 0.0 else high / total
            val from = (1500 / binHz).toInt()
            val to = (7800 / binHz).toInt()
            val half = 8
            var best = from
            var bestValue = -1.0
            for (k in from..to) {
                var s = 0.0
                for (j in k - half..k + half) s += p.getOrElse(j) { 0.0 }
                if (s > bestValue) { bestValue = s; best = k }
            }
            return ratio to best * binHz
        }

        fun percentile(values: List<Double>, q: Double): Double {
            if (values.isEmpty()) return 0.0
            val sorted = values.sorted()
            return sorted[((sorted.size - 1) * q).toInt()]
        }
    }
}
