package org.ouver.app.device

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.ouver.core.device.FailReason
import org.ouver.core.device.LinkState

/** Where "Add a device" stands. */
sealed interface AddState {
    data object Idle : AddState

    /** [searching] is false once the search window has ended. */
    data class Searching(val found: List<FoundDevice>, val searching: Boolean) : AddState

    data class Pairing(val device: FoundDevice, val step: PairStep) : AddState

    data class Problem(val reason: AddProblem) : AddState

    data object Done : AddState
}

enum class PairStep {
    /** Android's pairing dialog is up; the user types the code the display shows. */
    CODE,

    /** Bonded; connecting and reading the display's INFO. */
    CONNECTING,
}

enum class AddProblem { SEARCH_FAILED, PAIR_REFUSED, PAIR_TIMED_OUT, NOT_REACHED, NEEDS_UPDATE, NOT_OUVER }

/**
 * The "Add a device" steps: search for [searchMs], bond with the chosen device, then connect and
 * check it is an Ouver display. Android parts come in as functions, so the steps are unit tested.
 */
class AddDeviceFlow(
    private val scope: CoroutineScope,
    private val search: () -> kotlinx.coroutines.flow.Flow<FoundDevice>,
    private val bond: suspend (address: String) -> Bonder.Result,
    /** Saves and connects to the device; returns the state of that new connection. */
    private val pair: suspend (SavedDevice) -> StateFlow<LinkState>,
    private val searchMs: Long = 30_000,
    private val connectMs: Long = 20_000,
) {
    private val _state = MutableStateFlow<AddState>(AddState.Idle)
    val state: StateFlow<AddState> = _state.asStateFlow()
    private var job: Job? = null

    /** Starts (or restarts) the search. */
    fun start() {
        job?.cancel()
        _state.value = AddState.Searching(emptyList(), searching = true)
        job = scope.launch {
            try {
                withTimeoutOrNull(searchMs) {
                    search().collect { device ->
                        val now = _state.value as? AddState.Searching ?: return@collect
                        _state.value = now.copy(found = Signals.merge(now.found, device))
                    }
                }
                _state.value = (_state.value as? AddState.Searching)?.copy(searching = false) ?: _state.value
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Bluetooth off or the permission withdrawn mid-search; Kable reports both as exceptions.
                _state.value = AddState.Problem(AddProblem.SEARCH_FAILED)
            }
        }
    }

    /** Pairs with [device] and connects to it. The search stops first. */
    fun choose(device: FoundDevice) {
        job?.cancel()
        _state.value = AddState.Pairing(device, PairStep.CODE)
        job = scope.launch {
            when (bond(device.address)) {
                Bonder.Result.REFUSED -> return@launch fail(AddProblem.PAIR_REFUSED)
                Bonder.Result.TIMED_OUT -> return@launch fail(AddProblem.PAIR_TIMED_OUT)
                Bonder.Result.BONDED -> Unit
            }
            _state.value = AddState.Pairing(device, PairStep.CONNECTING)
            val linkState = pair(SavedDevice(device.address, device.name.orEmpty()))
            val end = withTimeoutOrNull(connectMs) {
                linkState.first { it is LinkState.Connected || it is LinkState.Failed }
            }
            _state.value = when (end) {
                is LinkState.Connected -> AddState.Done
                is LinkState.Failed -> AddState.Problem(if (end.reason == FailReason.NEEDS_UPDATE) AddProblem.NEEDS_UPDATE else AddProblem.NOT_OUVER)
                // Still trying: the display stays saved and keeps reconnecting in the background.
                else -> AddState.Problem(AddProblem.NOT_REACHED)
            }
        }
    }

    /** Stops whatever runs. A device that already paired stays saved. */
    fun cancel() {
        job?.cancel()
        job = null
        _state.value = AddState.Idle
    }

    private fun fail(problem: AddProblem) {
        _state.value = AddState.Problem(problem)
    }
}
