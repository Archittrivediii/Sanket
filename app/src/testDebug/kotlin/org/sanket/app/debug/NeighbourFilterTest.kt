package org.sanket.app.debug

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.sanket.core.mesh.Relay
import org.sanket.core.mesh.RelayEvent
import org.sanket.core.mesh.SimNetwork
import org.sanket.core.mesh.SimTransport
import org.sanket.core.protocol.Ack
import org.sanket.core.protocol.Need
import org.sanket.core.protocol.Sos
import org.sanket.core.protocol.Urgency
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class NeighbourFilterTest {
    private val sos = Sos(
        incidentId = 1, senderTag = 1, needs = setOf(Need.RESCUE), urgency = Urgency.HIGH, createdMinutes = 0,
    )

    private inner class Phone(scope: TestScope, val radio: SimTransport, position: LinePosition) {
        val sosHops = CompletableDeferred<Int>()
        val reply = CompletableDeferred<Ack>()
        val relay = Relay(
            NeighbourFilter(radio) { position }, { scope.currentTime }, Random(position.ordinal),
        ) { event ->
            if (event is RelayEvent.NewSos) sosHops.complete(event.sos.hops.taken)
            if (event is RelayEvent.UnverifiedReply) reply.complete(event.ack)
        }

        init {
            radio.start()
            scope.backgroundScope.launch { relay.run() }
        }
    }

    /** Every phone can hear every other, as in one room. */
    private fun TestScope.room(vararg positions: LinePosition): List<Phone> {
        val network = SimNetwork({ currentTime }, Random(1), loss = 0.0)
        val phones = positions.map { Phone(this, network.phone(it.name), it) }
        phones.forEachIndexed { i, a -> phones.drop(i + 1).forEach { b -> network.link(a.radio, b.radio) } }
        return phones
    }

    @Test
    fun `four phones in one room pass an SOS and a fake reply along the line`() = runTest {
        val (a, b, c, d) = room(LinePosition.A, LinePosition.B, LinePosition.C, LinePosition.D)
        a.relay.send(listOf(sos.encode()))
        withTimeout(10 * 60_000) {
            assertEquals(listOf(1, 2, 3), listOf(b, c, d).map { it.sosHops.await() })
            d.relay.send(fakeReply(sos, nowMinutes = 5))
            assertEquals(1, a.reply.await().incidentId)
        }
    }

    @Test
    fun `with the filter off every phone hears the sender directly`() = runTest {
        val (a, b, c) = room(LinePosition.OFF, LinePosition.OFF, LinePosition.OFF)
        a.relay.send(listOf(sos.encode()))
        withTimeout(60_000) { assertEquals(listOf(1, 1), listOf(b, c).map { it.sosHops.await() }) }
    }

    @Test
    fun `neighbours are the phones next in line`() {
        fun heardBy(position: LinePosition) = LinePosition.entries.filter(position::hears)
        assertEquals(listOf(LinePosition.B), heardBy(LinePosition.A))
        assertEquals(listOf(LinePosition.A, LinePosition.C), heardBy(LinePosition.B))
        assertEquals(listOf(LinePosition.C), heardBy(LinePosition.D))
    }

    @Test
    fun `fake replies use a different key each time`() {
        val keys = (1..5).map { fakeReply(sos, 0).first().drop(14).take(2) }
        assertEquals(5, keys.toSet().size)
    }
}
