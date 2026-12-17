package org.sanket.core.mesh

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.sanket.core.protocol.Ack
import org.sanket.core.protocol.AckStatus
import org.sanket.core.protocol.Need
import org.sanket.core.protocol.PlaceText
import org.sanket.core.protocol.ResponderKeys
import org.sanket.core.protocol.Sos
import org.sanket.core.protocol.Urgency
import kotlin.random.Random

private const val MINUTE = 60_000L

@OptIn(ExperimentalCoroutinesApi::class)
class RelaySimulationTest {
    private val seed = ByteArray(32) { it.toByte() }
    private val publicKey = ResponderKeys.publicKey(seed)

    private inner class Phone(
        scope: TestScope, network: SimNetwork, name: String, random: Random, store: FrameStore? = null,
    ) {
        val transport = network.phone(name)
        val events = mutableListOf<RelayEvent>()
        val sos = CompletableDeferred<Sos>()
        val place = CompletableDeferred<String>()
        val reply = CompletableDeferred<Ack>()
        val job: Job
        val relay = Relay(transport, { scope.currentTime }, random, store) { event ->
            events += event
            when (event) {
                is RelayEvent.NewSos -> sos.complete(event.sos)
                is RelayEvent.Place -> place.complete(event.place.text)
                is RelayEvent.UnverifiedReply -> if (event.ack.isSignedBy(publicKey)) reply.complete(event.ack)
                is RelayEvent.OwnSosRepeated -> Unit
            }
        }

        init {
            transport.start()
            job = scope.backgroundScope.launch { relay.run() }
        }

        fun switchOff() {
            transport.stop()
            job.cancel()
        }

        suspend fun sendSos(id: Int = 1) {
            val sos = Sos(
                incidentId = id, senderTag = id, needs = setOf(Need.RESCUE), placeTextFollows = true,
                urgency = Urgency.HIGH, createdMinutes = 0,
            )
            relay.send(listOf(sos.encode()) + PlaceText(0, "Near Shiv Mandir, blue gate").toPieces(id))
        }
    }

    private fun TestScope.line(count: Int, loss: Double, seed: Int): List<Phone> {
        val random = Random(seed)
        val network = SimNetwork({ currentTime }, random, loss)
        val phones = List(count) { Phone(this, network, "phone$it", random) }
        phones.zipWithNext().forEach { (a, b) -> network.link(a.transport, b.transport) }
        return phones
    }

    @Test
    fun `an SOS crosses five phones with half the messages lost, and the signed reply returns`() = roundTrips(5)

    @Test
    fun `the four-phone demo line works with half the messages lost`() = roundTrips(4)

    private fun roundTrips(count: Int) {
        val arrivals = mutableListOf<Long>()
        val returns = mutableListOf<Long>()
        repeat(100) { run ->
            runTest {
                val phones = line(count, loss = 0.5, seed = run)
                phones.first().sendSos()
                withTimeout(15 * MINUTE) {
                    val sos = phones.last().sos.await()
                    arrivals += currentTime
                    assertEquals(count - 1, sos.hops.taken)
                    phones.last().relay.send(Ack.sign(seed, 1, 0, AckStatus.ACCEPTED, 1, 0).toPieces())
                    assertEquals(AckStatus.ACCEPTED, phones.first().reply.await().status)
                    returns += currentTime
                    assertEquals("Near Shiv Mandir, blue gate", phones.last().place.await())
                }
                assertTrue(phones.first().events.any { it is RelayEvent.OwnSosRepeated })
            }
        }
        fun List<Long>.summary() = sorted().let { "median ${it[50] / 1000} s, slowest ${it.last() / 1000} s" }
        println("SIM $count phones, 50% loss: SOS ${arrivals.summary()}; reply back ${returns.summary()}")
        println("SIM $count phones: ${returns.count { it <= 5 * MINUTE }} of 100 replies back within 5 minutes")
    }

    @Test
    fun `a phone that arrives ten minutes late still gets the SOS`() = runTest {
        val random = Random(3)
        val network = SimNetwork({ currentTime }, random, loss = 0.5)
        val sender = Phone(this, network, "sender", random)
        val late = Phone(this, network, "late", random)
        sender.sendSos()
        delay(10 * MINUTE)
        assertFalse(late.sos.isCompleted)
        network.link(sender.transport, late.transport)
        withTimeout(5 * MINUTE) { late.sos.await() }
    }

    @Test
    fun `a phone carries the SOS between two that never meet`() = runTest {
        val random = Random(4)
        val network = SimNetwork({ currentTime }, random, loss = 0.5)
        val (sender, carrier, responder) = listOf("a", "b", "c").map { Phone(this, network, it, random) }
        network.link(sender.transport, carrier.transport)
        sender.sendSos()
        withTimeout(5 * MINUTE) { carrier.place.await() }
        network.unlink(sender.transport, carrier.transport)
        delay(10 * MINUTE)
        network.link(carrier.transport, responder.transport)
        withTimeout(10 * MINUTE) { assertEquals(2, responder.sos.await().hops.taken) }
    }

    @Test
    fun `a message stops after eight hops`() = runTest {
        val phones = line(10, loss = 0.0, seed = 5)
        phones.first().sendSos()
        delay(30 * MINUTE)
        assertTrue(phones[8].sos.isCompleted)
        assertFalse(phones[9].sos.isCompleted)
    }

    @Test
    fun `each phone reports a new SOS once`() = runTest {
        val phones = line(3, loss = 0.0, seed = 6)
        phones.first().sendSos()
        delay(30 * MINUTE)
        assertEquals(1, phones[1].events.count { it is RelayEvent.NewSos })
        assertEquals(0, phones[0].events.count { it is RelayEvent.NewSos })
    }

    @Test
    fun `sending resumes after Bluetooth is off for a while`() = runTest {
        val phones = line(2, loss = 0.0, seed = 7)
        phones[0].transport.stop()
        phones[0].sendSos()
        delay(MINUTE)
        assertFalse(phones[1].sos.isCompleted)
        phones[0].transport.start()
        withTimeout(MINUTE) { phones[1].sos.await() }
    }

    private class MemoryStore(private val scope: TestScope) : FrameStore {
        private class Row(val bytes: ByteArray, val own: Boolean, val savedAt: Long)
        private val rows = LinkedHashMap<String, Row>()

        override suspend fun save(key: String, bytes: ByteArray, own: Boolean) {
            rows[key] = Row(bytes, own, rows[key]?.savedAt ?: scope.currentTime)
        }

        override suspend fun load(withinMs: Long) = rows.values
            .map { StoredFrame(it.bytes, it.own, scope.currentTime - it.savedAt) }.filter { it.ageMs < withinMs }
    }

    @Test
    fun `a relay that restarts still passes on the SOS and the reply it had saved`() = runTest {
        val random = Random(8)
        val network = SimNetwork({ currentTime }, random, loss = 0.5)
        val store = MemoryStore(this)
        val sender = Phone(this, network, "sender", random)
        val before = Phone(this, network, "relay", random, store)
        network.link(sender.transport, before.transport)
        sender.sendSos()
        sender.relay.send(Ack.sign(seed, 1, 0, AckStatus.SEEN, 1, 0).toPieces())
        withTimeout(10 * MINUTE) { before.place.await(); before.reply.await() }
        before.switchOff()
        delay(5 * MINUTE)

        val after = Phone(this, network, "relay restarted", random, store)
        val responder = Phone(this, network, "responder", random)
        network.link(after.transport, responder.transport)
        withTimeout(10 * MINUTE) {
            assertEquals(2, responder.sos.await().hops.taken)
            responder.place.await()
            responder.reply.await()
            assertTrue(after.reply.isCompleted)
        }
    }

    @Test
    fun `an own SOS continues after a restart, and is still known to be ours`() = runTest {
        val random = Random(9)
        val network = SimNetwork({ currentTime }, random, loss = 0.0)
        val store = MemoryStore(this)
        val before = Phone(this, network, "sender", random, store)
        before.sendSos()
        delay(MINUTE)
        before.switchOff()

        val after = Phone(this, network, "sender restarted", random, store)
        val other = Phone(this, network, "other", random)
        network.link(after.transport, other.transport)
        withTimeout(5 * MINUTE) { assertEquals(1, other.sos.await().hops.taken) }
        delay(MINUTE)
        assertTrue(after.events.any { it is RelayEvent.OwnSosRepeated })
        assertFalse(after.events.any { it is RelayEvent.NewSos })
    }

    @Test
    fun `a restart does not extend the 24 hours`() = runTest {
        val random = Random(10)
        val network = SimNetwork({ currentTime }, random, loss = 0.0)
        val store = MemoryStore(this)
        val before = Phone(this, network, "sender", random, store)
        before.sendSos()
        delay(23 * 60 * MINUTE)
        before.switchOff()
        val after = Phone(this, network, "sender restarted", random, store)
        delay(61 * MINUTE)
        val late = Phone(this, network, "late", random)
        network.link(after.transport, late.transport)
        delay(60 * MINUTE)
        assertFalse(late.sos.isCompleted)
    }
}
