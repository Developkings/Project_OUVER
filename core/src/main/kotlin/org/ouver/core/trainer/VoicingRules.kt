package org.ouver.core.trainer

enum class Voicing { VOICED, VOICELESS, UNCLEAR }

/**
 * Per-language decision of voiced against voiceless. One shared threshold fails (research §10):
 * European Portuguese marks a voiced stop by voicing during the closure, English by a short lag
 * after the release against a long one. A value between the two bands is [Voicing.UNCLEAR] and is
 * credited as neither sound.
 *
 * Voice onset time (VOT) is the time from the release to the start of voicing, in ms; negative
 * when voicing starts during the closure.
 */
interface VoicingRules {
    val language: TrainerLanguage

    fun stop(votMs: Double, place: Place): Voicing

    /** [voicedShare] is the share of the hiss frames in which the voice is on, 0..1. */
    fun fricative(voicedShare: Double): Voicing = when {
        voicedShare >= FRICATIVE_VOICED_SHARE -> Voicing.VOICED
        voicedShare <= FRICATIVE_VOICELESS_SHARE -> Voicing.VOICELESS
        else -> Voicing.UNCLEAR
    }

    companion object {
        const val FRICATIVE_VOICED_SHARE = 0.5
        const val FRICATIVE_VOICELESS_SHARE = 0.25

        fun of(language: TrainerLanguage): VoicingRules = when (language) {
            TrainerLanguage.EN -> EnglishVoicing
            TrainerLanguage.PT -> PortugueseVoicing
        }
    }
}

/**
 * European Portuguese (Lousada et al. 2010, research §10): /b d g/ are voiced before the release
 * (-114, -89, -73 ms); /p t k/ have a short lag (20, 28, 51 ms). Voicing must start at least
 * [MIN_PREVOICING_MS] before the release to count as voiced; any start at or after the release is
 * voiceless, whatever the lag. A short-lag English /b/ is therefore not a Portuguese /b/.
 */
object PortugueseVoicing : VoicingRules {
    const val MIN_PREVOICING_MS = -20.0
    override val language = TrainerLanguage.PT

    override fun stop(votMs: Double, place: Place): Voicing = when {
        votMs <= MIN_PREVOICING_MS -> Voicing.VOICED
        votMs >= 0.0 -> Voicing.VOICELESS
        else -> Voicing.UNCLEAR
    }
}

/**
 * English: voiced stops have voicing during the closure or a short lag, voiceless stops a long lag
 * (research §10). Band edges per place follow the published means (Lisker and Abramson 1964:
 * /b d g/ about 1, 5, 21 ms; /p t k/ about 58, 70, 80 ms; to be confirmed and tuned in T1). The gap
 * between the bands is unclear, so a Portuguese short-lag /p/ (20 ms) is accepted as neither.
 */
object EnglishVoicing : VoicingRules {
    override val language = TrainerLanguage.EN

    /** (largest VOT still voiced, smallest VOT already voiceless) in ms. */
    private fun band(place: Place): Pair<Double, Double> = when (place) {
        Place.LABIAL, Place.LABIODENTAL -> 15.0 to 30.0
        Place.VELAR, Place.UVULAR -> 30.0 to 45.0
        else -> 20.0 to 35.0
    }

    override fun stop(votMs: Double, place: Place): Voicing {
        val (voicedMax, voicelessMin) = band(place)
        return when {
            votMs <= voicedMax -> Voicing.VOICED
            votMs >= voicelessMin -> Voicing.VOICELESS
            else -> Voicing.UNCLEAR
        }
    }
}
