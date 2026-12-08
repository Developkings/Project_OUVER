package org.ouver.app.dictionary

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.ouver.core.speech.AudioSource

/**
 * Plays one take at a time (16 kHz mono), so the user can hear what was taught. Starting another take
 * stops the one playing. [playing] is the key of the take playing now, or null.
 */
class TakePlayer(private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) {
    private val _playing = MutableStateFlow<Any?>(null)
    val playing: StateFlow<Any?> = _playing.asStateFlow()

    private var job: Job? = null

    /** Plays [samples] under [key]; the same key while it plays stops it instead. */
    fun toggle(key: Any, samples: suspend () -> ShortArray?) {
        val same = _playing.value == key
        stop()
        if (same) return
        _playing.value = key
        job = scope.launch {
            var track: AudioTrack? = null
            try {
                val data = withContext(Dispatchers.IO) { samples() }
                if (data == null || data.isEmpty()) return@launch
                track = withContext(Dispatchers.IO) { build(data) }
                track.play()
                delay(data.size * 1_000L / AudioSource.SAMPLE_RATE_HZ + TAIL_MS)
            } catch (e: IllegalStateException) {
                // The audio system refused the track: nothing plays, and the button returns to Play.
            } catch (e: IllegalArgumentException) {
            } finally {
                track?.let { runCatching { it.stop() }; it.release() }
                if (_playing.value == key) _playing.value = null
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        _playing.value = null
    }

    private fun build(data: ShortArray): AudioTrack {
        val bytes = data.size * 2
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(AudioSource.SAMPLE_RATE_HZ).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(bytes)
            .build()
        track.write(data, 0, data.size)
        return track
    }

    companion object {
        /** A little longer than the sound, so its end is not cut off. */
        private const val TAIL_MS = 150L

        /** Keys for [toggle]: a word (its first take) and a take on the Teach page never share one. */
        fun wordKey(id: Long): Any = "word:$id"

        fun takeKey(key: Long): Any = "take:$key"
    }
}
