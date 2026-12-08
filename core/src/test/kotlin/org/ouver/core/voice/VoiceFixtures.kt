package org.ouver.core.voice

import java.io.File

/**
 * The speaker model's vectors of the voice fixture sentences, as heard on the test emulator
 * (tests/fixtures/voices/vectors.tsv; recipe in tests/fixtures/README.md, "voices").
 */
object VoiceFixtures {
    data class Row(val file: String, val voice: String, val role: String, val frames: Int, val vector: FloatArray)

    val rows: List<Row> by lazy {
        File("../tests/fixtures/voices/vectors.tsv").readLines().drop(1).filter { it.isNotBlank() }.map { line ->
            val f = line.split('\t')
            Row(f[0], f[1], f[2], f[3].toInt(), f[4].split(',').map { it.toFloat() }.toFloatArray())
        }
    }

    fun of(voice: String, role: String): List<Row> = rows.filter { it.voice == voice && it.role == role }

    /** A profile made from a voice's enrolment sentences, as the app would save it. */
    fun profile(id: Long, voice: String, isWearer: Boolean = false): VoiceProfile =
        VoiceProfile(id, voice, isWearer, of(voice, "enrol").map { it.vector })

    /** The four voices the model tells apart; Susan is close to Hazel and kept for that case. */
    val DISTINCT = listOf("zira", "george", "hazel", "deep")
}
