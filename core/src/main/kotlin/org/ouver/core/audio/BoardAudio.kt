package org.ouver.core.audio

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.ouver.core.device.SendResult
import org.ouver.core.protocol.Audio
import org.ouver.core.protocol.Message
import org.ouver.core.protocol.MessageType
import org.ouver.core.protocol.MicMode
import org.ouver.core.protocol.Mode
import org.ouver.core.protocol.RefuseReason
import org.ouver.core.protocol.Refused
import org.ouver.core.speech.AudioSource
import java.io.IOException

/** What [BoardAudioSource] needs of a device link: its AUDIO blocks, its events, and sending MODE. */
interface BoardAudioLink {
    /** AUDIO blocks as they arrive. A hot flow: blocks sent while nobody collects are gone. */
    val audio: SharedFlow<Audio>

    /** SPEECH, KEY and REFUSED messages of the device. */
    val events: Flow<Message>

    suspend fun send(message: Message): SendResult
}

/** The board refused to stream (no microphone, or a link too small for audio: docs/protocol.md 5.3). */
class BoardMicrophoneException(message: String) : IOException(message)

/**
 * Turns AUDIO blocks into continuous samples (docs/protocol.md 6.3). The sequence number shows lost
 * blocks: a short gap of up to [maxFillBlocks] blocks is filled with a fade to silence of the lost
 * length, so the recogniser's timing stays right and no click is heard; a longer gap (a reconnect,
 * a long loss) starts afresh with no filler. A block older than the last one, or a repeat, is dropped.
 */
class AudioFrameJoiner(private val maxFillBlocks: Int = 10) {
    private var expected = -1
    private var lastLength = 0
    private var lastSample = 0

    /** Blocks the sequence numbers show as lost, and blocks dropped as late or repeated. */
    var lost = 0
        private set
    var late = 0
        private set

    /** The samples [audio] adds to the stream, the filler for a gap first. */
    fun accept(audio: Audio): List<ShortArray> {
        val out = ArrayList<ShortArray>(2)
        if (expected >= 0) {
            val gap = (audio.sequence - expected) and SEQUENCE_MASK
            if (gap >= HALF_RANGE) {
                late++
                return emptyList()
            }
            lost += gap
            if (gap in 1..maxFillBlocks) out += fadeOut(gap * lastLength)
        }
        val samples = ImaAdpcm.decode(audio)
        expected = (audio.sequence + 1) and SEQUENCE_MASK
        lastLength = samples.size
        lastSample = samples.last().toInt()
        out += samples
        return out
    }

    private fun fadeOut(length: Int): ShortArray {
        val fill = ShortArray(length)
        val ramp = minOf(length, FADE_SAMPLES)
        for (i in 0 until ramp) fill[i] = (lastSample * (ramp - i) / (ramp + 1)).toShort()
        return fill
    }

    private companion object {
        const val SEQUENCE_MASK = 0xFFFF
        const val HALF_RANGE = 0x8000
        const val FADE_SAMPLES = 32
    }
}

/**
 * The Ouver display's microphone as an [AudioSource] (M06). Collecting it sends MODE stream; the board
 * then sends AUDIO only while it hears speech, with its own pre-roll, so this source needs no loudness
 * gate of the app's. When no block has come for [idleMs] after a burst, [tailMs] of silence follows,
 * so the recogniser hears the pause and finishes the sentence (as the app's gate does with its
 * hangover). Ending the collection sends MODE off, so the board stops sending audio.
 *
 * Fails with [BoardMicrophoneException] when the board refuses to stream.
 */
class BoardAudioSource(
    private val link: BoardAudioLink,
    private val idleMs: Long = 300,
    private val tailMs: Long = 800,
    private val keepDisplayOn: Boolean = false,
) : AudioSource {

    override val frames: Flow<ShortArray> = channelFlow {
        val joiner = AudioFrameJoiner()
        val blocks = Channel<Audio>(capacity = BUFFERED_BLOCKS, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        // Subscribed before MODE goes out, so the first block of the pre-roll is not missed.
        val audioJob = launch(start = CoroutineStart.UNDISPATCHED) { link.audio.collect { blocks.trySend(it) } }
        val refusedJob = launch(start = CoroutineStart.UNDISPATCHED) {
            link.events.collect {
                if (it is Refused && it.refusedType == MessageType.MODE && it.reason == RefuseReason.NOT_SUPPORTED) {
                    blocks.close(BoardMicrophoneException("the board refused to stream"))
                }
            }
        }
        try {
            link.send(Mode(MicMode.STREAM, keepDisplayOn))
            val tail = ShortArray((tailMs * AudioSource.SAMPLE_RATE_HZ / 1000).toInt())
            var inBurst = false
            while (true) {
                val block = try {
                    if (inBurst) withTimeoutOrNull(idleMs) { blocks.receive() } else blocks.receive()
                } catch (_: ClosedReceiveChannelException) {
                    break
                }
                if (block == null) {
                    inBurst = false
                    if (tail.isNotEmpty()) send(tail.copyOf())
                    continue
                }
                inBurst = true
                joiner.accept(block).forEach { send(it) }
            }
        } finally {
            audioJob.cancel()
            refusedJob.cancel()
            withContext(NonCancellable) { link.send(Mode(MicMode.OFF, keepDisplayOn)) }
        }
    }

    private companion object {
        /** About 5 s of 20 ms blocks: enough to ride out a slow recogniser without losing audio. */
        const val BUFFERED_BLOCKS = 256
    }
}
