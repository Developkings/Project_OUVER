package org.ouver.core.trainer

import kotlin.math.max

/** How the sound before the vowel began, as far as the audio shows it. */
enum class Onset { NONE, STOP, FRICATIVE, NASAL }

/**
 * Everything measured in one attempt (a consonant-vowel syllable or the start of a word).
 * Times are ms from the start of the recording. Null means "not present" or "not measurable here".
 */
data class AttemptMeasures(
    val heard: Boolean,
    val onset: Onset,
    val releaseMs: Double?,
    val voicingStartMs: Double?,
    /** Voice onset time: voicing start minus release; negative when the voice starts in the closure. */
    val votMs: Double?,
    val hissMs: Double,
    val hissPeakHz: Double?,
    val hissVoicedShare: Double?,
    val murmurMs: Double,
    val vowelStartMs: Double?,
    val vowel: VowelPoint?,
    val pitchHz: Double?,
    val loudnessDb: Double,
    val lengthMs: Double,
)

/**
 * Turns the frames of one attempt into [AttemptMeasures]. The vowel is the longest voiced stretch
 * that is loud and has little hiss; everything in the 400 ms before it belongs to the consonant.
 */
object AttemptAnalyzer {
    private const val ACTIVE_ABOVE_FLOOR_DB = 12.0
    private const val VOWEL_BELOW_PEAK_DB = 18.0
    private const val MIN_VOWEL_MS = 60.0
    private const val ONSET_WINDOW_MS = 400.0
    private const val MAX_VOICE_GAP = 8 // frames: a release can hide the voice from YIN for 40 ms
    private const val VOWEL_MAX_YIN_GAP = 3 // frames: 15 ms, under the 20 ms YIN window
    private const val VOICE_START_BELOW_VOWEL_DB = 20.0
    private const val HISS_RATIO = 0.4
    private const val HISS_ABOVE_FLOOR_DB = 15.0
    private const val MIN_FRICATIVE_MS = 80.0
    private const val MIN_NASAL_MS = 40.0
    private const val NASAL_BELOW_VOWEL_DB = 20.0
    private const val RELEASE_RISE_DB = 15.0
    private const val HUM_RELEASE_FRAMES = 3 // 15 ms: a release this close to the hum's start began it

    fun analyze(samples: ShortArray, analyzer: FrameAnalyzer = FrameAnalyzer()): AttemptMeasures =
        analyze(Dsp.toDoubles(samples), analyzer.analyze(samples))

    fun analyze(x: DoubleArray, frames: List<Frame>): AttemptMeasures {
        if (frames.isEmpty()) return silent()
        val floor = FrameAnalyzer.percentile(frames.map { it.db }, 0.1)
        val highFloor = FrameAnalyzer.percentile(frames.map { it.highDb }, 0.1)
        val active = frames.indices.filter { frames[it].db > floor + ACTIVE_ABOVE_FLOOR_DB && frames[it].db > -65 }
        if (active.isEmpty()) return silent()
        val peak = frames.maxOf { it.db }
        val lengthMs = (active.last() - active.first() + 1) * FrameAnalyzer.HOP_MS
        val loudness = active.map { frames[it].db }.average()

        // A vowel frame that YIN briefly misses (aperiodicity just over its limit, as in a low or
        // rough voice) is bridged when the gap is shorter than one YIN window, so one vowel is
        // not split in two runs that are each too short to measure.
        val vowelLike = { f: Frame -> f.hissRatio < 0.3 && f.db > peak - VOWEL_BELOW_PEAK_DB }
        val vowelRun = longestRun(frames, maxGap = VOWEL_MAX_YIN_GAP, bridge = vowelLike) { f -> f.voiced && vowelLike(f) }
            ?.takeIf { (it.last - it.first + 1) * FrameAnalyzer.HOP_MS >= MIN_VOWEL_MS }
        val vowelStart = vowelRun?.first ?: (active.last() + 1)
        val windowStart = max(0, vowelStart - (ONSET_WINDOW_MS / FrameAnalyzer.HOP_MS).toInt())
        val before = windowStart until vowelStart

        // Hiss: the longest stretch before the vowel with most energy above 2 kHz.
        val hissRun = longestRun(frames, before) { f -> f.hissRatio > HISS_RATIO && f.highDb > highFloor + HISS_ABOVE_FLOOR_DB }
        val hissMs = hissRun?.let { (it.last - it.first + 1) * FrameAnalyzer.HOP_MS } ?: 0.0
        val hissPeak = hissRun?.let { r -> median(r.map { frames[it].hissPeakHz }) }
        val hissVoiced = hissRun?.let { r -> r.count { frames[it].voiced }.toDouble() / r.count() }

        val vowelLow = vowelRun?.let { r -> median(r.map { frames[it].lowDb }) }
        val release = findRelease(frames, windowStart, minOf(vowelStart + 2, frames.size), highFloor)

        // Voice start: walk back from the vowel through voiced frames, bridging the short gaps where
        // a release or a fast change of loudness hides the period from YIN.
        var voiceStart: Int? = null
        var murmur = 0
        if (vowelRun != null && vowelLow != null) {
            var i = vowelStart
            var gap = 0
            var j = vowelStart - 1
            while (j >= windowStart) {
                if (frames[j].voiced) {
                    i = j; gap = 0
                    // Nasal hum: strong voicing with little hiss; a closure's voice bar is much weaker.
                    if (frames[j].hissRatio < 0.25 && frames[j].lowDb > vowelLow - NASAL_BELOW_VOWEL_DB) murmur++
                } else if (++gap > MAX_VOICE_GAP) {
                    break
                }
                j--
            }
            // YIN needs a few periods, so it finds the voice late; the low band shows the true start.
            val releaseIdx = release ?: -1
            while (i - 1 > maxOf(windowStart - 1, releaseIdx) && !frames[i - 1].voiced &&
                frames[i - 1].lowDb > vowelLow - VOICE_START_BELOW_VOWEL_DB) i--
            voiceStart = i
        }
        // On a real phone (M09e) the hum is often too weak or rough for YIN, so it is also measured
        // as the stretch of strong low band and little hiss that runs straight into the vowel. A
        // stretch that begins at a release is a stop's voicing, not a hum.
        var hum = 0
        if (vowelRun != null && vowelLow != null) {
            var j = vowelStart - 1
            while (j >= windowStart && frames[j].hissRatio < 0.25 && frames[j].lowDb > vowelLow - NASAL_BELOW_VOWEL_DB &&
                frames[j].db > floor + ACTIVE_ABOVE_FLOOR_DB) j--
            val humStart = j + 1
            val startsAtRelease = release != null && release in humStart - HUM_RELEASE_FRAMES..humStart + HUM_RELEASE_FRAMES
            if (!startsAtRelease) hum = vowelStart - humStart
        }
        val murmurMs = maxOf(murmur, hum) * FrameAnalyzer.HOP_MS

        val onset = when {
            hissMs >= MIN_FRICATIVE_MS -> Onset.FRICATIVE
            murmurMs >= MIN_NASAL_MS -> Onset.NASAL
            release != null -> Onset.STOP
            else -> Onset.NONE
        }
        val releaseMs = release?.let { frames[it].timeMs }
        val voiceStartMs = voiceStart?.let { frames[it].timeMs }
        val vot = if (onset == Onset.STOP && releaseMs != null && voiceStartMs != null) voiceStartMs - releaseMs else null

        val vowelPoint = vowelRun?.let { measureVowel(x, frames, it) }
        val pitch = vowelRun?.let { r -> median(r.mapNotNull { frames[it].pitchHz }.ifEmpty { return@let null }) }
        return AttemptMeasures(
            heard = true, onset = onset, releaseMs = releaseMs, voicingStartMs = voiceStartMs, votMs = vot,
            hissMs = hissMs, hissPeakHz = hissPeak, hissVoicedShare = hissVoiced, murmurMs = murmurMs,
            vowelStartMs = vowelRun?.let { frames[it.first].timeMs }, vowel = vowelPoint, pitchHz = pitch,
            loudnessDb = loudness, lengthMs = lengthMs,
        )
    }

    /**
     * The release of a stop: the sharpest rise of the high band (over 10 ms) that starts from a quiet
     * closure. Returns the frame index, or null when nothing rises fast enough.
     */
    private fun findRelease(frames: List<Frame>, from: Int, to: Int, highFloor: Double): Int? {
        var best: Int? = null
        var bestRise = RELEASE_RISE_DB
        for (i in maxOf(from, 2) until to) {
            val rise = frames[i].highDb - frames[i - 2].highDb
            if (rise >= bestRise && frames[i - 2].highDb < highFloor + RELEASE_RISE_DB) {
                bestRise = rise
                best = i
            }
        }
        // Place the release at the first frame of the rise, not its end.
        return best?.let { if (frames[it - 1].highDb - frames[it - 2].highDb >= RELEASE_RISE_DB / 2) it - 1 else it }
    }

    /** F1 and F2 of the vowel: median over the middle half of its frames, at 8 kHz. */
    fun measureVowel(x: DoubleArray, frames: List<Frame>, run: IntRange): VowelPoint? {
        val n = run.last - run.first + 1
        val from = run.first + n / 4
        val to = run.last - n / 4
        val f1s = ArrayList<Double>()
        val f2s = ArrayList<Double>()
        for (i in from..to step 2) {
            val center = (frames[i].timeMs * Dsp.RATE / 1000).toInt()
            val point = formantsAt(x, center) ?: continue
            f1s += point.f1; f2s += point.f2
        }
        if (f1s.isEmpty()) return null
        return VowelPoint(median(f1s), median(f2s))
    }

    /** F1 and F2 of 30 ms of audio centred on sample [center], or null if they cannot be found. */
    fun formantsAt(x: DoubleArray, center: Int): VowelPoint? {
        val half = 240 // 30 ms at 16 kHz
        if (center - half < 0 || center + half > x.size) return null
        val piece = x.copyOfRange(center - half, center + half)
        val at8k = Dsp.decimateByTwo(piece)
        val f = Lpc.formants(at8k, Dsp.RATE / 2).filter { it.hz >= 150 }
        if (f.size < 2) return null
        return VowelPoint(f[0].hz, f[1].hz)
    }

    private fun silent() = AttemptMeasures(false, Onset.NONE, null, null, null, 0.0, null, null, 0.0, null, null, null, -120.0, 0.0)

    /**
     * The longest run of frames passing [test]. Up to [maxGap] frames in a row that fail [test] but
     * pass [bridge] are taken into the run when [test] passes again after them.
     */
    private fun longestRun(
        frames: List<Frame>,
        range: IntRange = frames.indices,
        maxGap: Int = 0,
        bridge: (Frame) -> Boolean = { false },
        test: (Frame) -> Boolean,
    ): IntRange? {
        var best: IntRange? = null
        var start = -1
        var lastOk = -1
        for (i in range.first..range.last + 1) {
            val ok = i <= range.last && test(frames[i])
            if (ok) {
                if (start < 0) start = i
                lastOk = i
                continue
            }
            if (start >= 0 && i <= range.last && i - lastOk <= maxGap && bridge(frames[i])) continue
            if (start >= 0) {
                if (best == null || lastOk - start + 1 > best.last - best.first + 1) best = start..lastOk
                start = -1
            }
        }
        return best
    }

    fun median(values: List<Double>): Double {
        val s = values.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }
}
