package org.ouver.core.audio

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import org.ouver.core.speech.AudioSource
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream

class WavFormatException(message: String) : IOException(message)

/**
 * Reads PCM WAV files in the speech format: 16 kHz, mono, 16-bit. Anything else is refused,
 * because the engine would mishear it without saying so.
 */
object WavReader {

    /**
     * Reads the header of [input] and leaves the stream at the first sample.
     * @return the number of bytes of sample data.
     */
    fun readHeader(input: InputStream): Long {
        val data = DataInputStream(input)
        if (tag(data) != "RIFF") throw WavFormatException("Not a RIFF file")
        le32(data)
        if (tag(data) != "WAVE") throw WavFormatException("Not a WAVE file")
        var formatOk = false
        while (true) {
            val id = try {
                tag(data)
            } catch (e: EOFException) {
                throw WavFormatException("No data chunk")
            }
            val size = le32(data)
            when (id) {
                "fmt " -> {
                    if (size < 16) throw WavFormatException("Format chunk too short")
                    val format = le16(data)
                    val channels = le16(data)
                    val rate = le32(data)
                    le32(data) // byte rate
                    le16(data) // block align
                    val bits = le16(data)
                    skipFully(data, size - 16 + (size and 1))
                    if (format != 1) throw WavFormatException("Not PCM")
                    if (channels != 1) throw WavFormatException("Not mono")
                    if (rate != AudioSource.SAMPLE_RATE_HZ.toLong()) throw WavFormatException("Not 16 kHz")
                    if (bits != 16) throw WavFormatException("Not 16-bit")
                    formatOk = true
                }
                "data" -> {
                    if (!formatOk) throw WavFormatException("Data before format")
                    return size
                }
                else -> skipFully(data, size + (size and 1))
            }
        }
    }

    /**
     * Reads a whole speech-format WAV from [input]. At most [maxSamples] samples are accepted, so a damaged
     * size field cannot make the reader ask for gigabytes.
     */
    fun readSamples(input: InputStream, maxSamples: Int = 60 * AudioSource.SAMPLE_RATE_HZ): ShortArray {
        val size = readHeader(input)
        if (size / 2 > maxSamples) throw WavFormatException("Too long")
        val bytes = ByteArray((size - (size and 1)).toInt())
        DataInputStream(input).readFully(bytes)
        return ShortArray(bytes.size / 2) { i ->
            ((bytes[2 * i].toInt() and 0xFF) or (bytes[2 * i + 1].toInt() shl 8)).toShort()
        }
    }

    private fun tag(d: DataInputStream): String {
        val b = ByteArray(4)
        d.readFully(b)
        return String(b, Charsets.US_ASCII)
    }

    private fun le16(d: DataInputStream): Int {
        val a = d.readUnsignedByte()
        val b = d.readUnsignedByte()
        return a or (b shl 8)
    }

    private fun le32(d: DataInputStream): Long {
        val lo = le16(d).toLong()
        val hi = le16(d).toLong()
        return lo or (hi shl 16)
    }

    private fun skipFully(d: DataInputStream, count: Long) {
        var left = count
        while (left > 0) {
            val n = d.skip(left)
            if (n <= 0) {
                d.readByte() // throws EOFException at the end
                left--
            } else {
                left -= n
            }
        }
    }
}

/** Writes PCM WAV files in the speech format: 16 kHz, mono, 16-bit. */
object WavWriter {
    fun write(output: java.io.OutputStream, samples: ShortArray) {
        val dataBytes = samples.size * 2
        val buf = java.nio.ByteBuffer.allocate(44 + dataBytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(36 + dataBytes)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII)).putInt(16)
        buf.putShort(1).putShort(1).putInt(AudioSource.SAMPLE_RATE_HZ).putInt(AudioSource.SAMPLE_RATE_HZ * 2)
        buf.putShort(2).putShort(16)
        buf.put("data".toByteArray(Charsets.US_ASCII)).putInt(dataBytes)
        for (s in samples) buf.putShort(s)
        output.write(buf.array())
    }

    fun toBytes(samples: ShortArray): ByteArray =
        java.io.ByteArrayOutputStream(44 + samples.size * 2).also { write(it, samples) }.toByteArray()
}

/**
 * Plays a WAV file as an [AudioSource], in frames of [frameSamples] samples.
 * [open] is called for each collection, so the source can be collected more than once.
 * With [loop] the file repeats until the collection is cancelled. With [paced] frames come at the
 * speed of real speech, as from a microphone; otherwise as fast as they can be read.
 */
class WavAudioSource(
    private val frameSamples: Int = 1_600,
    private val loop: Boolean = false,
    private val paced: Boolean = false,
    private val open: () -> InputStream,
) : AudioSource {

    init {
        require(frameSamples > 0) { "frameSamples must be positive" }
    }

    override val frames: Flow<ShortArray> = flow {
        do {
            BufferedInputStream(open()).use { input ->
                var left = WavReader.readHeader(input)
                val bytes = ByteArray(frameSamples * 2)
                while (left >= 2) {
                    val want = minOf(bytes.size.toLong(), left - (left and 1)).toInt()
                    val got = readUpTo(input, bytes, want)
                    if (got < 2) break
                    val samples = got / 2
                    val frame = ShortArray(samples) { i ->
                        ((bytes[2 * i].toInt() and 0xFF) or (bytes[2 * i + 1].toInt() shl 8)).toShort()
                    }
                    if (paced) delay(samples * 1000L / AudioSource.SAMPLE_RATE_HZ)
                    emit(frame)
                    left -= got
                }
            }
        } while (loop)
    }.flowOn(Dispatchers.IO)

    private fun readUpTo(input: InputStream, buf: ByteArray, want: Int): Int {
        var total = 0
        while (total < want) {
            val n = input.read(buf, total, want - total)
            if (n < 0) break
            total += n
        }
        return total
    }
}
