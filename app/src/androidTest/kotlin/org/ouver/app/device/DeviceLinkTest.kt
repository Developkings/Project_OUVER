package org.ouver.app.device

import android.Manifest
import android.os.Build
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.AppGraph
import org.ouver.app.ui.MainActivity
import org.ouver.core.device.Channel
import org.ouver.core.device.FailReason
import org.ouver.core.device.FakePeripheral
import org.ouver.core.device.LinkState
import org.ouver.core.device.SendResult
import org.ouver.core.protocol.Page
import org.ouver.core.protocol.Protocol

/**
 * The app's device layer (DeviceManager, DeviceConnection, the device service and the activity)
 * against [FakePeripheral], put in place of the Kable link through [AppGraph.linkFactory]. The fake
 * runs the real protocol code, so what it records is what a display would receive.
 */
@RunWith(AndroidJUnit4::class)
class DeviceLinkTest {

    @get:Rule
    val grant: GrantPermissionRule = GrantPermissionRule.grant(
        *buildList {
            if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray(),
    )

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val devices = AppGraph.devices(context)
    private val fake = FakePeripheral()
    private val display = SavedDevice("AA:BB:CC:DD:EE:01", "Ouver")
    private val page = Page(listOf("Olá · Grüß · Ça va", "a second line"), label = "Ouver")

    @Before
    fun setUp() = blocking {
        devices.forget()
        AppGraph.linkFactory = { _, _ -> fake }
    }

    @After
    fun tearDown() = blocking {
        devices.forget()
        AppGraph.linkFactory = { address, scope -> KableLink(address, scope) }
    }

    /** JUnit 4 accepts only test methods that return nothing; a bare runBlocking returns its last value. */
    private fun blocking(block: suspend CoroutineScope.() -> Unit) = runBlocking { block() }

    private suspend fun connected(): LinkState.Connected =
        withTimeout(WAIT_MS) { devices.state.first { it is LinkState.Connected } as LinkState.Connected }

    @Test
    fun connectSendDropReconnectWithinTenSecondsAndReadBattery() = blocking {
        devices.pair(display)
        assertEquals(82, connected().battery)

        assertEquals(SendResult.SENT, devices.send(page))
        assertEquals(page, fake.received.last())
        assertEquals(page, devices.shown.value)

        fake.drop()
        val lost = System.currentTimeMillis()
        withTimeout(WAIT_MS) { devices.state.first { it !is LinkState.Connected } }
        connected()
        val took = System.currentTimeMillis() - lost
        assertTrue("reconnected after $took ms", took < RECONNECT_MS)
        // The display shows the last page again without the app sending it anew.
        assertEquals(page, fake.received.last())
        assertEquals(2, fake.connectCount)

        fake.setBattery(40)
        withTimeout(WAIT_MS) { devices.state.first { it is LinkState.Connected && it.battery == 40 } }
    }

    @Test
    fun aLinkLostMidSendIsReportedAndThePageArrivesWholeAfterTheReconnect() = blocking {
        fake.packetSize = Protocol.MIN_PACKET
        devices.pair(display)
        connected()
        val long = Page(List(4) { "line $it with enough text to need several packets" }, label = "Ouver")
        fake.dropAfterWrites = 1
        assertEquals(SendResult.LINK_LOST, devices.send(long))
        connected()
        withTimeout(WAIT_MS) { while (fake.received.lastOrNull() != long) kotlinx.coroutines.delay(50) }
        assertTrue("the display refused ${fake.refused}", fake.refused.isEmpty())
    }

    @Test
    fun twoSendsAtOnceBothArriveWholeAndInOrder() = blocking {
        fake.packetSize = Protocol.MIN_PACKET
        devices.pair(display)
        connected()
        val first = Page(List(4) { "first page, line $it, long enough to be split" })
        val second = Page(List(4) { "second page, line $it, long enough to be split" })
        val a = async { devices.send(first) }
        val b = async { devices.send(second) }
        assertEquals(SendResult.SENT, a.await())
        assertEquals(SendResult.SENT, b.await())
        assertEquals(listOf(first, second), fake.received.takeLast(2))
        assertTrue(fake.refused.isEmpty())
    }

    @Test
    fun aDisplayOfAnotherVersionIsNotTalkedTo() = blocking {
        fake.infoVersion = Protocol.VERSION + 1
        devices.pair(display)
        assertEquals(LinkState.Failed(FailReason.NEEDS_UPDATE), withTimeout(WAIT_MS) { devices.state.first { it is LinkState.Failed } })
        assertEquals(SendResult.NOT_CONNECTED, devices.send(page))
        assertTrue(fake.received.isEmpty())
    }

    @Test
    fun aDamagedPacketFromTheDisplayLeavesTheLinkUp() = blocking {
        devices.pair(display)
        connected()
        fake.notify(Channel.EVENTS, byteArrayOf(Protocol.VERSION.toByte(), 0x7F, 0, 0x01, 0x55))
        fake.notify(Channel.BATTERY, byteArrayOf())
        kotlinx.coroutines.delay(300)
        assertTrue(devices.state.value is LinkState.Connected)
        assertEquals(SendResult.SENT, devices.send(page))
    }

    @Test
    fun theLinkKeepsTryingWhileTheAppIsInTheBackground() {
        // Out of range until the app has left the screen, so it is still trying at that moment.
        fake.unreachableUntilMs = Long.MAX_VALUE
        runBlocking { devices.pair(display) }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.moveToState(Lifecycle.State.CREATED)
            runBlocking {
                assertTrue(devices.state.value !is LinkState.Connected)
                fake.unreachableUntilMs = 0
                connected()
                assertEquals(SendResult.SENT, devices.send(page))
            }
            assertTrue(devices.active.value)
        }
    }

    private companion object {
        const val WAIT_MS = 15_000L
        const val RECONNECT_MS = 10_000L
    }
}
