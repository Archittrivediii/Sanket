package org.sanket.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.sanket.core.protocol.Accuracy
import org.sanket.core.protocol.Age
import org.sanket.core.protocol.Frame
import org.sanket.core.protocol.LocationSource
import org.sanket.core.protocol.Need
import org.sanket.core.protocol.Sos

class PositionTest {
    private val now = 1_797_000_000_000L
    private fun minutesAgo(m: Long) = now - m * 60_000

    @Test
    fun `a fresh fix is sent as live, an older one as last known, with its age`() {
        val live = Fix(28.6139, 77.2090, 12.0, minutesAgo(1)).location(now)!!
        assertEquals(LocationSource.LIVE, live.source)
        assertEquals(Age.UNDER_5_MIN, live.age)
        assertEquals(Accuracy.UP_TO_30_M, live.accuracy)

        val old = Fix(28.6139, 77.2090, 80.0, minutesAgo(100)).location(now)!!
        assertEquals(LocationSource.LAST_KNOWN, old.source)
        assertEquals(Age.UNDER_2_H, old.age)
        assertEquals(Accuracy.UP_TO_100_M, old.accuracy)

        val veryOld = Fix(28.6139, 77.2090, null, minutesAgo(5 * 24 * 60)).location(now)!!
        assertEquals(Age.THREE_DAYS_OR_MORE, veryOld.age)
        assertEquals(Accuracy.UNKNOWN, veryOld.accuracy)
    }

    @Test
    fun `a fix slightly in the future counts as now, a far future one has an unknown age`() {
        assertEquals(Age.UNDER_5_MIN, Fix(28.6, 77.2, 10.0, now + 60_000).location(now)!!.age)
        val skewed = Fix(28.6, 77.2, 10.0, now + 3_600_000).location(now)!!
        assertEquals(Age.UNKNOWN, skewed.age)
        assertEquals(LocationSource.LAST_KNOWN, skewed.source)
    }

    @Test
    fun `impossible positions are not sent, and the SOS still goes`() {
        listOf(
            Fix(Double.NaN, 77.2, 10.0, now),
            Fix(91.0, 77.2, 10.0, now),
            Fix(28.6, -181.0, 10.0, now),
            Fix(0.0, 0.0, 10.0, now), // what a broken GPS reports
        ).forEach { assertNull(it.location(now), it.toString()) }
        val messages = SosDraft(setOf(Need.RESCUE)).messages(1, 2, 0, 100, location = null)
        assertNull((Frame.decode(messages[0]) as Sos).location)
    }

    @Test
    fun `the position travels in the SOS to about 2 m`() {
        val location = Fix(28.6139, 77.2090, 25.0, minutesAgo(10)).location(now)
        val sos = Frame.decode(SosDraft(setOf(Need.RESCUE)).messages(1, 2, 0, 100, location)[0]) as Sos
        val got = sos.location!!
        assertEquals(LocationSource.LAST_KNOWN, got.source)
        assertEquals(Age.UNDER_30_MIN, got.age)
        assertTrue(Positions.distanceMetres(28.6139, 77.2090, got.latitude, got.longitude) < 2.5)
    }

    @Test
    fun `distance and direction for a responder`() {
        // About 1.11 km north of the start.
        assertEquals(1112.0, Positions.distanceMetres(28.6, 77.2, 28.61, 77.2), 5.0)
        assertEquals(Direction.N, Positions.direction(28.6, 77.2, 28.61, 77.2))
        assertEquals(Direction.E, Positions.direction(28.6, 77.2, 28.6, 77.21))
        assertEquals(Direction.SW, Positions.direction(28.6, 77.2, 28.59, 77.19))
        assertEquals(Direction.NW, Positions.direction(28.6, 77.2, 28.61, 77.19))
    }
}
