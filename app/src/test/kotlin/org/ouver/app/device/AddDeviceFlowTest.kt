package org.ouver.app.device

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.ouver.core.device.FailReason
import org.ouver.core.device.LinkState
import org.ouver.core.protocol.DeviceInfo
import org.ouver.core.protocol.DeviceKind

class AddDeviceFlowTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val device = FoundDevice("AA:BB:CC:DD:EE:01", "Ouver", -50)
    private val info = DeviceInfo(DeviceKind.DISPLAY, Triple(1, 0, 0), 21, 4, 128, 64, DeviceInfo.FEATURE_DISPLAY)
    private val paired = mutableListOf<SavedDevice>()

    @After
    fun tearDown() = scope.cancel()

    private fun flowWith(
        search: () -> Flow<FoundDevice> = { emptyFlow() },
        bond: Bonder.Result = Bonder.Result.BONDED,
        link: LinkState = LinkState.Connected(info, 80),
    ) = AddDeviceFlow(
        scope,
        search = search,
        bond = { bond },
        pair = { paired += it; MutableStateFlow(link) },
        searchMs = 300,
        connectMs = 300,
    )

    private fun test(block: suspend () -> Unit) = runBlocking { withTimeout(5_000) { block() } }

    @Test
    fun searchCollectsDevicesThenEndsAfterItsWindow() = test {
        val add = flowWith(search = { flow { emit(device); emit(device.copy(rssi = -55)); awaitCancellation() } })
        add.start()
        val done = add.state.first { it is AddState.Searching && !it.searching } as AddState.Searching
        assertEquals(listOf(device.copy(rssi = -55)), done.found)
    }

    @Test
    fun choosingPairsSavesAndEndsDoneOnceConnected() = test {
        val add = flowWith()
        add.choose(device)
        assertEquals(AddState.Done, add.state.first { it == AddState.Done })
        assertEquals(listOf(SavedDevice(device.address, "Ouver")), paired)
    }

    @Test
    fun aRefusedOrLatePairingSavesNothing() = test {
        for ((result, problem) in listOf(Bonder.Result.REFUSED to AddProblem.PAIR_REFUSED, Bonder.Result.TIMED_OUT to AddProblem.PAIR_TIMED_OUT)) {
            val add = flowWith(bond = result)
            add.choose(device)
            assertEquals(AddState.Problem(problem), add.state.first { it is AddState.Problem })
        }
        assertTrue(paired.isEmpty())
    }

    @Test
    fun aDisplayOfAnotherVersionOrNoDisplayIsReported() = test {
        val wrong = flowWith(link = LinkState.Failed(FailReason.NEEDS_UPDATE))
        wrong.choose(device)
        assertEquals(AddState.Problem(AddProblem.NEEDS_UPDATE), wrong.state.first { it is AddState.Problem })
        val other = flowWith(link = LinkState.Failed(FailReason.NOT_OUVER))
        other.choose(device)
        assertEquals(AddState.Problem(AddProblem.NOT_OUVER), other.state.first { it is AddState.Problem })
    }

    @Test
    fun aDisplayThatDoesNotAnswerInTimeStaysSavedAndIsReported() = test {
        val add = flowWith(link = LinkState.Reconnecting(3))
        add.choose(device)
        assertEquals(AddState.Problem(AddProblem.NOT_REACHED), add.state.first { it is AddState.Problem })
        assertEquals(1, paired.size)
    }

    @Test
    fun aSearchThatFailsIsReportedNotThrown() = test {
        val add = flowWith(search = { flow { throw IllegalStateException("Bluetooth off") } })
        add.start()
        assertEquals(AddState.Problem(AddProblem.SEARCH_FAILED), add.state.first { it is AddState.Problem })
    }

    @Test
    fun cancelStopsTheSearchAndReturnsToIdle() = test {
        val add = flowWith(search = { flowOf(device) })
        add.start()
        add.cancel()
        assertEquals(AddState.Idle, add.state.value)
    }
}
