package org.ouver.core.trainer

enum class ExerciseKind(val code: String) { SYLLABLE("syllable"), WORD("word") }

/**
 * One exercise of a language's exercise file.
 *
 * @property consonant target consonant id, or null for a vowel on its own.
 * @property vowel target vowel id; required for a syllable, optional for a word.
 * @property scored false for sounds whose contrasts are not measurable: shown with a drawing only.
 * @property drawing id of the mouth drawing (vector resource), checked by M09b's script.
 * @property stringKey key of the text to show, in the app's strings (a `trainer_` key).
 */
data class Exercise(
    val id: String,
    val kind: ExerciseKind,
    val consonant: String?,
    val vowel: String?,
    val scored: Boolean,
    val drawing: String,
    val stringKey: String,
) {
    /** The map key of the syllable this exercise practises, or of the word itself. */
    val unitKey: String get() = if (kind == ExerciseKind.SYLLABLE) syllableKey(consonant, vowel!!) else "word:$id"

    companion object {
        fun syllableKey(consonant: String?, vowel: String): String = "syl:${consonant ?: ""}+$vowel"
    }
}

/** The exercises of one language in practice order: syllables first, then words. */
class ExerciseSet(val language: TrainerLanguage, val exercises: List<Exercise>) {
    private val byId = exercises.associateBy { it.id }
    fun byId(id: String): Exercise? = byId[id]

    /** The syllable exercise for this consonant and vowel, if the set has one. */
    fun syllable(consonant: String?, vowel: String): Exercise? =
        exercises.firstOrNull { it.kind == ExerciseKind.SYLLABLE && it.consonant == consonant && it.vowel == vowel }
}

/**
 * Reads an exercise file. One file per language, UTF-8, tab-separated:
 *
 * ```
 * # comment lines start with '#'
 * format	1
 * language	en
 * id	kind	consonant	vowel	scored	drawing	string
 * ba	syllable	b	a	yes	mouth_b	trainer_ex_ba
 * bee	word	b	-	yes	mouth_b	trainer_ex_bee
 * ```
 *
 * `-` means "none". The file is refused as a whole on any error, with every error listed by line,
 * so a broken file never gives a half set.
 */
object ExerciseLoader {
    const val FORMAT = 1
    private val HEADER = listOf("id", "kind", "consonant", "vowel", "scored", "drawing", "string")
    private val NAME = Regex("[a-z0-9_]+")

    sealed interface Result {
        data class Ok(val set: ExerciseSet) : Result
        data class Failed(val errors: List<String>) : Result
    }

    fun load(text: String, expected: TrainerLanguage): Result {
        val errors = ArrayList<String>()
        val rows = text.removePrefix("﻿").lines().withIndex()
            .map { (i, l) -> i + 1 to l.trimEnd('\r') }
            .filter { (_, l) -> l.isNotBlank() && !l.startsWith("#") }
        if (rows.size < 3) return Result.Failed(listOf("File is too short: needs format, language and header lines"))
        val (fl, format) = rows[0]
        if (format != "format\t$FORMAT") return Result.Failed(listOf("Line $fl: expected 'format\t$FORMAT'"))
        val (ll, langLine) = rows[1]
        val lang = langLine.split('\t').takeIf { it.size == 2 && it[0] == "language" }?.let { TrainerLanguage.of(it[1]) }
        if (lang == null) return Result.Failed(listOf("Line $ll: expected 'language\t<en|pt>'"))
        if (lang != expected) return Result.Failed(listOf("Line $ll: file is for '${lang.code}', expected '${expected.code}'"))
        val (hl, header) = rows[2]
        if (header.split('\t') != HEADER) return Result.Failed(listOf("Line $hl: header must be ${HEADER.joinToString("\\t")}"))

        val inventory = SoundInventory.of(lang)
        val seen = HashSet<String>()
        val list = ArrayList<Exercise>()
        var wordsStarted = false
        for ((n, line) in rows.drop(3)) {
            val f = line.split('\t')
            if (f.size != HEADER.size) { errors += "Line $n: ${f.size} columns, expected ${HEADER.size}"; continue }
            val (id, kindCode, cons, vow, scoredText, drawing, key) = Seven(f)
            val kind = ExerciseKind.entries.firstOrNull { it.code == kindCode }
            val consonant = cons.takeUnless { it == "-" }
            val vowel = vow.takeUnless { it == "-" }
            val before = errors.size
            if (!NAME.matches(id)) errors += "Line $n: bad id '$id'"
            if (!seen.add(id)) errors += "Line $n: id '$id' used twice"
            if (kind == null) errors += "Line $n: kind must be syllable or word"
            if (kind == ExerciseKind.WORD) wordsStarted = true
            if (kind == ExerciseKind.SYLLABLE && wordsStarted) errors += "Line $n: syllables come before words"
            val c = consonant?.let { inventory.consonant(it) }
            if (consonant != null && c == null) errors += "Line $n: unknown consonant '$consonant'"
            if (vowel != null && inventory.vowel(vowel) == null) errors += "Line $n: unknown vowel '$vowel'"
            if (kind == ExerciseKind.SYLLABLE && vowel == null) errors += "Line $n: a syllable needs a vowel"
            if (consonant == null && vowel == null) errors += "Line $n: names no target sound"
            val scored = when (scoredText) { "yes" -> true; "no" -> false; else -> { errors += "Line $n: scored must be yes or no"; false } }
            // Guardrail: only measurable contrasts are scored.
            val scorable = if (c != null) c.scored else vowel?.let { inventory.vowel(it)?.calibrated } == true
            if (scored && !scorable) errors += "Line $n: '${consonant ?: vowel}' is not measurable, so it cannot be scored"
            if (!NAME.matches(drawing)) errors += "Line $n: bad drawing id '$drawing'"
            if (!key.startsWith("trainer_") || !NAME.matches(key)) errors += "Line $n: string key must be a trainer_ key"
            if (errors.size == before) list += Exercise(id, kind!!, consonant, vowel, scored, drawing, key)
        }
        if (list.isEmpty() && errors.isEmpty()) errors += "No exercises"
        return if (errors.isEmpty()) Result.Ok(ExerciseSet(lang, list)) else Result.Failed(errors)
    }

    private class Seven(private val f: List<String>) {
        operator fun component1() = f[0]
        operator fun component2() = f[1]
        operator fun component3() = f[2]
        operator fun component4() = f[3]
        operator fun component5() = f[4]
        operator fun component6() = f[5]
        operator fun component7() = f[6]
    }
}
