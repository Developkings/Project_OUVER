package org.ouver.core.audio

import org.ouver.core.protocol.Audio

/**
 * IMA ADPCM, the Intel/DVI coder, in the block layout of docs/protocol.md 6.3: the first sample is
 * sent whole as the predictor, every later sample as a 4-bit code, two per byte, low nibble first.
 * Each block decodes on its own (it carries its predictor and step index), so a lost block costs only
 * its own samples. The firmware's C coder (firmware/common/audio/ima_adpcm.c) passes the same shared
 * vectors (tests/adpcm/vectors.tsv).
 */
object ImaAdpcm {

    /** Most samples one block may hold at an MTU of 247 (232 code bytes plus the predictor). */
    const val MAX_BLOCK_SAMPLES = 465

    private val INDEX_TABLE = intArrayOf(-1, -1, -1, -1, 2, 4, 6, 8, -1, -1, -1, -1, 2, 4, 6, 8)

    private val STEP_TABLE = intArrayOf(
        7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45,
        50, 55, 60, 66, 73, 80, 88, 97, 107, 118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307,
        337, 371, 408, 449, 494, 544, 598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066,
        2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899,
        15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767,
    )

    /** One encoded block: what goes into an AUDIO message, and the step index to start the next block from. */
    class Block(val predictor: Int, val stepIndex: Int, val codes: ByteArray, val sampleCount: Int, val nextStepIndex: Int)

    /**
     * Encodes [samples] (at least one) starting from [stepIndex]. The encoder's step index carries from
     * block to block, so a stream adapts across blocks while each block still decodes alone.
     */
    fun encode(samples: ShortArray, stepIndex: Int): Block {
        require(samples.isNotEmpty()) { "a block holds at least one sample" }
        require(stepIndex in 0..Audio.MAX_STEP_INDEX) { "step index $stepIndex" }
        val count = samples.size - 1
        val codes = ByteArray((count + 1) / 2)
        var predicted = samples[0].toInt()
        var index = stepIndex
        for (i in 0 until count) {
            var step = STEP_TABLE[index]
            var diff = samples[i + 1] - predicted
            val sign = if (diff < 0) 8 else 0
            if (sign != 0) diff = -diff
            var code = 0
            var change = step shr 3
            if (diff >= step) { code = 4; diff -= step; change += step }
            step = step shr 1
            if (diff >= step) { code = code or 2; diff -= step; change += step }
            step = step shr 1
            if (diff >= step) { code = code or 1; change += step }
            predicted = clamp(if (sign != 0) predicted - change else predicted + change)
            code = code or sign
            index = (index + INDEX_TABLE[code]).coerceIn(0, Audio.MAX_STEP_INDEX)
            codes[i / 2] = if (i % 2 == 0) code.toByte() else (codes[i / 2].toInt() or (code shl 4)).toByte()
        }
        return Block(samples[0].toInt(), stepIndex, codes, count, index)
    }

    /**
     * Decodes a block: [predictor] first, then [sampleCount] samples from [codes]. Throws
     * [IllegalArgumentException] when the codes are too few or the step index is out of range;
     * a decoded [Audio] message has both checked already.
     */
    fun decode(predictor: Int, stepIndex: Int, codes: ByteArray, sampleCount: Int): ShortArray {
        require(stepIndex in 0..Audio.MAX_STEP_INDEX) { "step index $stepIndex" }
        require(sampleCount >= 0 && codes.size >= (sampleCount + 1) / 2) { "codes do not match the sample count" }
        val out = ShortArray(sampleCount + 1)
        var predicted = clamp(predictor)
        var index = stepIndex
        out[0] = predicted.toShort()
        for (i in 0 until sampleCount) {
            val byte = codes[i / 2].toInt()
            val code = if (i % 2 == 0) byte and 0x0F else (byte shr 4) and 0x0F
            val step = STEP_TABLE[index]
            index = (index + INDEX_TABLE[code]).coerceIn(0, Audio.MAX_STEP_INDEX)
            var change = step shr 3
            if (code and 4 != 0) change += step
            if (code and 2 != 0) change += step shr 1
            if (code and 1 != 0) change += step shr 2
            predicted = clamp(if (code and 8 != 0) predicted - change else predicted + change)
            out[i + 1] = predicted.toShort()
        }
        return out
    }

    fun decode(audio: Audio): ShortArray = decode(audio.predictor, audio.stepIndex, audio.codes, audio.sampleCount)

    private fun clamp(value: Int) = value.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
}
