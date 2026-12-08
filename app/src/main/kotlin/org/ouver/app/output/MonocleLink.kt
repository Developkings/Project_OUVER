package org.ouver.app.output

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.ouver.core.output.CaptionOutput
import org.ouver.core.output.MonocleFormat
import org.ouver.core.output.Shown
import java.io.IOException

/** An open serial port. [write] throws [IOException] when the cable is gone. */
interface SerialPort : AutoCloseable {
    fun write(bytes: ByteArray)
}

enum class MonocleState {
    /** No monocle plugged in, or the user disconnected it. */
    NONE,

    /** Plugged in; Android has not yet let the app use it. */
    NEEDS_PERMISSION,

    /** Opening the port and waiting for the board to start. */
    CONNECTING,
    CONNECTED,
}

/**
 * The USB cable monocle as a caption output: the open port, its state, and the last thing written.
 * Plain Kotlin, so unplugging mid-send is tested without a device; [UsbMonocle] finds and opens the port.
 */
class MonocleLink : CaptionOutput {
    private val _state = MutableStateFlow(MonocleState.NONE)
    val state: StateFlow<MonocleState> = _state.asStateFlow()

    @Volatile
    private var port: SerialPort? = null
    private var lastSent: ByteArray? = null

    fun setState(state: MonocleState) {
        _state.value = state
    }

    @Synchronized
    fun attach(port: SerialPort) {
        this.port?.closeQuietly()
        this.port = port
        lastSent = null
        _state.value = MonocleState.CONNECTED
    }

    /** Closes the port. [state] is what follows: NONE when unplugged or disconnected. */
    @Synchronized
    fun detach(state: MonocleState = MonocleState.NONE) {
        port?.closeQuietly()
        port = null
        lastSent = null
        _state.value = state
    }

    override suspend fun show(shown: Shown) {
        write(MonocleFormat.forText(shown.line))
    }

    /** Writes [bytes] unless they are already on the screen. False when nothing is connected or the cable is gone. */
    @Synchronized
    fun write(bytes: ByteArray): Boolean {
        val open = port ?: return false
        if (lastSent?.contentEquals(bytes) == true) return true
        return try {
            open.write(bytes)
            lastSent = bytes
            true
        } catch (e: IOException) {
            // Unplugged mid-send: the port is dead. Tell the screen; the user plugs in again.
            detach()
            false
        }
    }

    private fun SerialPort.closeQuietly() {
        try {
            close()
        } catch (_: Exception) {
        }
    }
}
