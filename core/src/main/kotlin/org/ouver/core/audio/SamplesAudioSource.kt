package org.ouver.core.audio

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.ouver.core.speech.AudioSource

/** Audio already in memory as an [AudioSource], in frames of [frameSamples] samples, as fast as collected. */
class SamplesAudioSource(private val samples: ShortArray, private val frameSamples: Int = 1_600) : AudioSource {
    init {
        require(frameSamples > 0) { "frameSamples must be positive" }
    }

    override val frames: Flow<ShortArray> = flow {
        var start = 0
        while (start < samples.size) {
            val end = minOf(samples.size, start + frameSamples)
            emit(samples.copyOfRange(start, end))
            start = end
        }
    }
}
