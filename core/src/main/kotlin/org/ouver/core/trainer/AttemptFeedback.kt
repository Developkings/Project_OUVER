package org.ouver.core.trainer

/**
 * The one line the result card shows about what was measured. Each names only a contrast research
 * §10 lists as measurable (voice timing, hiss, s against sh, hum, the user's own vowels), never
 * where the tongue or lips were.
 */
enum class Measured {
    MATCH,
    NOT_HEARD,
    /** The vowel came with nothing measurable before it. */
    NO_ONSET,
    /** The voice started with the pop (a voiced stop in English, a short lag in Portuguese). */
    VOICE_WITH_POP,
    /** The voice came in after a puff of air (a voiceless stop). */
    VOICE_AFTER_PUFF,
    /** The voice started before the pop (prevoicing). */
    VOICE_BEFORE_POP,
    /** A pop or a hiss whose voicing fell between the bands. */
    VOICE_UNCLEAR,
    /** A hiss high enough for s. */
    HISS_HIGH,
    /** A hiss low enough for sh. */
    HISS_LOW,
    HISS_VOICED,
    HISS_VOICELESS,
    /** A hum before the vowel, as in m or n. */
    HUM,
    VOWEL_OTHER,
    VOWEL_UNCLEAR,
}

object AttemptFeedback {

    /** What to tell the user about [decision], measured as [m], for an exercise in [inventory]. */
    fun measured(inventory: SoundInventory, decision: Decision, m: AttemptMeasures): Measured {
        if (!decision.heard) return Measured.NOT_HEARD
        if (decision.matched) return Measured.MATCH
        val target = decision.targetConsonant?.let { inventory.consonant(it) }
        if (target != null && decision.consonantScored && decision.consonant != decision.targetConsonant) {
            return consonant(inventory, target, decision.consonant, m)
        }
        return if (decision.vowel == null) Measured.VOWEL_UNCLEAR else Measured.VOWEL_OTHER
    }

    private fun consonant(inventory: SoundInventory, target: Consonant, producedId: String?, m: AttemptMeasures): Measured {
        if (m.onset == Onset.NONE) return Measured.NO_ONSET
        if (m.onset == Onset.NASAL) return Measured.HUM
        // No clear consonant: the voicing fell between the bands.
        val produced = producedId?.let { inventory.consonant(it) } ?: return Measured.VOICE_UNCLEAR
        return when (produced.manner) {
            Manner.STOP -> when {
                !produced.voiced -> Measured.VOICE_AFTER_PUFF
                (m.votMs ?: 0.0) < 0 -> Measured.VOICE_BEFORE_POP
                else -> Measured.VOICE_WITH_POP
            }
            Manner.FRICATIVE -> when {
                produced.place != target.place && produced.place == Place.ALVEOLAR -> Measured.HISS_HIGH
                produced.place != target.place && produced.place == Place.POSTALVEOLAR -> Measured.HISS_LOW
                produced.voiced -> Measured.HISS_VOICED
                else -> Measured.HISS_VOICELESS
            }
            Manner.NASAL -> Measured.HUM
            Manner.OTHER -> Measured.VOICE_UNCLEAR
        }
    }
}
