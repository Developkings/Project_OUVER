package org.ouver.tools.analyze

import org.ouver.recording.SessionArchive
import java.io.File
import java.io.IOException
import kotlin.system.exitProcess

const val USAGE = "Usage: analyze <export.zip>... [--out report.md]"

/**
 * Reads one or more export zips of the recording test and writes one report. Speakers with the same
 * number in different zips are kept apart by the zip they came from.
 *
 * @return the process exit code: 0 written, 2 bad arguments, 1 a zip could not be read.
 */
fun analyze(args: List<String>, log: (String) -> Unit = ::println): Int {
    val outIndex = args.indexOf("--out")
    if (outIndex >= 0 && outIndex == args.size - 1) {
        log(USAGE)
        return 2
    }
    val out = File(if (outIndex >= 0) args[outIndex + 1] else "report.md")
    val zips = args.filterIndexed { i, _ -> outIndex < 0 || (i != outIndex && i != outIndex + 1) }.map(::File)
    if (zips.isEmpty()) {
        log(USAGE)
        return 2
    }
    val report = StringBuilder()
    for (zip in zips) {
        if (!zip.isFile) {
            log("Not found: ${zip.path}")
            return 1
        }
        try {
            SessionArchive.read(zip).use { archive ->
                if (report.isNotEmpty()) report.append("\n---\n\n")
                report.append(Analysis.toMarkdown(zip.name, Analysis.run(archive)))
                log("Read ${archive.takes.size} takes from ${zip.path}")
            }
        } catch (e: IOException) {
            log("Cannot read ${zip.path}: ${e.message}")
            return 1
        }
    }
    // Written to a temporary file first, so a failed write never leaves half a report behind.
    val tmp = File(out.absoluteFile.parentFile, out.name + ".tmp")
    try {
        tmp.writeText(report.toString())
        if (!tmp.renameTo(out)) {
            out.delete()
            if (!tmp.renameTo(out)) throw IOException("cannot replace ${out.path}")
        }
    } catch (e: IOException) {
        tmp.delete()
        log("Cannot write ${out.path}: ${e.message}")
        return 1
    }
    log("Wrote ${out.path}")
    return 0
}

fun main(args: Array<String>) {
    // "dictionary" measures the sound dictionary (M08); anything else is the recording analysis (M03).
    val list = args.toList()
    exitProcess(if (list.firstOrNull() == "dictionary") dictionary(list.drop(1)) else analyze(list))
}
