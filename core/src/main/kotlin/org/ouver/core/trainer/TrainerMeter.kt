package org.ouver.core.trainer

enum class HissKind { NONE, S_LIKE, SH_LIKE }

/**
 * What the live feedback shows at one moment.
 *
 * @property hiss 0..1, how much of the sound is hiss.
 * @property vowel the user's vowel position (x front to back, y closed to open, both 0..1) when a
 *   calibration exists and a vowel is sounding; null otherwise.
 * @property lengthMs how long the current sound has lasted; 0 in silence.
 */
data class MeterReading(
    val voiceOn: Boolean,
    val pitchHz: Double?,
    val hiss: Double,
    val hissKind: HissKind,
    val loudnessDb: Double,
    val sounding: Boolean,
    val vowel: Pair<Double, Double>?,
    val vowelGuess: String?,
    val lengthMs: Double,
)

/**
 * Live measures for the practice screen. Feed it 16 kHz audio in any chunk size; it measures the
 * newest 64 ms every [stepSamples] and returns the latest reading. Keeps no audio beyond that.
 */
class TrainerMeter(
    private val calibration: VowelCalibration? = null,
    private val stepSamples: Int = 320,
    /** The user's own s and sh; without it the fixed boundary of [SoundDecider] is used. */
    private val sibilants: SibilantCalibration? = null,
) {
    private val yin = Yin()
    private val size = 1024
    private val ring = DoubleArray(size)
    private var head = 0
    private var filled = 0
    private var sinceStep = 0
    private var noiseFloorDb = -60.0
    private var soundMs = 0.0
    private var quietMs = 0.0
    private var last = MeterReading(false, null, 0.0, HissKind.NONE, -120.0, false, null, null, 0.0)

    fun reset() {
        head = 0; filled = 0; sinceStep = 0; soundMs = 0.0; quietMs = 0.0
        last = MeterReading(false, null, 0.0, HissKind.NONE, -120.0, false, null, null, 0.0)
    }

    fun feed(chunk: ShortArray): MeterReading {
        for (s in chunk) {
            ring[head] = s / 32768.0
            head = (head + 1) % size
            if (filled < size) filled++
            if (++sinceStep >= stepSamples) {
                sinceStep = 0
                if (filled == size) last = measure(DoubleArray(size) { ring[(head + it) % size] })
            }
        }
        return last
    }

    /** Measures [window], the newest [size] samples in time order. */
    private fun measure(window: DoubleArray): MeterReading {
        val ring = window
        val stepMs = stepSamples * 1000.0 / Dsp.RATE
        val db = Dsp.db(Dsp.rms(ring, size - 320, 320))
        // The floor follows quiet quickly and loud sound slowly, so speech does not raise it.
        noiseFloorDb = if (db < noiseFloorDb) db else noiseFloorDb + 0.02 * (db - noiseFloorDb).coerceAtMost(1.0)
        val sounding = db > noiseFloorDb + 12 && db > -65
        val low = Dsp.lowPass(ring, 1000.0)
        val lowDb = Dsp.db(Dsp.rms(low, size - 320, 320))
        val p = yin.estimate(low, size - yin.span(320), 320)
        val voiced = sounding && p != null && p.aperiodicity < 0.3 && lowDb > noiseFloorDb + 10
        val (ratio, peak) = FrameAnalyzer.hiss(ring, size - 512)
        val hiss = if (sounding) ratio else 0.0
        val kind = when {
            hiss < 0.4 -> HissKind.NONE
            peak >= (sibilants?.boundaryHz ?: SoundDecider.S_SH_BOUNDARY_HZ) -> HissKind.S_LIKE
            else -> HissKind.SH_LIKE
        }
        var vowelPos: Pair<Double, Double>? = null
        var guess: String? = null
        if (voiced && hiss < 0.3 && calibration != null) {
            AttemptAnalyzer.formantsAt(ring, size - 256)?.let { pt ->
                vowelPos = calibration.position(pt)
                guess = calibration.classify(pt)
            }
        }
        if (sounding) { soundMs += stepMs; quietMs = 0.0 } else { quietMs += stepMs; if (quietMs >= 300) soundMs = 0.0 }
        return MeterReading(voiced, if (voiced) p!!.hz else null, hiss, kind, db, sounding, vowelPos, guess, soundMs)
    }
}

/** Short vibrations that go with the live feedback, when the user turned them on. */
enum class Cue { VOICE_ON, REACHED, DISCOVERY }

object VibrationCues {
    /** A pulse when the voice turns on, so the user feels voicing start. */
    fun live(previous: MeterReading?, now: MeterReading): Cue? =
        if (now.voiceOn && previous?.voiceOn != true) Cue.VOICE_ON else null

    fun result(decision: Decision): Cue? = when {
        decision.matched -> Cue.REACHED
        decision.isDiscovery -> Cue.DISCOVERY
        else -> null
    }

    /** Vibration pattern (off, on, off, on ... in ms) for each cue. */
    fun pattern(cue: Cue): LongArray = when (cue) {
        Cue.VOICE_ON -> longArrayOf(0, 30)
        Cue.REACHED -> longArrayOf(0, 60, 80, 60)
        Cue.DISCOVERY -> longArrayOf(0, 40, 60, 40, 60, 120)
    }
}
