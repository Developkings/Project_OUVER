package org.ouver.recording

import org.ouver.core.speech.Language
import java.io.IOException

/** A recording file or prompt list that cannot be used. The message says why, for the person running the tool. */
class RecordingFormatException(message: String) : IOException(message)

enum class PromptKind(val tag: String) {
    WORD("word"),
    SYLLABLE("syllable");

    companion object {
        fun fromTag(tag: String): PromptKind? = entries.firstOrNull { it.tag == tag }
    }
}

data class Prompt(val text: String, val kind: PromptKind)

/**
 * Prompt lists for the recording test, one per language: `tests/recording-prompts-<language tag>.txt`.
 * Each line is `word: water` or `syllable: ba`; blank lines and lines starting with `#` are ignored.
 */
object PromptList {
    const val MAX_LENGTH = 40

    fun fileName(language: Language) = "recording-prompts-${language.tag}.txt"

    fun parse(text: String): List<Prompt> {
        val prompts = mutableListOf<Prompt>()
        text.lines().forEachIndexed { i, raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
            val colon = line.indexOf(':')
            if (colon < 0) throw RecordingFormatException("Line ${i + 1}: expected 'word: …' or 'syllable: …'")
            val kind = PromptKind.fromTag(line.substring(0, colon).trim())
                ?: throw RecordingFormatException("Line ${i + 1}: unknown kind '${line.substring(0, colon).trim()}'")
            val prompt = line.substring(colon + 1).trim()
            if (prompt.isEmpty() || prompt.length > MAX_LENGTH || prompt.any { it.isISOControl() }) {
                throw RecordingFormatException("Line ${i + 1}: prompt must be 1 to $MAX_LENGTH plain characters")
            }
            if (prompts.any { it.text == prompt }) throw RecordingFormatException("Line ${i + 1}: '$prompt' is listed twice")
            prompts += Prompt(prompt, kind)
        }
        if (prompts.isEmpty()) throw RecordingFormatException("The prompt list is empty")
        return prompts
    }
}

/**
 * One kept take of one prompt.
 *
 * @property index the prompt's place in its list, from 1.
 * @property heard what the speech engine heard, or null while it has not run on this take yet.
 */
data class Take(
    val speaker: Int,
    val session: Int,
    val language: Language,
    val index: Int,
    val prompt: String,
    val kind: PromptKind,
    val take: Int,
    val durationMs: Long,
    val heard: String?,
) {
    init {
        require(speaker in 1..MAX_SPEAKER) { "speaker must be 1..$MAX_SPEAKER" }
        require(session in 1..MAX_SESSION) { "session must be 1..$MAX_SESSION" }
        require(index in 1..MAX_INDEX) { "index must be 1..$MAX_INDEX" }
        require(take in 1..MAX_TAKE) { "take must be 1..$MAX_TAKE" }
        require(durationMs >= 0) { "duration must not be negative" }
        require(prompt.isNotBlank() && prompt.length <= PromptList.MAX_LENGTH) { "bad prompt" }
    }

    /**
     * Path of the take's WAV inside a session folder or zip. Built only from numbers, so a damaged
     * manifest can never point outside the archive.
     */
    val file: String get() = String.format(java.util.Locale.ROOT, "takes/s%02d/session%d/%02d-%d.wav", speaker, session, index, take)

    /** Takes of the same speaker, session, prompt and take number are the same take. */
    val key: String get() = "$speaker/$session/$index/$take"

    companion object {
        const val MAX_SPEAKER = 99
        const val MAX_SESSION = 999
        const val MAX_INDEX = 999
        const val MAX_TAKE = 9
    }
}

/**
 * The list of takes in a recording session folder or export zip, as tab-separated text with an app ID
 * and schema version in the first line, checked before anything else is read.
 */
object Manifest {
    const val FILE = "manifest.tsv"
    const val APP_ID = "ouver-recording-session"
    const val VERSION = 1
    private val COLUMNS = listOf("speaker", "session", "language", "index", "prompt", "kind", "take", "duration_ms", "recognised", "heard")

    fun write(takes: List<Take>): String = buildString {
        append("# ").append(APP_ID).append('\t').append(VERSION).append('\n')
        append(COLUMNS.joinToString("\t")).append('\n')
        for (t in takes) {
            listOf(
                t.speaker, t.session, t.language.tag, t.index, clean(t.prompt), t.kind.tag, t.take, t.durationMs,
                if (t.heard == null) "no" else "yes", clean(t.heard ?: ""),
            ).joinTo(this, "\t")
            append('\n')
        }
    }

    fun parse(text: String): List<Take> {
        val lines = text.lines().let { if (it.lastOrNull() == "") it.dropLast(1) else it }
        val head = lines.firstOrNull()?.removePrefix("# ")?.split('\t')
            ?: throw RecordingFormatException("Empty manifest")
        if (head.size != 2 || head[0] != APP_ID) throw RecordingFormatException("Not an Ouver recording session")
        val version = head[1].toIntOrNull() ?: throw RecordingFormatException("No schema version")
        if (version > VERSION) throw RecordingFormatException("Made by a newer version (schema $version)")
        if (version < 1) throw RecordingFormatException("Unknown schema version $version")
        if (lines.getOrNull(1)?.split('\t') != COLUMNS) throw RecordingFormatException("Unexpected columns")
        val takes = lines.drop(2).mapIndexed { i, line -> parseLine(line, i + 3) }
        val seen = HashSet<String>()
        for (t in takes) if (!seen.add(t.key)) throw RecordingFormatException("Take ${t.file} is listed twice")
        return takes
    }

    private fun parseLine(line: String, lineNo: Int): Take {
        val f = line.split('\t')
        fun bad(what: String): Nothing = throw RecordingFormatException("Line $lineNo: $what")
        if (f.size != COLUMNS.size) bad("expected ${COLUMNS.size} columns, found ${f.size}")
        val recognised = when (f[8]) {
            "yes" -> true
            "no" -> false
            else -> bad("recognised must be yes or no")
        }
        return try {
            Take(
                speaker = f[0].toIntOrNull() ?: bad("bad speaker"),
                session = f[1].toIntOrNull() ?: bad("bad session"),
                language = Language.fromTag(f[2]) ?: bad("unknown language '${f[2]}'"),
                index = f[3].toIntOrNull() ?: bad("bad index"),
                prompt = f[4],
                kind = PromptKind.fromTag(f[5]) ?: bad("unknown kind '${f[5]}'"),
                take = f[6].toIntOrNull() ?: bad("bad take"),
                durationMs = f[7].toLongOrNull() ?: bad("bad duration"),
                heard = if (recognised) f[9] else null,
            )
        } catch (e: IllegalArgumentException) {
            bad(e.message ?: "bad value")
        }
    }

    /** Tabs and line breaks would split a field, so they become spaces. */
    private fun clean(s: String) = s.replace(Regex("[\\t\\r\\n]+"), " ").trim()
}
