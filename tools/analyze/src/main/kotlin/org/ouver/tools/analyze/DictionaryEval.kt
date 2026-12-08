package org.ouver.tools.analyze

import org.ouver.core.audio.WavReader
import org.ouver.core.dictionary.DictionaryRules
import org.ouver.core.dictionary.DtwWordMatcher
import org.ouver.core.dictionary.TaughtWord
import org.ouver.core.dictionary.WordMatch
import java.io.File
import java.io.IOException
import java.util.zip.ZipException
import java.util.zip.ZipFile

const val DICTIONARY_USAGE = "Usage: dictionary <dictionary.zip> [--tune]"

/** The share of held-out takes matched to their word and of out-of-vocabulary takes rejected (M08 Done when 1). */
const val DICTIONARY_TARGET = 0.90

/**
 * The sound dictionary on its fixture (tests/fixtures/README.md, "dictionary.zip"). Each user's teach
 * takes are taught; every held-out take must match its own word and every out-of-vocabulary take must
 * be rejected. The shipped limits are measured on the "test" user; `--tune` also tries other limits on
 * the separate "tune" user, which is how the shipped ones were chosen.
 */
object DictionaryEval {

    data class Take(val user: String, val word: String, val role: String, val samples: ShortArray)

    data class Score(val held: Int, val heldRight: Int, val heldWrong: Int, val oov: Int, val oovRejected: Int) {
        val matchRate: Double get() = if (held == 0) 0.0 else heldRight.toDouble() / held
        val rejectRate: Double get() = if (oov == 0) 0.0 else oovRejected.toDouble() / oov
        val passes: Boolean get() = matchRate >= DICTIONARY_TARGET && rejectRate >= DICTIONARY_TARGET
    }

    /** Reads the manifest and every WAV it names. A missing file or row fails the whole read. */
    fun read(zip: File): List<Take> {
        try {
            ZipFile(zip).use { z ->
                val manifest = z.getEntry("manifest.tsv") ?: throw IOException("no manifest.tsv")
                val lines = z.getInputStream(manifest).bufferedReader().readLines().drop(1).filter { it.isNotBlank() }
                return lines.map { line ->
                    val f = line.split('\t')
                    if (f.size != 5 || f[2] !in setOf("teach", "held", "oov")) throw IOException("bad manifest row")
                    val entry = z.getEntry(f[4]) ?: throw IOException("missing ${f[4]}")
                    Take(f[0], f[1], f[2], z.getInputStream(entry).use { WavReader.readSamples(it) })
                }
            }
        } catch (e: ZipException) {
            throw IOException("not a zip", e)
        }
    }

    fun score(takes: List<Take>, user: String, alpha: Double = DictionaryRules.ALPHA, margin: Double = DictionaryRules.MARGIN): Score {
        val mine = takes.filter { it.user == user }
        val words = mine.filter { it.role == "teach" }.groupBy { it.word }.entries.mapIndexed { i, (word, ts) ->
            TaughtWord(i + 1L, word, ts.map { it.samples })
        }
        val matcher = DtwWordMatcher(alpha = alpha, margin = margin).also { it.load(words) }
        var right = 0
        var wrong = 0
        val held = mine.filter { it.role == "held" }
        for (t in held) {
            val m = matcher.match(t.samples)
            if (m is WordMatch.Sure) if (m.text == t.word) right++ else wrong++
        }
        val oov = mine.filter { it.role == "oov" }
        val rejected = oov.count { matcher.match(it.samples) !is WordMatch.Sure }
        return Score(held.size, right, wrong, oov.size, rejected)
    }

    fun line(s: Score): String =
        "held-out matched ${s.heldRight}/${s.held} (${pct(s.matchRate)}), wrong word ${s.heldWrong}; " +
            "out-of-vocabulary rejected ${s.oovRejected}/${s.oov} (${pct(s.rejectRate)})"

    private fun pct(x: Double) = "%.1f%%".format(java.util.Locale.ROOT, x * 100)
}

/** @return 0 when the test user meets both targets, 3 when not, 2 bad arguments, 1 unreadable fixture. */
fun dictionary(args: List<String>, log: (String) -> Unit = ::println): Int {
    val tune = "--tune" in args
    val files = args.filter { it != "--tune" }
    if (files.size != 1) {
        log(DICTIONARY_USAGE)
        return 2
    }
    val zip = File(files[0])
    val takes = try {
        DictionaryEval.read(zip)
    } catch (e: IOException) {
        log("Cannot read ${zip.path}: ${e.message}")
        return 1
    }
    if (tune) {
        log("Tuning on the \"tune\" user (alpha, margin: result):")
        for (alpha in listOf(1.0, 1.2, 1.4, 1.6, 1.8, 2.0, 2.4)) for (margin in listOf(0.75, 0.8, 0.85, 0.9, 0.95)) {
            log("  $alpha, $margin: ${DictionaryEval.line(DictionaryEval.score(takes, "tune", alpha, margin))}")
        }
    }
    val s = DictionaryEval.score(takes, "test")
    log("Test user, alpha ${DictionaryRules.ALPHA}, margin ${DictionaryRules.MARGIN}: ${DictionaryEval.line(s)}")
    log(if (s.passes) "PASS (target ${(DICTIONARY_TARGET * 100).toInt()}% each)" else "BELOW TARGET (${(DICTIONARY_TARGET * 100).toInt()}% each)")
    return if (s.passes) 0 else 3
}
