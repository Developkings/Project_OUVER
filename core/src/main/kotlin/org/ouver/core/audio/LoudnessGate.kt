package org.ouver.core.audio

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.ouver.core.speech.AudioSource
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Settings of [LoudnessGate]. Times are in milliseconds of audio, levels in dB relative to full scale.
 *
 * @property openAboveNoiseDb how far above the rolling noise level a block must be to count as speech.
 * @property closeAboveNoiseDb a lower bar used while open, so a voice that drops a little does not close the gate.
 * @property minimumSpeechDb blocks quieter than this never open the gate, however quiet the room is.
 * @property attackMs speech must last this long before the gate opens; shorter clicks are ignored.
 * @property hangoverMs the gate stays open this long after the last speech block, so the engine hears the
 *   pause it needs to settle a sentence.
 * @property preRollMs audio kept from before the gate opened and passed on first, so the first word is whole.
 * @property noiseRiseMs about how long the noise level takes to follow a louder room. It follows a quieter room at once.
 * @property openNoiseRiseMs the same while the gate is open: much slower, so speech itself is not taken for noise.
 */
data class GateConfig(
    val openAboveNoiseDb: Double = 9.0,
    val closeAboveNoiseDb: Double = 5.0,
    val minimumSpeechDb: Double = -55.0,
    val attackMs: Int = 60,
    val hangoverMs: Int = 1_200,
    val preRollMs: Int = 600,
    val noiseRiseMs: Int = 3_000,
    val openNoiseRiseMs: Int = 12_000,
) {
    init {
        require(openAboveNoiseDb >= closeAboveNoiseDb) { "the open bar must not be below the close bar" }
        require(attackMs >= 0 && hangoverMs >= 0 && preRollMs >= 0) { "times must not be negative" }
        require(noiseRiseMs > 0 && openNoiseRiseMs > 0) { "noise rise times must be positive" }
    }
}

/**
 * Lets audio through only while someone speaks louder than the background, measured against a rolling
 * noise level. It keeps a pre-roll of recent audio, so when it opens the first word is passed on whole.
 *
 * Audio is measured in blocks of [BLOCK_MS]; frames of any size go in, and what passes comes out per
 * input frame. Not thread-safe: one audio stream per gate.
 */
class LoudnessGate(private val config: GateConfig = GateConfig()) {

    /** True while audio passes. */
    var isOpen = false
        private set

    /** The current noise level in dBFS, or null before the first block. */
    var noiseDb: Double? = null
        private set

    /** Samples seen and samples passed, for status lines and tests. Counts only, never audio. */
    var samplesIn = 0L
        private set
    var samplesOut = 0L
        private set

    /** Sample index (from the first sample seen) of the first sample passed, or -1 when nothing passed yet. */
    var firstPassedSample = -1L
        private set

    private val blockSamples = AudioSource.SAMPLE_RATE_HZ * BLOCK_MS / 1000
    private val attackBlocks = blocksFor(config.attackMs)
    private val hangoverBlocks = blocksFor(config.hangoverMs)
    private val preRollBlocks = blocksFor(config.preRollMs)
    private val riseAlpha = BLOCK_MS.toDouble() / config.noiseRiseMs
    private val openRiseAlpha = BLOCK_MS.toDouble() / config.openNoiseRiseMs

    private val partial = ShortArray(blockSamples)
    private var partialCount = 0
    /** Recent blocks while closed, each with the stream index of its first sample. */
    private val preRoll = ArrayDeque<Pair<Long, ShortArray>>()
    private var loudBlocks = 0
    private var quietBlocks = 0

    /** Feeds [frame] and returns the audio that passes, possibly empty. */
    fun process(frame: ShortArray): ShortArray {
        val out = ArrayList<ShortArray>()
        var i = 0
        while (i < frame.size) {
            val take = minOf(blockSamples - partialCount, frame.size - i)
            frame.copyInto(partial, partialCount, i, i + take)
            partialCount += take
            i += take
            if (partialCount == blockSamples) {
                block(partial.copyOf(), out)
                partialCount = 0
            }
        }
        return join(out)
    }

    /** Audio held back in an unfinished block, passed when the gate is open; call when the stream ends. */
    fun flush(): ShortArray {
        if (partialCount == 0 || !isOpen) return ShortArray(0)
        val rest = partial.copyOf(partialCount)
        partialCount = 0
        val out = ArrayList<ShortArray>()
        pass(samplesIn, rest, out)
        samplesIn += rest.size
        return join(out)
    }

    private fun block(samples: ShortArray, out: MutableList<ShortArray>) {
        val start = samplesIn
        samplesIn += samples.size
        val level = levelDb(samples)
        val noise = noiseDb ?: level.also { noiseDb = it }
        val speechBar = max(config.minimumSpeechDb, noise + if (isOpen) config.closeAboveNoiseDb else config.openAboveNoiseDb)
        val loud = level >= speechBar
        if (!isOpen) {
            preRoll.addLast(start to samples)
            while (preRoll.size > preRollBlocks + attackBlocks) preRoll.removeFirst()
            loudBlocks = if (loud) loudBlocks + 1 else 0
            if (loudBlocks >= attackBlocks.coerceAtLeast(1)) {
                isOpen = true
                quietBlocks = 0
                // The pre-roll holds the attack blocks too, so this block is already in it.
                for ((at, held) in preRoll) pass(at, held, out)
                preRoll.clear()
            } else {
                trackNoise(level, noise)
            }
            return
        }
        pass(start, samples, out)
        if (loud) {
            quietBlocks = 0
        } else {
            quietBlocks++
            if (quietBlocks > hangoverBlocks) {
                isOpen = false
                loudBlocks = 0
            }
        }
        // While open the noise level rises much more slowly, so a long sentence does not lift it to the
        // voice, yet a fan or engine that starts and keeps running becomes background and closes the gate.
        trackNoise(level, noise, openRiseAlpha)
    }

    private fun trackNoise(level: Double, noise: Double, alpha: Double = riseAlpha) {
        noiseDb = if (level < noise) level else noise + (level - noise) * alpha
    }

    /** Passes [samples], which started at sample [start] of the stream. */
    private fun pass(start: Long, samples: ShortArray, out: MutableList<ShortArray>) {
        if (firstPassedSample < 0) firstPassedSample = start
        samplesOut += samples.size
        out.add(samples)
    }

    private fun blocksFor(ms: Int) = (ms + BLOCK_MS - 1) / BLOCK_MS

    private fun join(parts: List<ShortArray>): ShortArray {
        if (parts.size == 1) return parts[0]
        val all = ShortArray(parts.sumOf { it.size })
        var at = 0
        for (p in parts) {
            p.copyInto(all, at)
            at += p.size
        }
        return all
    }

    companion object {
        const val BLOCK_MS = 20
        private const val SILENCE_DB = -96.0

        /** Root-mean-square level of [samples] in dBFS; digital silence is [SILENCE_DB]. */
        fun levelDb(samples: ShortArray): Double {
            if (samples.isEmpty()) return SILENCE_DB
            var sum = 0.0
            for (s in samples) sum += s.toDouble() * s
            val rms = sqrt(sum / samples.size) / Short.MAX_VALUE
            return if (rms <= 0.0) SILENCE_DB else max(SILENCE_DB, 20 * log10(rms))
        }
    }
}

/** [source] with only the audio a [LoudnessGate] lets through. A fresh gate per collection. */
class GatedAudioSource(
    private val source: AudioSource,
    private val config: GateConfig = GateConfig(),
    /** Told about every gate made, so the caller can read its state (open or closed, counts). */
    private val onGate: (LoudnessGate) -> Unit = {},
) : AudioSource {
    override val frames: Flow<ShortArray> = flow {
        val gate = LoudnessGate(config).also(onGate)
        source.frames.collect { frame ->
            val passed = gate.process(frame)
            if (passed.isNotEmpty()) emit(passed)
        }
        val rest = gate.flush()
        if (rest.isNotEmpty()) emit(rest)
    }
}
