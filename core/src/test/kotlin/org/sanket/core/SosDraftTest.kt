package org.sanket.core

import org.junit.jupiter.api.Test
import org.sanket.core.protocol.Flag
import org.sanket.core.protocol.Frame
import org.sanket.core.protocol.Need
import org.sanket.core.protocol.Piece
import org.sanket.core.protocol.PlaceText
import org.sanket.core.protocol.Rejoiner
import org.sanket.core.protocol.Sos
import org.sanket.core.protocol.Urgency
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue

class SosDraftTest {
    private fun SosDraft.sent(revision: Int = 0) = messages(0x1234, 0x5E21, revision, 500)
    private fun List<ByteArray>.sos() = Frame.decode(first()) as Sos

    @Test
    fun `the two-second hold sends a complete Rescue request`() {
        val messages = SosDraft.RESCUE.sent()
        assertEquals(1, messages.size)
        val sos = messages.sos()
        assertEquals(setOf(Need.RESCUE), sos.needs)
        assertEquals(Urgency.HIGH, sos.urgency)
        assertNull(sos.affected)
        assertNull(sos.floor)
        assertFalse(sos.placeTextFollows)
    }

    @Test
    fun `typed text becomes an SOS with fixed-rule urgency`() {
        val draft = SosDraft.from("building gir gayi, teesri manzil pe 3 log fase hain, ek ko chot lagi hai")
            .copy(place = " Near Shiv Mandir ")
        val messages = draft.sent()
        val sos = messages.sos()
        assertEquals(setOf(Need.RESCUE, Need.MEDICAL), sos.needs)
        assertEquals(listOf<Int?>(3, 1, 3), listOf(sos.affected, sos.injured, sos.floor))
        assertEquals(Urgency.CRITICAL, sos.urgency)
        assertTrue(sos.placeTextFollows)
        val rejoiner = Rejoiner()
        val body = messages.drop(1).firstNotNullOf { rejoiner.add(Frame.decode(it) as Piece) }
        assertEquals("Near Shiv Mandir", PlaceText.decode(body)?.text)
    }

    @Test
    fun `a request with nothing filled in can still be sent`() {
        val sos = SosDraft.from("asdf qwer").sent().sos()
        assertEquals(emptySet<Need>(), sos.needs)
        assertEquals(Urgency.MODERATE, sos.urgency)
    }

    @Test
    fun `a very long place is shortened and never blocks the SOS`() {
        val messages = SosDraft(setOf(Need.WATER), place = "मंदिर ".repeat(200)).sent()
        assertTrue(messages.sos().placeTextFollows)
        assertTrue(messages.size in 2..7)
    }

    @Test
    fun `safe is a low-urgency report`() {
        assertEquals(Urgency.LOW, SosDraft.SAFE.sent(7).sos().urgency)
        assertEquals(7, SosDraft.SAFE.sent(7).sos().revision)
    }

    @Test
    fun `an SOS can be opened again for editing`() {
        val draft = SosDraft(setOf(Need.FOOD), setOf(Flag.INFANT), 4, 1, Sos.ROOF, "School")
        assertEquals(draft, SosDraft.of(draft.sent().sos(), "School"))
    }

    @Test
    fun `people never falls below the number injured`() {
        assertEquals(3, SosDraft(affected = 2, injured = 2).withInjured(3).affected)
        assertEquals(2, SosDraft(affected = 2, injured = 2).withAffected(1).affected)
        assertNull(SosDraft(affected = 2, injured = 2).withAffected(null).affected)
        assertNull(SosDraft().withInjured(2).affected)
        assertEquals(15, SosDraft().withAffected(40).affected)
        assertEquals(0, SosDraft().withInjured(-1).injured)
    }
}
