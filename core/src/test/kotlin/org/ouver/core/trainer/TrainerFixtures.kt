package org.ouver.core.trainer

import org.ouver.core.audio.WavReader
import java.io.File

/**
 * The trainer's recorded takes. English: Windows speech voices, offline (tests/fixtures/audio/trainer;
 * recipe in tests/fixtures/README.md, "trainer"). European Portuguese: Piper with the pt_PT "tugão"
 * voice, a test-only tool (tests/fixtures/audio/trainer-pt; README section "trainer-pt").
 */
object TrainerFixtures {
    data class Take(val file: String, val voice: String, val role: String, val target: String, val text: String, val dir: File = DIR) {
        val samples: ShortArray by lazy { read(File(dir, file)) }
        val measures: AttemptMeasures by lazy { AttemptAnalyzer.analyze(samples) }
    }

    private val DIR = File("../tests/fixtures/audio/trainer")
    private val PT_DIR = File("../tests/fixtures/audio/trainer-pt")
    private val USER_DIR = File("../tests/fixtures/audio/trainer-user")

    val takes: List<Take> by lazy { manifest(DIR) }

    /** The Portuguese takes (one voice, "tugao"). */
    val ptTakes: List<Take> by lazy { manifest(PT_DIR) }

    /** The user's own takes on a real phone (M09e): ma na ba pa ta da, mala nada, 5 each. */
    val userTakes: List<Take> by lazy { manifest(USER_DIR) }

    private fun manifest(dir: File): List<Take> =
        File(dir, "manifest.tsv").readLines().drop(1).filter { it.isNotBlank() }.map { line ->
            val f = line.split('\t')
            Take(f[0], f[1], f[2], f[3], f[4], dir)
        }

    val VOICES = listOf("zira", "george", "hazel", "susan")

    fun of(voice: String, role: String): List<Take> = takes.filter { it.voice == voice && it.role == role }

    private fun read(file: File): ShortArray = file.inputStream().buffered().use { input ->
        val bytes = WavReader.readHeader(input)
        val data = input.readNBytes(bytes.toInt())
        ShortArray(data.size / 2) { i -> ((data[2 * i].toInt() and 0xFF) or (data[2 * i + 1].toInt() shl 8)).toShort() }
    }
}
