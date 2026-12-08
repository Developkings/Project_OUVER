package org.ouver.core.voice

import kotlin.math.sqrt

/**
 * A person whose voice the app knows: the wearer, or someone who agreed to be recorded.
 * [vectors] are the speaker model's x-vectors of their enrolment sentences. Biometric data: they stay
 * in the app's database and are never logged; [toString] leaves them out.
 */
class VoiceProfile(val id: Long, val name: String, val isWearer: Boolean, val vectors: List<FloatArray>) {
    /** The mean direction of [vectors]; what a new sentence is compared with. */
    val centroid: FloatArray by lazy { VoiceMath.centroid(vectors) }

    override fun toString(): String = "VoiceProfile(id=$id, isWearer=$isWearer, vectors=${vectors.size})"
}

/**
 * The limits of voice identification, measured on the fixture voices in `tests/fixtures/voices/`
 * (tests/fixtures/README.md, "voices"). Cosine similarity of x-vectors: 1 is the same direction.
 * Measured: a held-out sentence scores 0.80 to 0.93 against its own speaker's centroid and at most
 * 0.62 against another's; the real stranger at most 0.35. Single sentences of one voice score at
 * least 0.67 with each other, of two different voices at most 0.53 (Hazel and Susan aside: 0.95).
 */
object VoiceRules {
    /** Fewer speaker-model frames (10 ms each) than this give no vector: the sentence is too short. "Yes." gives 51 to 60. */
    const val MIN_FRAMES = 100

    /** A sentence at least this close to a profile's centroid is that person. */
    const val ACCEPT = 0.70f

    /** Below this for every profile, the voice is nobody known. Between the two: no label. */
    const val REJECT = 0.55f

    /** The best profile must beat the second by this much, or two similar voices would be guessed. */
    const val MARGIN = 0.08f

    /**
     * An unknown sentence at least this close to a Speaker A, B… group joins it. Held-out sentences of
     * one voice score at least 0.69 with each other; Zira and Hazel up to 0.66, so they get no letter
     * rather than the same one.
     */
    const val GROUP_JOIN = 0.68f

    /** Below this for every group, it starts a new group. Between the two: no label. */
    const val GROUP_NEW = 0.55f

    /** Enrolment keeps this many good sentences. */
    const val ENROL_VECTORS = 4

    /** Unknown voices get letters A to Z; a 27th voice in one conversation gets no label. */
    const val MAX_GROUPS = 26
}

object VoiceMath {
    fun cosine(a: FloatArray, b: FloatArray): Float {
        require(a.size == b.size) { "Vectors differ in length" }
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        if (na == 0.0 || nb == 0.0) return 0f
        return (dot / (sqrt(na) * sqrt(nb))).toFloat()
    }

    fun normalized(v: FloatArray): FloatArray {
        var n = 0.0
        for (x in v) n += x * x
        if (n == 0.0) return v.copyOf()
        val s = (1.0 / sqrt(n)).toFloat()
        return FloatArray(v.size) { v[it] * s }
    }

    /** Mean of the unit vectors, so a loud sentence does not outweigh a quiet one. */
    fun centroid(vectors: List<FloatArray>): FloatArray {
        require(vectors.isNotEmpty()) { "No vectors" }
        val out = FloatArray(vectors[0].size)
        for (v in vectors) {
            val u = normalized(v)
            for (i in out.indices) out[i] += u[i]
        }
        return normalized(out)
    }

    /** Little-endian float32 bytes, for storing a vector in the database. */
    fun toBytes(v: FloatArray): ByteArray {
        val out = java.nio.ByteBuffer.allocate(v.size * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        for (x in v) out.putFloat(x)
        return out.array()
    }

    /** The reverse of [toBytes]; null for a length that is not whole floats. */
    fun fromBytes(bytes: ByteArray): FloatArray? {
        if (bytes.isEmpty() || bytes.size % 4 != 0) return null
        val buf = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        return FloatArray(bytes.size / 4) { buf.getFloat() }
    }
}

/** Who said a sentence, as far as the app can tell. */
sealed interface VoiceMatch {
    /** One known profile, clearly. */
    data class Known(val profile: VoiceProfile, val score: Float) : VoiceMatch

    /** Nobody known: far from every profile. */
    data object Unknown : VoiceMatch

    /** Too close to call: near the threshold, or two profiles almost equally close. No label. */
    data object Unsure : VoiceMatch
}

/** Compares a sentence's vector with the known profiles. */
class VoiceMatcher(private val profiles: List<VoiceProfile>) {

    fun match(voice: FloatArray): VoiceMatch {
        val scored = profiles.filter { it.vectors.isNotEmpty() && it.vectors[0].size == voice.size }
            .map { it to VoiceMath.cosine(voice, it.centroid) }
            .sortedByDescending { it.second }
        val best = scored.firstOrNull() ?: return VoiceMatch.Unknown
        if (best.second < VoiceRules.REJECT) return VoiceMatch.Unknown
        if (best.second < VoiceRules.ACCEPT) return VoiceMatch.Unsure
        val second = scored.getOrNull(1)?.second ?: -1f
        if (best.second - second < VoiceRules.MARGIN) return VoiceMatch.Unsure
        return VoiceMatch.Known(best.first, best.second)
    }
}

/**
 * Groups unknown voices of one conversation into Speaker A, B, C…, so a change of speaker shows
 * without any set-up. Each group keeps the running centroid of its sentences.
 */
class SpeakerGroups {
    private val sums = ArrayList<FloatArray>()

    val count: Int get() = sums.size

    /** The group index for [voice] (0 is A), or null when it is too close to call or the letters ran out. */
    fun assign(voice: FloatArray): Int? {
        val unit = VoiceMath.normalized(voice)
        var best = -1
        var bestScore = -2f
        sums.forEachIndexed { i, sum ->
            val s = VoiceMath.cosine(unit, sum)
            if (s > bestScore) {
                bestScore = s
                best = i
            }
        }
        if (best >= 0 && sums[best].size == unit.size && bestScore >= VoiceRules.GROUP_JOIN) {
            val sum = sums[best]
            for (i in sum.indices) sum[i] += unit[i]
            return best
        }
        if (best >= 0 && bestScore >= VoiceRules.GROUP_NEW) return null
        if (sums.size >= VoiceRules.MAX_GROUPS) return null
        sums += unit.copyOf()
        return sums.size - 1
    }

    fun reset() = sums.clear()
}
