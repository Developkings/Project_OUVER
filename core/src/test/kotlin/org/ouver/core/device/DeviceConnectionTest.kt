package org.ouver.core.device

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.ouver.core.protocol.Clear
import org.ouver.core.protocol.Key
import org.ouver.core.protocol.KeyAction
import org.ouver.core.protocol.KeySource
import org.ouver.core.protocol.MessageType
import org.ouver.core.protocol.MicMode
import org.ouver.core.protocol.Mode
import org.ouver.core.protocol.Packets
import org.ouver.core.protocol.Page
import org.ouver.core.protocol.Protocol
import org.ouver.core.protocol.RefuseReason
import org.ouver.core.protocol.Refused

/** The connection logic against the fake peripheral, on real time with short waits. */
class DeviceConnectionTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val fake = FakePeripheral()
    private val connection = DeviceConnection(fake, scope, Backoff(firstMs = 20, fastCapMs = 50), connectTimeoutMs = 2_000)

    @After
    fun tearDown() = scope.cancel()

    private fun test(block: suspend () -> Unit) = runBlocking { withTimeout(10_000) { block() } }

    private suspend fun connected(): LinkState.Connected =
        connection.state.first { it is LinkState.Connected } as LinkState.Connected

    private suspend fun waitFor(what: String, condition: () -> Boolean) {
        withTimeout(3_000) { while (!condition()) delay(5) }
        assertTrue(what, condition())
    }

    @Test
    fun connectsAndReadsInfoAndBattery() = test {
        connection.start()
        val state = connected()
        assertEquals(FakePeripheral.DISPLAY_INFO, state.info)
        assertEquals(82, state.battery)
    }

    @Test
    fun sentTextArrivesWholeAtTheDevice() = test {
        connection.start()
        connected()
        val page = Page(listOf("Olá, João", "até já"), label = "Ana")
        assertEquals(SendResult.SENT, connection.send(page))
        assertEquals(listOf(page), fake.received)
    }

    @Test
    fun afterADropItReconnectsAndSendsModeAndTheLastPageAgain() = test {
        connection.start()
        connected()
        connection.send(Mode(MicMode.DETECT))
        connection.send(Page(listOf("first")))
        connection.send(Page(listOf("latest")))
        val before = fake.connectCount
        fake.drop()
        waitFor("reconnected") { fake.connectCount >= 2 }
        connected()
        waitFor("resent") { fake.received.size == 5 }
        assertEquals(before + 1, fake.connectCount)
        assertEquals(listOf(Mode(MicMode.DETECT), Page(listOf("latest"))), fake.received.takeLast(2))
    }

    @Test
    fun reconnectsOnceTheDeviceIsBackInRange() = test {
        connection.start()
        connected()
        fake.unreachableUntilMs = System.currentTimeMillis() + 400
        fake.drop()
        connection.state.first { it is LinkState.Reconnecting && it.attempt >= 2 }
        val back = System.currentTimeMillis()
        connected()
        assertTrue(System.currentTimeMillis() - back < 2_000)
    }

    @Test
    fun linkDropMidSendReportsLinkLostAndTheWholePageGoesOutAfterReconnect() = test {
        fake.packetSize = Protocol.MIN_PACKET
        connection.start()
        connected()
        val page = Page(listOf("a long caption line", "that needs several packets"))
        assertTrue(Packets.split(page, 0, Protocol.MIN_PACKET).size > 2)
        fake.dropAfterWrites = 1
        assertEquals(SendResult.LINK_LOST, connection.send(page))
        assertTrue("no half page shown", fake.received.isEmpty())
        connected()
        waitFor("page resent") { fake.received == listOf(page) }
        assertTrue(fake.refused.isEmpty())
    }

    @Test
    fun twoSendsAtOnceNeverInterleaveTheirPackets() = test {
        fake.packetSize = Protocol.MIN_PACKET
        connection.start()
        connected()
        val pages = List(8) { n -> Page(listOf("page $n " + "é".repeat(30))) }
        val results = pages.map { page -> scope.async { connection.send(page) } }.awaitAll()
        assertTrue(results.all { it == SendResult.SENT })
        assertTrue("refused: ${fake.refused}", fake.refused.isEmpty())
        assertEquals(pages.toSet(), fake.received.toSet())
        assertEquals(pages.size, fake.received.size)
    }

    @Test
    fun sendBeforeConnectingIsHeldAndShownOnceConnected() = test {
        assertEquals(SendResult.NOT_CONNECTED, connection.send(Page(listOf("early"))))
        connection.start()
        connected()
        waitFor("held page sent") { fake.received == listOf(Page(listOf("early"))) }
    }

    @Test
    fun aClearReplacesTheRememberedPage() = test {
        connection.start()
        connected()
        connection.send(Page(listOf("gone")))
        connection.send(Clear)
        fake.drop()
        waitFor("reconnected") { fake.connectCount >= 2 }
        connected()
        waitFor("clear resent") { fake.received.size == 3 }
        assertEquals(Clear, fake.received.last())
    }

    @Test
    fun aDeviceOfAnotherVersionIsRefusedAndNothingIsWritten() = test {
        fake.infoVersion = 2
        connection.send(Page(listOf("must not go out")))
        connection.start()
        assertEquals(LinkState.Failed(FailReason.NEEDS_UPDATE), connection.state.first { it is LinkState.Failed })
        assertTrue(fake.packets.isEmpty())
        assertTrue(!fake.connected.value)
    }

    @Test
    fun aDeviceRefusingOurVersionStopsTheLink() = test {
        connection.start()
        connected()
        fake.sendEvent(Refused(MessageType.PAGE, 0, RefuseReason.WRONG_VERSION))
        assertEquals(LinkState.Failed(FailReason.NEEDS_UPDATE), connection.state.first { it is LinkState.Failed })
    }

    @Test
    fun damagedInfoIsNotAnOuverDevice() = test {
        val damaged = object : PeripheralLink by fake {
            override suspend fun read(channel: Channel): ByteArray =
                if (channel == Channel.INFO) byteArrayOf(1, MessageType.INFO.toByte(), 0, 0x80.toByte(), 9) else fake.read(channel)
        }
        val other = DeviceConnection(damaged, scope, Backoff(20, 50))
        other.start()
        assertEquals(LinkState.Failed(FailReason.NOT_OUVER), other.state.first { it is LinkState.Failed })
    }

    @Test
    fun batteryNotificationsUpdateTheStateAndDamagedValuesAreIgnored() = test {
        connection.start()
        connected()
        fake.setBattery(41)
        connection.state.first { (it as? LinkState.Connected)?.battery == 41 }
        fake.notify(Channel.BATTERY, byteArrayOf(120))
        fake.notify(Channel.BATTERY, byteArrayOf(1, 2))
        fake.setBattery(40)
        connection.state.first { (it as? LinkState.Connected)?.battery == 40 }
    }

    @Test
    fun deviceEventsArriveAndDamagedOnesAreDroppedWithoutEndingTheLink() = test {
        connection.start()
        connected()
        val key = Key(KeySource.T9, '7'.code, KeyAction.PRESSED)
        val got = scope.async { connection.events.first() }
        delay(50)
        fake.notify(Channel.EVENTS, byteArrayOf(1, 0x82.toByte(), 0, 0x80.toByte(), 0))
        fake.notify(Channel.EVENTS, byteArrayOf(9, 9))
        fake.sendEvent(key)
        assertEquals(key, got.await())
        assertTrue(connection.state.value is LinkState.Connected)
    }

    @Test
    fun stopEndsTheLinkForGood() = test {
        connection.start()
        connected()
        connection.stop()
        assertEquals(LinkState.Disconnected, connection.state.value)
        val count = fake.connectCount
        delay(300)
        assertEquals(count, fake.connectCount)
        assertEquals(SendResult.NOT_CONNECTED, connection.send(Page(listOf("x"))))
    }

    @Test
    fun anOversizedPageIsReportedNotSent() = test {
        connection.start()
        connected()
        assertEquals(SendResult.TOO_LONG, connection.send(Page(List(60) { "x".repeat(20) })))
        assertTrue(fake.packets.isEmpty())
    }

    @Test
    fun backoffDoublesUpToTwoSecondsThenSlowsAfterAMinute() {
        val b = Backoff()
        assertEquals(listOf(500L, 1000L, 2000L, 2000L), (1..4).map { b.delayMs(it, 0) })
        assertEquals(10_000L, b.delayMs(3, 60_000))
    }
}
