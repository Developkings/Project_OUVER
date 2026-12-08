package org.ouver.core.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.ouver.core.voice.VoiceFixtures
import org.ouver.core.voice.VoiceProfile
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * The dictionary's matcher and gate on synthetic "words": each word is a sequence of tones with
 * harmonics, and each take varies its speed, pitch and noise a little, like a person saying it again.
 * The real-speech numbers come from the fixture (`:tools:run --args="dictionary ..."`).
 */
class DictionaryTest {

    private fun take(tones: List<Double>, seed: Int, stretch: Double = 1.0, pitch: Double = 1.0, noise: Double = 300.0): ShortArray {
        val r = Random(seed)
        val segment = (0.16 * stretch * 16_000).toInt()
        val pad = 1_600
        val out = ShortArray(pad * 2 + segment * tones.size)
        for ((k, f0) in tones.withIndex()) {
            val f = f0 * pitch
            for (n in 0 until segment) {
                val t = n / 16_000.0
                val v = 6000 * sin(2 * PI * f * t) + 3000 * sin(2 * PI * 2 * f * t) + 1500 * sin(2 * PI * 3 * f * t)
                out[pad + k * segment + n] = v.toInt().toShort()
            }
        }
        for (i in out.indices) out[i] = (out[i] + (r.nextDouble() * 2 - 1) * noise).toInt().coerceIn(-32768, 32767).toShort()
        return out
    }

    private val shapes = mapOf(
        1L to listOf(300.0, 500.0, 800.0),
        2L to listOf(800.0, 500.0, 300.0),
        3L to listOf(400.0, 1200.0, 400.0),
        4L to listOf(1500.0, 1500.0, 700.0),
        5L to listOf(250.0, 250.0, 1000.0, 1000.0),
    )

    private fun teach(): DtwWordMatcher = DtwWordMatcher().also { m ->
        m.load(shapes.map { (id, tones) ->
            TaughtWord(id, "word $id", listOf(
                take(tones, seed = id.toInt() * 10 + 1),
                take(tones, seed = id.toInt() * 10 + 2, stretch = 1.08, pitch = 1.02),
                take(tones, seed = id.toInt() * 10 + 3, stretch = 0.94, pitch = 0.98),
            ))
        })
    }

    @Test
    fun aNewTakeOfEachWordMatchesThatWord() {
        val m = teach()
        for ((id, tones) in shapes) {
            val r = m.match(take(tones, seed = 900 + id.toInt(), stretch = 1.03, pitch = 1.01))
            assertTrue("word $id gave $r", r is WordMatch.Sure && r.id == id)
            r as WordMatch.Sure
            assertTrue(r.percent in 50..100)
        }
    }

    @Test
    fun anUntaughtSoundIsNotAWord() {
        val m = teach()
        val r = m.match(take(listOf(2500.0, 200.0, 2500.0, 200.0), seed = 77))
        assertFalse("untaught sound gave $r", r is WordMatch.Sure)
    }

    @Test
    fun silenceAndAnEmptyDictionaryGiveNothing() {
        assertEquals(WordMatch.Nothing, teach().match(ShortArray(16_000)))
        assertEquals(WordMatch.Nothing, DtwWordMatcher().match(take(shapes.getValue(1L), seed = 5)))
    }

    @Test
    fun aSoundLongerThanAPhraseIsNotMatched() {
        val long = take(List(60) { 300.0 + it * 10 }, seed = 3)
        assertTrue(DictionaryRules.durationMs(long) > DictionaryRules.MAX_SOUND_MS)
        assertEquals(WordMatch.Unsure(null), teach().match(long))
    }

    @Test
    fun twoWordsTaughtWithTheSameSoundAreNeverSure() {
        // Planted fault for the margin: without it, the nearer of two identical words would win.
        val tones = shapes.getValue(1L)
        val m = DtwWordMatcher()
        m.load(listOf(
            TaughtWord(1, "tea", List(3) { take(tones, seed = it + 1) }),
            TaughtWord(2, "tee", List(3) { take(tones, seed = it + 11) }),
        ))
        val r = m.match(take(tones, seed = 99))
        assertTrue("identical words gave $r", r is WordMatch.Unsure)
    }

    @Test
    fun aWordWithAnOddTakeIsOftenUnsureAndNamesThatTake() {
        val m = DtwWordMatcher()
        val good = shapes.getValue(1L)
        m.load(listOf(
            TaughtWord(1, "good", List(3) { take(good, seed = it + 1) }),
            // Take 2 (index 1) is a different sound altogether.
            TaughtWord(2, "odd", listOf(
                take(shapes.getValue(2L), seed = 21),
                take(shapes.getValue(4L), seed = 22),
                take(shapes.getValue(2L), seed = 23),
            )),
            TaughtWord(3, "other", List(3) { take(shapes.getValue(3L), seed = it + 31) }),
        ))
        assertEquals(WordQuality(oftenUnsure = false, oddTake = null), m.quality(1))
        assertEquals(WordQuality(oftenUnsure = true, oddTake = 1), m.quality(2))
        assertNull(m.quality(42))
    }

    @Test
    fun aSilentTakeIsLeftOutAndTheOddTakeKeepsItsPlace() {
        val m = DtwWordMatcher()
        m.load(listOf(
            TaughtWord(1, "a", listOf(
                ShortArray(8_000),
                take(shapes.getValue(1L), seed = 1),
                take(shapes.getValue(5L), seed = 2),
                take(shapes.getValue(1L), seed = 3),
            )),
            TaughtWord(2, "b", List(3) { take(shapes.getValue(2L), seed = it + 11) }),
        ))
        // Index 2 of the original list, not index 1 of the kept takes.
        assertEquals(2, m.quality(1)?.oddTake)
    }

    @Test
    fun takeChecksFollowTheLimits() {
        assertEquals(TakeCheck.TOO_SHORT, DictionaryGate.check(ShortArray(16_000 / 10), voiced = true))
        assertEquals(TakeCheck.TOO_LONG, DictionaryGate.check(ShortArray(16_000 * 6), voiced = true))
        assertEquals(TakeCheck.SILENT, DictionaryGate.check(ShortArray(16_000), voiced = false))
        assertEquals(TakeCheck.OK, DictionaryGate.check(ShortArray(16_000), voiced = true))
        assertTrue(DictionaryGate.tooShortForVoice(ShortArray(16_000 / 2), wearerRecorded = true))
        assertFalse(DictionaryGate.tooShortForVoice(ShortArray(16_000 / 2), wearerRecorded = false))
        assertFalse(DictionaryGate.tooShortForVoice(ShortArray(16_000 * 2), wearerRecorded = true))
    }

    @Test
    fun trimKeepsTheSoundWithATenthOfASecondEachSide() {
        val sound = take(shapes.getValue(1L), seed = 4, noise = 0.0)
        val padded = ShortArray(16_000) + sound + ShortArray(24_000)
        val t = DictionaryRules.trim(padded)
        // take() itself has 0.1 s of quiet each side, so the trimmed take is about the take's length.
        assertTrue("trimmed to ${t.size}", kotlin.math.abs(t.size - sound.size) < 400)
        assertEquals(0, DictionaryRules.trim(ShortArray(16_000)).size)
        assertEquals(0, DictionaryRules.trim(ShortArray(0)).size)
    }

    @Test
    fun textMustBeShortAndNotBlank() {
        assertTrue(DictionaryRules.validText("Coffee, please"))
        assertFalse(DictionaryRules.validText("   "))
        assertFalse(DictionaryRules.validText("x".repeat(DictionaryRules.MAX_TEXT + 1)))
        assertTrue(DictionaryRules.validText("  " + "x".repeat(DictionaryRules.MAX_TEXT) + "  "))
    }

    @Test
    fun withAWearerOnlyTheirVoiceIsHeard() {
        val wearer = VoiceFixtures.profile(1, "zira", isWearer = true)
        val other = VoiceFixtures.profile(2, "george")
        val profiles = listOf(wearer, other)
        val zira = VoiceFixtures.of("zira", "held").first().vector
        val george = VoiceFixtures.of("george", "held").first().vector
        assertTrue(DictionaryGate.accepts(zira, profiles))
        assertFalse(DictionaryGate.accepts(george, profiles))
        // Too short for a voice vector: left out (strict, user's choice).
        assertFalse(DictionaryGate.accepts(null, profiles))
    }

    @Test
    fun withoutAWearerEverySentenceIsHeard() {
        val profiles: List<VoiceProfile> = listOf(VoiceFixtures.profile(2, "george"))
        assertTrue(DictionaryGate.accepts(null, profiles))
        assertTrue(DictionaryGate.accepts(VoiceFixtures.of("george", "held").first().vector, profiles))
        assertTrue(DictionaryGate.accepts(null, emptyList()))
    }

    @Test
    fun logsNeverHoldTheWordOrTheAudio() {
        val sure = WordMatch.Sure(1, "secret word", 0.5)
        assertFalse(sure.toString().contains("secret"))
        assertFalse(TaughtWord(1, "secret word", emptyList()).toString().contains("secret"))
    }
}
