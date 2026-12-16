package org.sanket.core.mesh

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.sanket.core.protocol.Ack
import org.sanket.core.protocol.AckStatus
import org.sanket.core.protocol.Frame
import org.sanket.core.protocol.Hops
import org.sanket.core.protocol.Need
import org.sanket.core.protocol.Piece
import org.sanket.core.protocol.PlaceText
import org.sanket.core.protocol.Sos
import org.sanket.core.protocol.Urgency
import kotlin.random.Random

private const val SECOND = 1000L
private const val MINUTE = 60 * SECOND
private const val HOUR = 60 * MINUTE

class RelayQueueTest {
    private val queue = RelayQueue(Random(1))

    private fun sos(id: Int, need: Need = Need.RESCUE, tag: Int = id, revision: Int = 0, people: Int? = null, left: Int = 8) =
        Sos(
            incidentId = id, senderTag = tag, needs = setOf(need), affected = people, revision = revision,
            urgency = Urgency.LOW, createdMinutes = 0, hops = Hops(left),
        ).encode()

    private fun reply(id: Int, status: AckStatus = AckStatus.ACCEPTED, revision: Int = 0) =
        Ack.sign(ByteArray(32) { 7 }, id, revision, status, 1, 0)

    /** Runs the queue as the relay does, with 3-second broadcasts, and lists what it sends and when. */
    private fun run(from: Long, until: Long): List<Pair<Long, Frame>> {
        val sent = mutableListOf<Pair<Long, Frame>>()
        var now = from
        while (now < until) {
            when (val turn = queue.next(now)) {
                is Turn.Send -> {
                    sent += now to Frame.decode(turn.bytes)!!
                    now += 3 * SECOND
                }
                is Turn.Wait -> now = minOf(turn.untilMs ?: until, until)
            }
        }
        return sent
    }

    private fun List<Pair<Long, Frame>>.ids() = map { it.second.incidentId }

    @Test
    fun `a new message is passed on with one hop moved and nothing else changed`() {
        val bytes = sos(1)
        val heard = queue.receive(bytes, "a", 0)!!
        assertTrue(heard.isNew)
        assertEquals(Hops(7), heard.frame.hops)

        val turn = (queue.next(500) as Turn.Send).bytes
        assertEquals(Hops(7), Frame.decode(turn)!!.hops)
        assertEquals(bytes.drop(2), turn.drop(2))
        assertEquals(bytes[0], turn[0])
    }

    @Test
    fun `it waits a random 100 to 500 ms first`() {
        val waits = (0 until 200).map { seed ->
            RelayQueue(Random(seed)).run {
                receive(sos(1), "a", 0)
                (next(0) as Turn.Wait).untilMs!!
            }
        }
        assertTrue(waits.all { it in 100..500 })
        assertTrue(waits.toSet().size > 50)
    }

    @Test
    fun `a message with no hops left is shown but not repeated`() {
        assertTrue(queue.receive(sos(1, left = 1), "a", 0)!!.isNew)
        assertNull((queue.next(HOUR) as Turn.Wait).untilMs)
    }

    @Test
    fun `a repeat is not new, and the higher hop count is kept`() {
        queue.receive(sos(1, left = 3), "a", 0)
        assertFalse(queue.receive(sos(1, left = 6), "b", 0)!!.isNew)
        queue.receive(sos(1, left = 2), "c", 0)
        assertEquals(Hops(5), run(0, 5 * SECOND).first().second.hops)
    }

    @Test
    fun `a copy with more hops brings a finished message back to life`() {
        queue.receive(sos(1, left = 1), "a", 0)
        queue.receive(sos(1, left = 4), "b", SECOND)
        assertEquals(listOf(1), run(SECOND, 5 * SECOND).ids())
    }

    @Test
    fun `malformed input is dropped`() {
        assertNull(queue.receive(ByteArray(24), "a", 0))
        assertNull((queue.next(MINUTE) as Turn.Wait).untilMs)
    }

    @Test
    fun `repeats follow the schedule and stop at 24 hours`() {
        queue.receive(sos(1), "a", 0)
        val times = run(0, 30 * HOUR).map { it.first }
        fun gaps(from: Long, to: Long) = times.zipWithNext().filter { it.first in from until to }.map { it.second - it.first }
        assertTrue(gaps(0, 2 * MINUTE).all { it in 10 * SECOND..11 * SECOND })
        assertTrue(gaps(2 * MINUTE, 30 * MINUTE).all { it in 30 * SECOND..31 * SECOND })
        assertTrue(gaps(30 * MINUTE, 6 * HOUR).all { it in 2 * MINUTE..2 * MINUTE + SECOND })
        assertTrue(gaps(6 * HOUR, 23 * HOUR).all { it in 10 * MINUTE..10 * MINUTE + SECOND })
        assertTrue(times.last() in 23 * HOUR until 24 * HOUR)
    }

    @Test
    fun `an expired message does not start again when another phone repeats it`() {
        queue.receive(sos(1), "a", 0)
        run(0, 25 * HOUR)
        assertFalse(queue.receive(sos(1), "b", 25 * HOUR)!!.isNew)
        assertEquals(emptyList<Int>(), run(25 * HOUR, 26 * HOUR).ids())
    }

    @Test
    fun `one turn is skipped after three other phones repeat it, never two in a row`() {
        queue.receive(sos(1), "a", 0)
        run(0, 5 * SECOND)
        var now = 5 * SECOND
        val sentInRound = (1..4).map {
            listOf("b", "c", "d").forEach { address -> queue.receive(sos(1), address, now) }
            val sent = run(now, now + 10 * SECOND + 500).size
            now += 10 * SECOND + 500
            sent
        }
        assertEquals(listOf(0, 1, 0, 1), sentInRound)
    }

    @Test
    fun `three copies from one phone do not cause a skip`() {
        queue.receive(sos(1), "a", 0)
        run(0, 5 * SECOND)
        repeat(3) { queue.receive(sos(1), "b", 5 * SECOND) }
        assertEquals(1, run(5 * SECOND, 12 * SECOND).size)
    }

    @Test
    fun `most urgent SOS goes first, by the rules and not the sender's claim`() {
        queue.receive(sos(1, Need.FOOD), "a", 0)
        queue.receive(sos(2, Need.WATER), "a", 0)
        queue.receive(sos(3, Need.RESCUE), "a", 0)
        assertEquals(listOf(3, 2, 1), run(SECOND, 8 * SECOND).ids())
    }

    @Test
    fun `place text waits for SOS messages`() {
        PlaceText(0, "Gate").toPieces(9).forEach { queue.receive(it, "a", 0) }
        queue.receive(sos(1, Need.FOOD), "a", 0)
        assertEquals(listOf(1, 9), run(SECOND, 5 * SECOND).ids())
    }

    @Test
    fun `replies and SOS messages take turns`() {
        reply(50).toPieces().forEach { queue.receive(it, "a", 0) }
        (1..5).forEach { queue.receive(sos(it), "a", 0) }
        val isReply = run(SECOND, 24 * SECOND).map { it.second is Piece }
        assertEquals(8, isReply.size)
        // The fourth turn goes to the longest-waiting message, so check the three before it.
        assertEquals(listOf(true, false, true), isReply.take(3))
        assertTrue(isReply.count { it } in 3..5)
    }

    @Test
    fun `the longest waiting message gets every fourth turn`() {
        queue.receive(sos(100, Need.FOOD), "a", 0)
        (1..60).forEach { queue.receive(sos(it), "a", SECOND) }
        assertEquals(3, run(2 * SECOND, MINUTE).ids().indexOf(100))
    }

    @Test
    fun `200 messages from one tag do not hold back anyone else`() {
        (1..200).forEach { queue.receive(sos(it, tag = 7), "x", 0) }
        queue.receive(sos(1000, Need.FOOD), "a", SECOND)
        val sent = run(2 * SECOND, MINUTE).ids()
        assertTrue(sent.indexOf(1000) in 0..3)
        assertTrue(sent.count { it == 1000 } >= 3)
    }

    @Test
    fun `an SOS altered on the way is kept beside the first, not instead of it`() {
        queue.receive(sos(1, people = 3), "a", 0)
        assertTrue(queue.receive(sos(1, people = 9), "b", 0)!!.isNew)
        val people = run(SECOND, 8 * SECOND).map { (it.second as Sos).affected }
        assertEquals(setOf(3, 9), people.toSet())
    }

    @Test
    fun `a newer revision goes before the one it replaces`() {
        queue.receive(sos(1, Need.RESCUE, revision = 0), "a", 0)
        queue.receive(sos(1, Need.FOOD, revision = 1), "a", 0)
        assertEquals(listOf(1, 0), run(SECOND, 8 * SECOND).map { (it.second as Sos).revision })
    }

    @Test
    fun `resolved stops the SOS once the reply has been passed on`() {
        queue.receive(sos(1), "a", 0)
        val reply = reply(1, AckStatus.RESOLVED)
        reply.toPieces().forEach { queue.receive(it, "b", 0) }
        queue.resolved(reply)
        val sent = run(SECOND, 2 * MINUTE)
        val lastFirstPass = sent.filter { it.second is Piece }.distinctBy { (it.second as Piece).index }.last().first
        assertEquals(0, sent.count { it.second is Sos && it.first > lastFirstPass })
        assertTrue(sent.count { it.second is Piece } > 5)
    }

    @Test
    fun `resolved does not stop a newer revision or a disputed incident`() {
        val reply = reply(1, AckStatus.RESOLVED)
        queue.receive(sos(1, revision = 1), "a", 0)
        queue.resolved(reply)
        assertTrue(1 in run(SECOND, MINUTE).ids())

        val disputed = RelayQueue(Random(1))
        disputed.receive(sos(1, people = 3), "a", 0)
        disputed.receive(sos(1, people = 9), "a", 0)
        disputed.resolved(reply)
        assertTrue(disputed.next(SECOND) is Turn.Send)
    }

    @Test
    fun `a full queue makes room for a new SOS`() {
        val small = RelayQueue(Random(1), maxMessages = 50)
        small.receive(sos(1000), "a", 0)
        (1..200).forEach { small.receive(sos(it, tag = 7), "x", 1) }
        assertTrue(small.receive(sos(1001), "a", 2)!!.isNew)
        // The flooding tag keeps its first three places, so both real ones come within five turns.
        val sent = (1..5).map { Frame.decode((small.next(SECOND) as Turn.Send).bytes)!!.incidentId }
        assertTrue(sent.containsAll(listOf(1000, 1001)), "$sent")
    }
}
