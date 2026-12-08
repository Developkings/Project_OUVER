package org.ouver.core.trainer

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Text format of the trainer progress, one record per line, tab-separated, UTF-8:
 *
 * ```
 * app	org.ouver.app
 * kind	trainer-progress
 * schema	4
 * cal	en	i	300.0	2300.0
 * sib	en	5200.0	3100.0
 * reached	en	syl:d+a	1733400000000	3	0
 * practised	en	syl:th+a	2
 * best	en	da	2	1733400000000
 * word	en	paper
 * ```
 *
 * `best` names an exercise whose best take is kept in the [BestTakeStore]; `word` lines are the
 * chosen practice words in the order chosen. Schema 3 had neither and migrates as it is.
 *
 * Older drafts, never released, are migrated: schema 1 held only `reached <language> <unit>`
 * lines (each unit gets a count of 1, no date and no discovery mark); schema 2 had no `sib` line
 * (s and sh then use the fixed boundary until the user records them).
 */
object ProgressCodec {
    const val APP_ID = "org.ouver.app"
    const val KIND = "trainer-progress"
    const val SCHEMA = 4
    private val UNIT = Regex("(syl:[a-z]*\\+[a-z]+|word:[a-z0-9_]+)")
    private val ID = Regex("[a-z0-9_]+")

    sealed interface Decoded {
        data class Ok(val progress: TrainerProgress, val migratedFrom: Int?) : Decoded
        data class Damaged(val reason: String) : Decoded
        data class Newer(val schema: Int) : Decoded
    }

    fun encode(p: TrainerProgress): String = buildString {
        append("app\t$APP_ID\nkind\t$KIND\nschema\t$SCHEMA\n")
        for ((lang, lp) in p.languages.toSortedMap()) {
            lp.calibration?.points?.toSortedMap()?.forEach { (v, pt) -> append("cal\t${lang.code}\t$v\t${pt.f1}\t${pt.f2}\n") }
            lp.sibilants?.let { append("sib\t${lang.code}\t${it.sPeakHz}\t${it.shPeakHz}\n") }
            for ((unit, r) in lp.reached.toSortedMap()) {
                append("reached\t${lang.code}\t$unit\t${r.firstAtMs}\t${r.count}\t${if (r.discovered) 1 else 0}\n")
            }
            for ((unit, n) in lp.practised.toSortedMap()) append("practised\t${lang.code}\t$unit\t$n\n")
            for ((id, b) in lp.best.toSortedMap()) append("best\t${lang.code}\t$id\t${b.tier}\t${b.atMs}\n")
            for (id in lp.words) append("word\t${lang.code}\t$id\n")
        }
    }

    fun decode(text: String): Decoded {
        val lines = text.removePrefix("﻿").lines().map { it.trimEnd('\r') }.filter { it.isNotEmpty() }
        if (lines.size < 3) return Decoded.Damaged("too short")
        if (lines[0] != "app\t$APP_ID") return Decoded.Damaged("not this app's data")
        if (lines[1] != "kind\t$KIND") return Decoded.Damaged("not trainer progress")
        val schema = lines[2].split('\t').takeIf { it.size == 2 && it[0] == "schema" }?.get(1)?.toIntOrNull()
            ?: return Decoded.Damaged("no schema version")
        if (schema > SCHEMA) return Decoded.Newer(schema)
        if (schema < 1) return Decoded.Damaged("unknown schema $schema")
        val cal = HashMap<TrainerLanguage, MutableMap<String, VowelPoint>>()
        val reached = HashMap<TrainerLanguage, MutableMap<String, Reached>>()
        val practised = HashMap<TrainerLanguage, MutableMap<String, Int>>()
        val sib = HashMap<TrainerLanguage, SibilantCalibration>()
        val best = HashMap<TrainerLanguage, MutableMap<String, BestTake>>()
        val words = HashMap<TrainerLanguage, MutableList<String>>()
        for ((i, line) in lines.drop(3).withIndex()) {
            val f = line.split('\t')
            val n = i + 4
            val lang = f.getOrNull(1)?.let { TrainerLanguage.of(it) } ?: return Decoded.Damaged("line $n: bad language")
            when {
                schema == 1 && f[0] == "reached" && f.size == 3 && UNIT.matches(f[2]) ->
                    reached.getOrPut(lang) { HashMap() }[f[2]] = Reached(0, 1, false)
                schema >= 2 && f[0] == "reached" && f.size == 6 && UNIT.matches(f[2]) -> {
                    val at = f[3].toLongOrNull()
                    val count = f[4].toIntOrNull()
                    if (at == null || at < 0 || count == null || count < 1 || f[5] !in setOf("0", "1")) {
                        return Decoded.Damaged("line $n: bad reached record")
                    }
                    reached.getOrPut(lang) { HashMap() }[f[2]] = Reached(at, count, f[5] == "1")
                }
                schema >= 2 && f[0] == "practised" && f.size == 4 && UNIT.matches(f[2]) -> {
                    val count = f[3].toIntOrNull()?.takeIf { it >= 1 } ?: return Decoded.Damaged("line $n: bad practised count")
                    practised.getOrPut(lang) { HashMap() }[f[2]] = count
                }
                schema >= 2 && f[0] == "cal" && f.size == 5 && f[2] in SoundInventory.CALIBRATION_VOWELS -> {
                    val f1 = f[3].toDoubleOrNull()
                    val f2 = f[4].toDoubleOrNull()
                    if (f1 == null || f2 == null || !VowelPoint.isPlausible(f1, f2)) return Decoded.Damaged("line $n: bad vowel")
                    cal.getOrPut(lang) { HashMap() }[f[2]] = VowelPoint(f1, f2)
                }
                schema >= 3 && f[0] == "sib" && f.size == 4 -> {
                    val s = f[2].toDoubleOrNull()
                    val sh = f[3].toDoubleOrNull()
                    if (s == null || sh == null || !SibilantCalibration.isPlausible(s, sh)) return Decoded.Damaged("line $n: bad s and sh")
                    sib[lang] = SibilantCalibration(s, sh)
                }
                schema >= 4 && f[0] == "best" && f.size == 5 && ID.matches(f[2]) -> {
                    val tier = f[3].toIntOrNull()
                    val at = f[4].toLongOrNull()
                    if (tier == null || tier !in 0..2 || at == null || at < 0) return Decoded.Damaged("line $n: bad best take")
                    best.getOrPut(lang) { HashMap() }[f[2]] = BestTake(tier, at)
                }
                schema >= 4 && f[0] == "word" && f.size == 3 && ID.matches(f[2]) -> {
                    val list = words.getOrPut(lang) { ArrayList() }
                    if (f[2] in list) return Decoded.Damaged("line $n: word chosen twice")
                    list += f[2]
                }
                else -> return Decoded.Damaged("line $n: unknown record")
            }
        }
        for ((lang, points) in cal) {
            if (points.keys != SoundInventory.CALIBRATION_VOWELS.toSet()) return Decoded.Damaged("calibration of ${lang.code} incomplete")
        }
        val langs = (cal.keys + reached.keys + practised.keys + sib.keys + best.keys + words.keys)
        val progress = TrainerProgress(langs.associateWith { l ->
            LanguageProgress(
                reached[l].orEmpty(), practised[l].orEmpty(),
                cal[l]?.let { VowelCalibration(l, it) },
                sib[l],
                best[l].orEmpty(),
                words[l].orEmpty(),
            )
        })
        return Decoded.Ok(progress, if (schema < SCHEMA) schema else null)
    }
}

/**
 * Keeps the trainer progress in one file. A save writes a temporary file, syncs it to the disk and
 * renames it over the old one, so a refused or cut-off write leaves the previous progress whole.
 * Damaged data, or data from a newer version, is moved aside (never deleted) and the trainer starts
 * empty with a message; older data is migrated and saved in the current schema. The best takes in
 * [best] belong to the progress: they are deleted when it is set aside, and on every load only the
 * takes it records are kept.
 */
class ProgressStore(
    private val dir: File,
    /** Writes the bytes to the file and syncs them; replaceable in tests to plant a failing disk. */
    private val writer: (File, ByteArray) -> Unit = ::writeAndSync,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    val file: File get() = File(dir, FILE_NAME)
    val best = BestTakeStore(File(dir, BEST_DIR), writer)
    private val temp: File get() = File(dir, "$FILE_NAME.tmp")

    sealed interface Loaded {
        val progress: TrainerProgress

        data class Fresh(override val progress: TrainerProgress) : Loaded
        data class Migrated(override val progress: TrainerProgress, val from: Int, val saved: Boolean) : Loaded
        /** The file could not be used; it was kept at [setAside] (null if even that failed). */
        data class SetAside(override val progress: TrainerProgress, val reason: String, val setAside: File?, val newer: Boolean) : Loaded
    }

    sealed interface Saved {
        data object Ok : Saved
        data class Failed(val reason: String) : Saved
    }

    fun load(): Loaded {
        val loaded = loadFile()
        if (loaded is Loaded.SetAside) {
            best.deleteAll()
            return loaded
        }
        val kept = best.reconcile(loaded.progress)
        if (kept == loaded.progress) return loaded
        // A take whose recording is gone is dropped from the progress, which is saved without it.
        val saved = save(kept) == Saved.Ok
        return when (loaded) {
            is Loaded.Migrated -> loaded.copy(progress = kept, saved = saved && loaded.saved)
            else -> Loaded.Fresh(kept)
        }
    }

    private fun loadFile(): Loaded {
        // A temporary file left by a write cut off mid-way is never trusted.
        if (temp.exists()) temp.delete()
        val f = file
        if (!f.exists()) return Loaded.Fresh(TrainerProgress())
        val text = try {
            f.readText(Charsets.UTF_8)
        } catch (e: IOException) {
            return setAside("unreadable: ${e.message}", newer = false)
        }
        return when (val d = ProgressCodec.decode(text)) {
            is ProgressCodec.Decoded.Ok -> if (d.migratedFrom != null) {
                Loaded.Migrated(d.progress, d.migratedFrom, save(d.progress) == Saved.Ok)
            } else {
                Loaded.Fresh(d.progress)
            }
            is ProgressCodec.Decoded.Damaged -> setAside(d.reason, newer = false)
            is ProgressCodec.Decoded.Newer -> setAside("made by a newer version (schema ${d.schema})", newer = true)
        }
    }

    fun save(progress: TrainerProgress): Saved {
        val bytes = ProgressCodec.encode(progress).toByteArray(Charsets.UTF_8)
        return try {
            dir.mkdirs()
            writer(temp, bytes)
            try {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (e: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            Saved.Ok
        } catch (e: Exception) {
            temp.delete()
            Saved.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun setAside(reason: String, newer: Boolean): Loaded.SetAside {
        val target = File(dir, "$FILE_NAME.set-aside-${clock()}")
        val moved = file.renameTo(target)
        return Loaded.SetAside(TrainerProgress(), reason, if (moved) target else null, newer)
    }

    companion object {
        const val FILE_NAME = "trainer-progress.txt"
        /** Folder of the best takes, next to the progress file. */
        const val BEST_DIR = "best"

        fun writeAndSync(file: File, bytes: ByteArray) {
            FileOutputStream(file).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
        }
    }
}
