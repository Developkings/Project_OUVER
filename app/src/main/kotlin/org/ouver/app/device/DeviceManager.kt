package org.ouver.app.device

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.ouver.core.audio.BoardAudioLink
import org.ouver.core.device.Backoff
import org.ouver.core.device.DeviceConnection
import org.ouver.core.device.LinkState
import org.ouver.core.device.PeripheralLink
import org.ouver.core.device.SendResult
import org.ouver.core.protocol.Audio
import org.ouver.core.protocol.Message
import org.ouver.core.protocol.MicMode
import org.ouver.core.protocol.Mode
import org.ouver.core.protocol.Page

/** The paired display, as remembered on this phone. [name] is what it advertised when it was paired. */
data class SavedDevice(val address: String, val name: String)

/**
 * The one Ouver display the app talks to: which one is paired, whether the user wants it connected,
 * and the live [DeviceConnection]. The paired device is kept in private app storage; nothing about it
 * leaves the phone. [linkFor] makes the link for an address, so tests can put a fake peripheral there.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DeviceManager(
    context: Context,
    private val linkFor: (address: String, scope: CoroutineScope) -> PeripheralLink,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val backoff: Backoff = Backoff(),
) : BoardAudioLink {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val lock = Mutex()

    private val _saved = MutableStateFlow(load())
    val saved: StateFlow<SavedDevice?> = _saved.asStateFlow()

    private val connection = MutableStateFlow<DeviceConnection?>(null)
    private var link: PeripheralLink? = null

    /** True while a connection is kept (connected or trying); the device service runs exactly then. */
    val active: StateFlow<Boolean> = connection.map { it != null }.stateIn(scope, SharingStarted.Eagerly, false)

    val state: StateFlow<LinkState> = connection
        .flatMapLatest { it?.state ?: flowOf(LinkState.Disconnected) }
        .stateIn(scope, SharingStarted.Eagerly, LinkState.Disconnected)

    /** Device events (speech, keys, refusals) of the current connection. */
    override val events: Flow<Message> = connection.flatMapLatest { it?.events ?: emptyFlow() }

    /**
     * AUDIO blocks of the current connection (M06). Shared eagerly, so a source that subscribes before
     * it asks for audio misses nothing; with no subscriber the blocks are dropped.
     */
    override val audio: SharedFlow<Audio> = connection
        .flatMapLatest { it?.audio ?: emptyFlow() }
        .shareIn(scope, SharingStarted.Eagerly)

    /** The microphone mode last asked for, applied to every new connection; null while off. */
    @Volatile
    private var mode: Mode? = null

    private val _shown = MutableStateFlow<Page?>(null)

    /** The last page sent to the display, for the preview on the Devices screen. Kept in memory only. */
    val shown: StateFlow<Page?> = _shown.asStateFlow()

    /** Whether the user left the display connected; read at launch to reconnect without asking. */
    val wantsConnection: Boolean get() = _saved.value != null && prefs.getBoolean(KEY_WANTED, true)

    /**
     * Remembers a newly paired display in place of any earlier one, and connects to it. Returns the
     * state of that new connection, never a stale one of the device it replaced.
     */
    suspend fun pair(device: SavedDevice): StateFlow<LinkState> = lock.withLock {
        stopLocked()
        prefs.edit().putString(KEY_ADDRESS, device.address).putString(KEY_NAME, device.name).putBoolean(KEY_WANTED, true).apply()
        _saved.value = device
        startLocked(device).state
    }

    /** Connects to the saved display, or tries again after a failure. False when none is saved. */
    suspend fun connect(): Boolean = lock.withLock {
        val device = _saved.value ?: return false
        prefs.edit().putBoolean(KEY_WANTED, true).apply()
        val current = connection.value
        if (current == null) startLocked(device) else current.start()
        true
    }

    /** Ends the link but keeps the display paired. */
    suspend fun disconnect() {
        lock.withLock {
            stopLocked()
            prefs.edit().putBoolean(KEY_WANTED, false).apply()
        }
    }

    /**
     * Forgets the display on this phone. Android's own bond stays until the user removes it in
     * Bluetooth settings: apps have no public way to remove a bond.
     */
    suspend fun forget() {
        lock.withLock {
            stopLocked()
            prefs.edit().clear().apply()
            _saved.value = null
        }
    }

    override suspend fun send(message: Message): SendResult {
        if (message is Mode) mode = message.takeIf { it.mic != MicMode.OFF }
        val result = connection.value?.send(message) ?: SendResult.NOT_CONNECTED
        if (message is Page && result == SendResult.SENT) _shown.value = message
        return result
    }

    private suspend fun startLocked(device: SavedDevice): DeviceConnection {
        val newLink = linkFor(device.address, scope)
        link = newLink
        return DeviceConnection(newLink, scope, backoff).also {
            // Not connected yet: the connection keeps the mode and sends it once connected, so captions
            // from the board's microphone go on after a disconnect, a reconnect or a new pairing.
            mode?.let { m -> it.send(m) }
            connection.value = it
            it.start()
        }
    }

    private suspend fun stopLocked() {
        connection.value?.stop()
        connection.value = null
        (link as? AutoCloseable)?.close()
        link = null
        _shown.value = null
    }

    private fun load(): SavedDevice? {
        val address = prefs.getString(KEY_ADDRESS, null) ?: return null
        return SavedDevice(address, prefs.getString(KEY_NAME, null).orEmpty())
    }

    private companion object {
        const val PREFS = "devices"
        const val KEY_ADDRESS = "address"
        const val KEY_NAME = "name"
        const val KEY_WANTED = "wanted"
    }
}
