package org.ouver.app.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import org.ouver.core.speech.AudioSource
import java.io.IOException

/** The microphone could not be opened or stopped delivering audio. */
class MicrophoneUnavailableException(message: String) : IOException(message)

/**
 * The phone's microphone as an [AudioSource]. Reading blocks, so it runs on the IO dispatcher;
 * the recorder is released as soon as the collection ends.
 * The caller makes sure RECORD_AUDIO is granted before collecting.
 */
class MicrophoneAudioSource(private val frameSamples: Int = 1_600) : AudioSource {

    @SuppressLint("MissingPermission")
    override val frames: Flow<ShortArray> = flow {
        val rate = AudioSource.SAMPLE_RATE_HZ
        val channel = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBytes = AudioRecord.getMinBufferSize(rate, channel, encoding)
        if (minBytes <= 0) throw MicrophoneUnavailableException("16 kHz mono not supported")
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, channel, encoding,
            maxOf(minBytes, frameSamples * 2 * 4),
        )
        try {
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                throw MicrophoneUnavailableException("Recorder not initialised")
            }
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw MicrophoneUnavailableException("Recording did not start")
            }
            val buffer = ShortArray(frameSamples)
            while (currentCoroutineContext().isActive) {
                val n = recorder.read(buffer, 0, buffer.size)
                if (n < 0) throw MicrophoneUnavailableException("Read failed: $n")
                if (n > 0) emit(buffer.copyOf(n))
            }
        } finally {
            if (recorder.state == AudioRecord.STATE_INITIALIZED) runCatching { recorder.stop() }
            recorder.release()
        }
    }.flowOn(Dispatchers.IO)
}
