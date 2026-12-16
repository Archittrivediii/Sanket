package org.sanket.rangetest

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RangeTestLogicTest {
    private val frame = TestFrame(
        senderTag = 0xA1B2, runId = 0x0102, message = 7,
        setup = RunSetup(Condition.POCKET, 100, longRange = true), elapsedSeconds = 59,
    )

    @Test
    fun `frame is 24 bytes and survives a round trip`() {
        assertEquals(24, frame.encode().size)
        assertEquals(frame, TestFrame.decode(frame.encode()))
    }

    @Test
    fun `malformed frames are rejected`() {
        val good = frame.encode()
        assertNull(TestFrame.decode(null))
        assertNull(TestFrame.decode(ByteArray(0)))
        assertNull(TestFrame.decode(good.copyOf(23)))
        assertNull(TestFrame.decode(good.copyOf(25)))
        fun with(index: Int, value: Int) = good.copyOf().also { it[index] = value.toByte() }
        assertNull(TestFrame.decode(with(0, 0x21)), "a real SOS")
        assertNull(TestFrame.decode(with(6, 0)), "message 0")
        assertNull(TestFrame.decode(with(6, 21)), "message 21")
        assertNull(TestFrame.decode(with(8, 0x7F)), "unknown condition")
        assertNull(TestFrame.decode(with(10, 60)), "elapsed 60")
    }

    @Test
    fun `tally counts messages once and keeps the first arrival time`() {
        val tally = Tally()
        tally.add(frame.copy(message = 1, elapsedSeconds = 4), -80, 1000)
        tally.add(frame.copy(message = 1, elapsedSeconds = 5), -90, 2000)
        tally.add(frame.copy(message = 3, elapsedSeconds = 0), -70, 3000)

        val run = tally.runs.single()
        assertEquals(2, run.receivedCount)
        assertEquals(3, run.latestMessage)
        val first = run.messages.getValue(1)
        assertEquals(4, first.firstCopySeconds)
        assertEquals(2, first.copies)
        assertEquals(-85, first.averageRssi)
        assertEquals(-80, first.bestRssi)
        assertEquals(-90, first.worstRssi)
    }

    @Test
    fun `unavailable signal strength does not spoil the average`() {
        val tally = Tally()
        tally.add(frame, 127, 1000)
        assertNull(tally.runs.single().messages.getValue(7).averageRssi)
        tally.add(frame, -60, 1000)
        assertEquals(-60, tally.runs.single().messages.getValue(7).averageRssi)
    }

    @Test
    fun `different senders and runs are kept apart`() {
        val tally = Tally()
        tally.add(frame, -60, 1)
        tally.add(frame.copy(runId = 9), -60, 2)
        tally.add(frame.copy(senderTag = 9), -60, 3)
        assertEquals(3, tally.runs.size)
    }

    @Test
    fun `csv lists missed messages and what was sent`() {
        val tally = Tally()
        tally.add(frame, -60, 0)
        val sent = SentMessage(5, frame.setup, 1, 0, sendErrors = 2)

        val lines = buildCsv(PhoneInfo(0x0001, "Acme, \"X\"", "15"), tally.runs, listOf(sent)).trim().lines()

        assertEquals(1 + 20 + 1, lines.size)
        val columns = lines[0].split(",").size
        assertTrue(lines[0].startsWith("direction,run,sender_tag"))
        assertTrue(lines[1].startsWith("received,0102,A1B2,0001,\"Acme, \"\"X\"\"\",15,"))
        assertEquals(19, lines.count { ",no," in it })
        assertEquals(1, lines.count { ",yes,59,1,-60,-60,-60," in it })
        assertTrue(lines.last().startsWith("sent,0005,0001,0001,"))
        assertTrue(lines.last().endsWith(",2"))
        // One comma sits inside the quoted phone name.
        lines.drop(1).forEach { assertEquals(columns + 1, it.split(",").size, it) }
    }
}
