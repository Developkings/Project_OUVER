package org.ouver.core.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/** Done when 1 of M04c: identification on real speaker-model vectors of 4 known voices and a stranger. */
class VoiceMatchTest {

    private val profiles = VoiceFixtures.DISTINCT.mapIndexed { i, v -> VoiceFixtures.profile(i + 1L, v) }
    private val matcher = VoiceMatcher(profiles)

    @Test
    fun fixtureHasEnoughVectors() {
        for (v in VoiceFixtures.DISTINCT + "susan") {
            assertEquals("$v enrol", VoiceRules.ENROL_VECTORS, VoiceFixtures.of(v, "enrol").size)
            assertEquals("$v held", 3, VoiceFixtures.of(v, "held").size)
        }
        assertTrue(VoiceFixtures.of("stranger", "held").isNotEmpty())
    }

    @Test
    fun heldOutSentencesGoToTheRightProfile() {
        var checked = 0
        for (v in VoiceFixtures.DISTINCT) {
            for (row in VoiceFixtures.of(v, "held")) {
                val m = matcher.match(row.vector)
                assertTrue("${row.file} gave $m", m is VoiceMatch.Known && m.profile.name == v)
                checked++
            }
        }
        assertEquals(12, checked)
    }

    @Test
    fun aFifthSpeakerIsRejectedAsUnknown() {
        for (row in VoiceFixtures.of("stranger", "held")) {
            assertEquals(row.file, VoiceMatch.Unknown, matcher.match(row.vector))
        }
    }

    @Test
    fun aPlantedNearThresholdVectorGetsNoLabel() {
        val zira = profiles.first { it.name == "zira" }
        assertEquals(VoiceMatch.Unsure, matcher.match(planted(zira, VoiceRules.ACCEPT - 0.01f)))
        assertEquals(VoiceMatch.Unsure, matcher.match(planted(zira, VoiceRules.REJECT + 0.01f)))
        assertEquals(VoiceMatch.Unknown, matcher.match(planted(zira, VoiceRules.REJECT - 0.01f)))
        // Just above the line it is named: the planted vectors sit where intended.
        val above = matcher.match(planted(zira, VoiceRules.ACCEPT + 0.01f))
        assertTrue("$above", above is VoiceMatch.Known && above.profile === zira)
    }

    @Test
    fun twoCloseVoicesAreNeverGuessed() {
        // Hazel and Susan score 0.94 with each other: with both known, neither may be named.
        val close = listOf(VoiceFixtures.profile(1, "hazel"), VoiceFixtures.profile(2, "susan"))
        val m = VoiceMatcher(close)
        for (row in VoiceFixtures.of("hazel", "held") + VoiceFixtures.of("susan", "held")) {
            assertEquals(row.file, VoiceMatch.Unsure, m.match(row.vector))
        }
    }

    @Test
    fun noProfilesMeansUnknown() {
        assertEquals(VoiceMatch.Unknown, VoiceMatcher(emptyList()).match(VoiceFixtures.of("zira", "held")[0].vector))
    }

    @Test
    fun aVectorOfAnotherLengthIsNotCompared() {
        assertEquals(VoiceMatch.Unknown, matcher.match(FloatArray(16) { 1f }))
    }

    @Test
    fun shortSentencesFromTheFixtureHaveTooFewFrames() {
        val shorts = VoiceFixtures.rows.filter { it.role == "short" }
        assertTrue(shorts.isNotEmpty())
        for (row in shorts) assertTrue("${row.file}: ${row.frames}", row.frames < VoiceRules.MIN_FRAMES)
        for (row in VoiceFixtures.rows.filter { it.role != "short" && it.voice != "stranger" }) {
            assertTrue("${row.file}: ${row.frames}", row.frames >= VoiceRules.MIN_FRAMES)
        }
    }

    @Test
    fun vectorsSurviveTheDatabaseBytes() {
        val v = VoiceFixtures.rows[0].vector
        val back = VoiceMath.fromBytes(VoiceMath.toBytes(v))!!
        assertTrue(v.contentEquals(back))
        assertNull(VoiceMath.fromBytes(ByteArray(5)))
        assertNull(VoiceMath.fromBytes(ByteArray(0)))
    }

    @Test
    fun profileTextNeverHoldsTheVectors() {
        val p = profiles[0]
        assertTrue(!p.toString().contains(p.vectors[0][0].toString()))
        assertTrue(!p.toString().contains(p.name))
    }

    /**
     * A vector at exactly [score] cosine to [p]'s centroid and orthogonal to every other centroid's
     * remainder: its similarity to the others is score times theirs to [p], far below the margin.
     */
    private fun planted(p: VoiceProfile, score: Float): FloatArray {
        val c = p.centroid
        val basis = mutableListOf(c)
        for (o in profiles) if (o !== p) basis += orthogonalTo(o.centroid, basis)
        var r = FloatArray(c.size) { ((it * 7919) % 101 - 50) / 50f }
        r = orthogonalTo(r, basis)
        val s = score.toDouble()
        val t = sqrt(1 - s * s)
        return FloatArray(c.size) { (s * c[it] + t * r[it]).toFloat() }
    }

    private fun orthogonalTo(v: FloatArray, basis: List<FloatArray>): FloatArray {
        val out = v.copyOf()
        for (b in basis) {
            val d = out.indices.sumOf { out[it].toDouble() * b[it] }
            for (i in out.indices) out[i] -= (d * b[i]).toFloat()
        }
        return VoiceMath.normalized(out)
    }
}
