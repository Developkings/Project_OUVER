package org.ouver.core.trainer

/**
 * Which sound was produced. Only the contrasts research §10 lists as measurable are decided:
 * voicing, hiss against no hiss, s against sh, nasal hum against a stop, and vowel quality after
 * calibration. Where the stop is made is not measurable, so the produced consonant keeps the
 * target's place: aiming at "d" and producing a voiceless stop gives "t", never "p" or "k".
 *
 * @property consonant produced consonant id; null when unclear or when no consonant was heard.
 * @property vowel produced vowel id; when vowels are not scored it is the target vowel.
 */
data class Decision(
    val targetConsonant: String?,
    val targetVowel: String?,
    val consonant: String?,
    val vowel: String?,
    val consonantScored: Boolean,
    val vowelScored: Boolean,
    val heard: Boolean,
) {
    /** The target was produced in every part that is scored. */
    val matched: Boolean
        get() = heard &&
            (!consonantScored || consonant == targetConsonant) &&
            (!vowelScored || vowel == targetVowel)

    /** A clear different sound: credited as a discovery and offered next. */
    val isDiscovery: Boolean
        get() = heard && !matched && (consonantScored || vowelScored) &&
            (!consonantScored || consonant != null) && (!vowelScored || vowel != null)
}

class SoundDecider(private val inventory: SoundInventory, private val rules: VoicingRules = VoicingRules.of(inventory.language)) {

    /**
     * Decides what [m] produced against the target [consonantId] (null for a vowel exercise) and
     * [vowelId] (null for a word without a set vowel). [calibration] enables vowel scoring;
     * [sibilants], the user's own s and sh, replaces the fixed s/sh boundary.
     */
    fun decide(
        consonantId: String?,
        vowelId: String?,
        m: AttemptMeasures,
        calibration: VowelCalibration?,
        sibilants: SibilantCalibration? = null,
    ): Decision {
        val target = consonantId?.let { inventory.consonant(it) }
        val consonantScored = target?.scored == true
        val vowelScored = calibration != null && vowelId != null && inventory.vowel(vowelId)?.calibrated == true
        if (!m.heard) return Decision(consonantId, vowelId, null, null, consonantScored, vowelScored, heard = false)
        val consonant = if (consonantScored) consonantFor(target!!, m, sibilants?.boundaryHz ?: S_SH_BOUNDARY_HZ) else consonantId
        val vowel = when {
            vowelScored -> m.vowel?.let { calibration!!.classify(it) }
            else -> vowelId
        }
        return Decision(consonantId, vowelId, consonant, vowel, consonantScored, vowelScored, heard = true)
    }

    private fun consonantFor(target: Consonant, m: AttemptMeasures, sShBoundaryHz: Double): String? = when {
        m.onset == Onset.NONE -> null
        m.onset == Onset.STOP -> stop(target, m.votMs)
        // A long, voiceless puff after a release, while aiming at a stop, is the aspiration of a
        // careful /p t k/ (up to 150 ms when said slowly), not an s: it is read as that stop.
        m.onset == Onset.FRICATIVE && target.manner == Manner.STOP && m.releaseMs != null &&
            m.voicingStartMs != null && rules.fricative(m.hissVoicedShare ?: 0.0) == Voicing.VOICELESS ->
            stop(target, m.voicingStartMs - m.releaseMs)
        m.onset == Onset.FRICATIVE -> {
            val place = when (target.place) {
                Place.LABIAL, Place.LABIODENTAL -> Place.LABIODENTAL
                // A sibilant's place is measurable: the hiss peak tells s from sh (research §10).
                else -> if ((m.hissPeakHz ?: 0.0) >= sShBoundaryHz) Place.ALVEOLAR else Place.POSTALVEOLAR
            }
            pick(Manner.FRICATIVE, place, rules.fricative(m.hissVoicedShare ?: 0.0))
        }
        else -> stopPlace(target.place)?.let { inventory.find(Manner.NASAL, it, true)?.id } // nasal hum
    }

    private fun stop(target: Consonant, vot: Double?): String? {
        val place = stopPlace(target.place)
        val voicing = if (place == null || vot == null) Voicing.UNCLEAR else rules.stop(vot, place)
        return pick(Manner.STOP, place, voicing)
    }

    private fun pick(manner: Manner, place: Place?, voicing: Voicing): String? {
        if (place == null || voicing == Voicing.UNCLEAR) return null
        return inventory.find(manner, place, voicing == Voicing.VOICED)?.id
    }

    /** The stop made at (about) the same place as a target, since stop place is not measured. */
    private fun stopPlace(place: Place): Place? = when (place) {
        Place.LABIAL, Place.LABIODENTAL -> Place.LABIAL
        Place.DENTAL, Place.ALVEOLAR, Place.POSTALVEOLAR -> Place.ALVEOLAR
        Place.VELAR -> Place.VELAR
        else -> null
    }

    companion object {
        /** /s/ peaks at 3.5-5 kHz, /ʃ/ at 2.5-3.5 kHz (Evers et al. 1998, research §10). */
        const val S_SH_BOUNDARY_HZ = 3500.0
    }
}
