package org.ouver.core.trainer

/** When the voice should come on, relative to the consonant (M09d goal strip). Each has a string. */
enum class VoiceGoal {
    /** Before the pop: a Portuguese voiced stop. */
    BEFORE_POP,
    /** With the pop: an English voiced stop. */
    WITH_POP,
    /** Right after a short pop: a Portuguese voiceless stop. */
    AFTER_SHORT_POP,
    /** After a puff of air: an English voiceless stop. */
    AFTER_PUFF,
    /** After the hiss: a voiceless fricative. */
    AFTER_HISS,
    /** On during the hiss: a voiced fricative. */
    WITH_HISS,
    /** On from a hum: a nasal. */
    HUM,
    /** On: a vowel alone. */
    ON,
}

/** How much hiss should come before the vowel. Each has a string. */
enum class HissGoal { NONE, SHORT_POP, PUFF, LONG }

/**
 * What the trainer listens for in one exercise, drawn as the goal strip above the takes: the
 * timing of the voice, the hiss, and the vowel. Built from the sound's own scoring rules only.
 * Null for an exercise that is not scored, which has no goal to draw.
 */
data class Goal(val voice: VoiceGoal, val hiss: HissGoal, val vowel: String?) {
    /**
     * Where the zones sit, in steps of an aligned axis whose vowel starts at [vowelStart] and which
     * is [length] steps long. Ranges are clamped to the axis; an empty range draws nothing.
     */
    fun voiceZone(vowelStart: Int, length: Int): IntRange = clamp(
        when (voice) {
            VoiceGoal.BEFORE_POP, VoiceGoal.WITH_HISS, VoiceGoal.HUM -> vowelStart - CONSONANT_STEPS
            VoiceGoal.WITH_POP -> vowelStart - POP_STEPS
            VoiceGoal.AFTER_SHORT_POP, VoiceGoal.AFTER_PUFF, VoiceGoal.AFTER_HISS, VoiceGoal.ON -> vowelStart
        } until length - TAIL_STEPS,
        length,
    )

    fun hissZone(vowelStart: Int, length: Int): IntRange = clamp(
        when (hiss) {
            HissGoal.NONE -> IntRange.EMPTY
            HissGoal.SHORT_POP -> vowelStart - POP_STEPS until vowelStart - POP_STEPS + 2
            HissGoal.PUFF -> vowelStart - PUFF_STEPS until vowelStart
            HissGoal.LONG -> vowelStart - CONSONANT_STEPS until vowelStart
        },
        length,
    )

    private fun clamp(r: IntRange, length: Int): IntRange =
        if (r.isEmpty()) IntRange.EMPTY else r.first.coerceIn(0, length) until (r.last + 1).coerceIn(0, length)

    companion object {
        /** 120 ms of consonant before the vowel, 60 ms of puff, a pop 15 ms before it, 50 ms of tail. */
        private const val CONSONANT_STEPS = 24
        private const val PUFF_STEPS = 12
        private const val POP_STEPS = 3
        private const val TAIL_STEPS = 10

        fun of(exercise: Exercise, inventory: SoundInventory): Goal? {
            if (!exercise.scored) return null
            val vowel = exercise.vowel?.takeIf { inventory.vowel(it)?.calibrated == true }
            val c = exercise.consonant?.let { inventory.consonant(it) } ?: return Goal(VoiceGoal.ON, HissGoal.NONE, vowel)
            val pt = inventory.language == TrainerLanguage.PT
            return when (c.manner) {
                Manner.STOP -> when {
                    c.voiced && pt -> Goal(VoiceGoal.BEFORE_POP, HissGoal.SHORT_POP, vowel)
                    c.voiced -> Goal(VoiceGoal.WITH_POP, HissGoal.SHORT_POP, vowel)
                    pt -> Goal(VoiceGoal.AFTER_SHORT_POP, HissGoal.SHORT_POP, vowel)
                    else -> Goal(VoiceGoal.AFTER_PUFF, HissGoal.PUFF, vowel)
                }
                Manner.FRICATIVE -> Goal(if (c.voiced) VoiceGoal.WITH_HISS else VoiceGoal.AFTER_HISS, HissGoal.LONG, vowel)
                Manner.NASAL -> Goal(VoiceGoal.HUM, HissGoal.NONE, vowel)
                Manner.OTHER -> null
            }
        }
    }
}
