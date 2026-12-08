package org.ouver.core.trainer

/**
 * A reached unit (a syllable "syl:d+a" or a word "word:<id>").
 * @property discovered first reached while aiming at another sound.
 */
data class Reached(val firstAtMs: Long, val count: Int, val discovered: Boolean)

/**
 * The user's best take of one exercise (M09d): its recording sits in the [BestTakeStore], this is
 * how good it was and when it was made.
 *
 * @property tier from [BestTakes.tier]: a take is replaced only by one with a higher tier.
 */
data class BestTake(val tier: Int, val atMs: Long)

/**
 * Progress in one language: reached units, how often each unscored unit was practised (by the
 * same unit keys), the vowel calibration, the user's own s and sh, the best take of each exercise
 * (by exercise id) and the practice words the user chose, in the order chosen (M09d).
 */
data class LanguageProgress(
    val reached: Map<String, Reached> = emptyMap(),
    val practised: Map<String, Int> = emptyMap(),
    val calibration: VowelCalibration? = null,
    val sibilants: SibilantCalibration? = null,
    val best: Map<String, BestTake> = emptyMap(),
    val words: List<String> = emptyList(),
)

/** Which take of an exercise counts as better (M09d). Built on the existing decision only. */
object BestTakes {
    /** 2: every scored part matched; 1: the consonant or the vowel matched; 0: heard, nothing matched. Null: not heard. */
    fun tier(d: Decision): Int? = when {
        !d.heard -> null
        d.matched -> 2
        (d.consonantScored && d.consonant == d.targetConsonant) || (d.vowelScored && d.vowel == d.targetVowel) -> 1
        else -> 0
    }

    /** A take of [tier] replaces [current] only when it is strictly better, or when there is none. */
    fun replaces(tier: Int?, current: BestTake?): Boolean = tier != null && (current == null || tier > current.tier)
}

/** All trainer progress on this phone. Immutable: every change returns a new value. */
data class TrainerProgress(val languages: Map<TrainerLanguage, LanguageProgress> = emptyMap()) {
    fun of(language: TrainerLanguage): LanguageProgress = languages[language] ?: LanguageProgress()

    fun with(language: TrainerLanguage, progress: LanguageProgress): TrainerProgress =
        TrainerProgress(languages + (language to progress))
}

/** What happened to the map after one attempt. */
data class Credit(
    val progress: TrainerProgress,
    /** The unit credited, or null when nothing was. */
    val unit: String?,
    val discovery: Boolean,
    /** The exercise of the discovered sound, when the set has one. */
    val discoveredExercise: Exercise?,
)

enum class NextReason { DISCOVERY, REPEAT, NEXT, REVIEW }

data class NextExercise(val exercise: Exercise, val reason: NextReason)

enum class CellState { REACHED, DISCOVERED, PRACTISED, OPEN, LOCKED, NOT_SCORED }

data class MapCell(val unit: String, val exercise: Exercise?, val state: CellState)

/** One row of the map: a consonant (null for vowels alone), its syllables, then its words. */
data class MapRow(val consonant: String?, val syllables: List<MapCell>, val words: List<MapCell>)

data class SoundMap(val rows: List<MapRow>, val reached: Int, val total: Int)

/**
 * The reached-sound map and the choice of the next exercise. The map grows from syllables to
 * words: a word opens once a syllable with its consonant has been reached.
 */
object ReachedMap {

    /** Applies [decision], the result of practising [exercise], at time [nowMs]. */
    fun credit(progress: TrainerProgress, set: ExerciseSet, exercise: Exercise, decision: Decision, nowMs: Long): Credit {
        val lang = set.language
        val lp = progress.of(lang)
        if (!exercise.scored) {
            val key = exercise.unitKey
            val practised = lp.practised + (key to (lp.practised[key] ?: 0) + 1)
            return Credit(progress.with(lang, lp.copy(practised = practised)), null, false, null)
        }
        val unit: String?
        val discovery: Boolean
        when {
            decision.matched -> { unit = exercise.unitKey; discovery = false }
            // A different clear syllable is a discovery. Words are credited only when matched.
            decision.isDiscovery && exercise.kind == ExerciseKind.SYLLABLE && decision.vowel != null ->
                { unit = Exercise.syllableKey(decision.consonant, decision.vowel); discovery = true }
            else -> { unit = null; discovery = false }
        }
        if (unit == null) return Credit(progress, null, false, null)
        val old = lp.reached[unit]
        val reached = old?.copy(count = old.count + 1) ?: Reached(nowMs, 1, discovery)
        val updated = progress.with(lang, lp.copy(reached = lp.reached + (unit to reached)))
        val discovered = if (discovery) set.syllable(decision.consonant, decision.vowel!!) else null
        return Credit(updated, unit, discovery, discovered)
    }

    /**
     * The exercise to offer after [current]: a discovered sound first; the same exercise again if it
     * was missed; otherwise the first open exercise not reached yet, in file order; when all are
     * reached, the least practised one.
     */
    fun next(progress: TrainerProgress, set: ExerciseSet, current: Exercise?, credit: Credit?, matched: Boolean): NextExercise? {
        credit?.discoveredExercise?.let { return NextExercise(it, NextReason.DISCOVERY) }
        if (current != null && !matched && current.scored) return NextExercise(current, NextReason.REPEAT)
        val lp = progress.of(set.language)
        val open = set.exercises.firstOrNull { !isDone(lp, it) && isOpen(lp, it, set) && it != current }
        if (open != null) return NextExercise(open, NextReason.NEXT)
        val review = set.exercises.filter { isOpen(lp, it, set) }.minByOrNull { count(lp, it) } ?: return null
        return NextExercise(review, NextReason.REVIEW)
    }

    fun map(progress: TrainerProgress, set: ExerciseSet): SoundMap {
        val lp = progress.of(set.language)
        val consonants = (set.exercises.map { it.consonant } +
            lp.reached.keys.filter { it.startsWith("syl:") }.map { it.removePrefix("syl:").substringBefore('+').ifEmpty { null } }).distinct()
        val rows = consonants.map { c ->
            val syllables = set.exercises.filter { it.kind == ExerciseKind.SYLLABLE && it.consonant == c }
                .map { MapCell(it.unitKey, it, state(lp, it, set)) }
            // Discovered syllables the set does not hold still show on the map.
            val extra = lp.reached.keys.filter { k -> k.startsWith("syl:${c ?: ""}+") && syllables.none { it.unit == k } }
                .map { MapCell(it, null, if (lp.reached.getValue(it).discovered) CellState.DISCOVERED else CellState.REACHED) }
            val words = set.exercises.filter { it.kind == ExerciseKind.WORD && it.consonant == c }
                .map { MapCell(it.unitKey, it, state(lp, it, set)) }
            MapRow(c, syllables + extra, words)
        }.filter { it.syllables.isNotEmpty() || it.words.isNotEmpty() }
        val scored = set.exercises.filter { it.scored }
        return SoundMap(rows, scored.count { lp.reached.containsKey(it.unitKey) }, scored.size)
    }

    private fun state(lp: LanguageProgress, e: Exercise, set: ExerciseSet): CellState {
        if (!e.scored) return when {
            (lp.practised[e.unitKey] ?: 0) > 0 -> CellState.PRACTISED
            isOpen(lp, e, set) -> CellState.NOT_SCORED
            else -> CellState.LOCKED
        }
        lp.reached[e.unitKey]?.let { return if (it.discovered) CellState.DISCOVERED else CellState.REACHED }
        return if (isOpen(lp, e, set)) CellState.OPEN else CellState.LOCKED
    }

    private fun isDone(lp: LanguageProgress, e: Exercise): Boolean =
        if (e.scored) lp.reached.containsKey(e.unitKey) else (lp.practised[e.unitKey] ?: 0) > 0

    private fun count(lp: LanguageProgress, e: Exercise): Int =
        if (e.scored) lp.reached[e.unitKey]?.count ?: 0 else lp.practised[e.unitKey] ?: 0

    /**
     * Syllables are always open. A word opens once a syllable with its consonant is reached, or,
     * for a sound that is not scored, once one of its syllables has been practised. A word whose
     * consonant has no syllable in [set] (English ng) is always open, or it could never open.
     */
    fun isOpen(lp: LanguageProgress, e: Exercise, set: ExerciseSet? = null): Boolean {
        if (e.kind == ExerciseKind.SYLLABLE || e.consonant == null) return true
        if (set != null && set.exercises.none { it.kind == ExerciseKind.SYLLABLE && it.consonant == e.consonant }) return true
        val prefix = "syl:${e.consonant}+"
        return lp.reached.keys.any { it.startsWith(prefix) } ||
            (!e.scored && lp.practised.keys.any { it.startsWith(prefix) })
    }
}
