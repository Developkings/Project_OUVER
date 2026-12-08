package org.ouver.tools.analyze

import org.ouver.core.signal.SoundMatcher
import org.ouver.recording.PromptKind
import org.ouver.recording.SessionArchive
import org.ouver.recording.Take
import java.util.Locale

/**
 * The three measures of the recording test (docs/plan.md, M03):
 *  1. what the speech engine heard in each take;
 *  2. how often the takes of one word agree, as the share of recognised takes with the most common text;
 *  3. DTW match accuracy with leave-one-out: each take is matched against every other take of the same
 *     speaker, and counts as correct when the closest one is the same prompt.
 */
object Analysis {

    data class TakeResult(val take: Take, val matched: String?) {
        val correct: Boolean get() = matched == take.prompt
    }

    data class WordResult(val speaker: Int, val prompt: String, val kind: PromptKind, val takes: List<TakeResult>) {
        private val recognised = takes.mapNotNull { it.take.heard?.let(::normalise) }
        val recognisedCount: Int get() = recognised.size
        val agreeCount: Int get() = recognised.groupingBy { it }.eachCount().values.maxOrNull() ?: 0
        val heardAsPromptCount: Int get() = recognised.count { it == normalise(prompt) }
        val dtwCorrect: Int get() = takes.count { it.correct }
    }

    data class SpeakerResult(val speaker: Int, val words: List<WordResult>) {
        val takeCount get() = words.sumOf { it.takes.size }
        val recognisedCount get() = words.sumOf { it.recognisedCount }
        val agreeCount get() = words.sumOf { it.agreeCount }
        val heardAsPromptCount get() = words.sumOf { it.heardAsPromptCount }
        val dtwCorrect get() = words.sumOf { it.dtwCorrect }
    }

    fun run(archive: SessionArchive.Archive, matcher: SoundMatcher = SoundMatcher()): List<SpeakerResult> =
        archive.takes.groupBy { it.speaker }.toSortedMap().map { (speaker, takes) ->
            val features = takes.associate { it.key to matcher.features(archive.samples(it)) }
            val results = takes.map { take ->
                val others = takes.filter { it.key != take.key }
                    .map { SoundMatcher.Template(it.prompt, features.getValue(it.key)) }
                TakeResult(take, matcher.rank(features.getValue(take.key), others).firstOrNull()?.label)
            }
            val words = results.groupBy { it.take.prompt }.map { (prompt, list) ->
                WordResult(speaker, prompt, list.first().take.kind, list.sortedWith(compareBy({ it.take.session }, { it.take.take })))
            }.sortedBy { w -> takes.first { it.prompt == w.prompt }.index }
            SpeakerResult(speaker, words)
        }

    /** Lower case, single spaces: "Water " and "water" are the same text. */
    fun normalise(text: String) = text.lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

    fun toMarkdown(source: String, speakers: List<SpeakerResult>): String = buildString {
        val takes = speakers.sumOf { it.takeCount }
        appendLine("# Recording test report")
        appendLine()
        appendLine("Source: `${cell(source)}` · ${speakers.size} speakers · $takes takes. Written by `tools/analyze`.")
        appendLine()
        appendLine("- **Heard:** what the speech engine heard in each take; *pending* when it has not run on the take.")
        appendLine("- **Takes agree:** recognised takes with the most common text, out of all recognised takes of the word.")
        appendLine("- **DTW leave-one-out:** takes whose closest other take of the same speaker (MFCC + DTW) is the same prompt.")
        appendLine()
        appendLine("## Summary")
        appendLine()
        appendLine("| Speaker | Takes | Heard as the prompt | Takes agree | DTW leave-one-out |")
        appendLine("|---|---|---|---|---|")
        for (s in speakers) {
            appendLine(
                "| ${speakerName(s.speaker)} | ${s.takeCount} | ${share(s.heardAsPromptCount, s.recognisedCount)} | " +
                    "${share(s.agreeCount, s.recognisedCount)} | ${share(s.dtwCorrect, s.takeCount)} |",
            )
        }
        val all = speakers.flatMap { it.words }
        appendLine(
            "| All | $takes | ${share(all.sumOf { it.heardAsPromptCount }, all.sumOf { it.recognisedCount })} | " +
                "${share(all.sumOf { it.agreeCount }, all.sumOf { it.recognisedCount })} | ${share(all.sumOf { it.dtwCorrect }, takes)} |",
        )
        for (s in speakers) {
            appendLine()
            appendLine("## ${speakerName(s.speaker)}")
            appendLine()
            appendLine("| Prompt | Kind | Heard, take by take | Takes agree | DTW leave-one-out | DTW matched |")
            appendLine("|---|---|---|---|---|---|")
            for (w in s.words) {
                val heard = w.takes.joinToString(" · ") { t -> t.take.heard?.let { h -> normalise(h).ifEmpty { "(nothing)" } } ?: "*pending*" }
                val matched = w.takes.joinToString(" · ") { it.matched ?: "(none)" }
                appendLine(
                    "| ${cell(w.prompt)} | ${w.kind.tag} | ${cell(heard)} | ${share(w.agreeCount, w.recognisedCount)} | " +
                        "${share(w.dtwCorrect, w.takes.size)} | ${cell(matched)} |",
                )
            }
        }
    }

    private fun speakerName(n: Int) = String.format(Locale.ROOT, "Speaker %02d", n)

    private fun share(part: Int, whole: Int) =
        if (whole == 0) "–" else String.format(Locale.ROOT, "%d of %d (%d%%)", part, whole, Math.round(100.0 * part / whole))

    /** Pipes and line breaks would break a Markdown table row. */
    private fun cell(s: String) = s.replace("|", "\\|").replace(Regex("[\\r\\n]+"), " ")
}
