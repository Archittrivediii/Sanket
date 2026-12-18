package org.sanket.core.responder

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.sanket.core.SosDraft
import org.sanket.core.protocol.Flag
import org.sanket.core.protocol.Frame
import org.sanket.core.protocol.Hops
import org.sanket.core.protocol.Need
import org.sanket.core.protocol.Sos
import org.sanket.core.protocol.Urgency

class IncidentsTest {
    private fun messages(draft: SosDraft, id: Int, tag: Int = 0x5E21, revision: Int = 0) =
        draft.messages(id, tag, revision, createdMinutes = 1000)

    private fun heard(messages: List<ByteArray>, at: Long) = messages.map { Heard(Frame.decode(it)!!, at) }

    private val water = SosDraft(setOf(Need.WATER), affected = 4)
    private val trapped = SosDraft(setOf(Need.RESCUE, Need.MEDICAL), affected = 3, injured = 1, floor = 3, place = "Near Shiv Mandir")
    private val food = SosDraft(setOf(Need.FOOD))

    @Test
    fun `incidents come most urgent first, and older first within a level`() {
        val list = incidents(
            heard(messages(food, 1), 10) + heard(messages(water, 2), 20) +
                heard(messages(trapped, 3), 30) + heard(messages(water, 4), 5),
        )
        assertEquals(listOf(3, 4, 2, 1), list.map { it.sos.incidentId })
        assertEquals(Urgency.CRITICAL, list.first().urgency)
        assertEquals("Near Shiv Mandir", list.first().place)
        assertEquals(30L, list.first().firstHeard)
    }

    @Test
    fun `urgency comes from the contents, not the sender's claim`() {
        val claimed = (Frame.decode(messages(food, 1).first()) as Sos).copy(urgency = Urgency.CRITICAL).encode()
        assertEquals(Urgency.LOW, incidents(heard(listOf(claimed), 0)).single().urgency)
    }

    @Test
    fun `the newest revision is shown, and the place text of that revision`() {
        val first = heard(messages(trapped, 7), 0)
        val update = heard(messages(trapped.copy(place = "School gate", injured = 2), 7, revision = 1), 100)
        val incident = incidents(update + first).single()
        assertEquals(1, incident.sos.revision)
        assertEquals(2, incident.sos.injured)
        assertEquals("School gate", incident.place)
        assertEquals(0L, incident.firstHeard)
        assertFalse(incident.conflicting)
    }

    @Test
    fun `copies that differ only in hops are one version`() {
        val sos = Frame.decode(messages(water, 9).single()) as Sos
        val incident = incidents(listOf(Heard(sos, 0), Heard(sos.copy(hops = Hops(left = 5)), 1))).single()
        assertFalse(incident.conflicting)
        assertEquals(0, incident.sos.hops.taken, "the first copy heard is shown")
    }

    @Test
    fun `different contents or sender tags under one ID are kept and marked as conflicting`() {
        val real = heard(messages(trapped, 5), 0)
        val fake = heard(messages(food, 5), 10)
        val incident = incidents(real + fake).single()
        assertTrue(incident.conflicting)
        assertEquals(setOf(Need.RESCUE, Need.MEDICAL), incident.sos.needs, "the first one heard is never replaced")

        val otherTag = heard(messages(trapped, 5, tag = 0x1111, revision = 1), 20)
        assertTrue(incidents(real + otherTag).single().conflicting)
    }

    @Test
    fun `a report of safety stays in the list`() {
        val safe = heard(messages(SosDraft.SAFE, 6, revision = 7), 0)
        val incident = incidents(heard(messages(trapped, 6), 0) + safe).single()
        assertEquals(setOf(Need.REPORTS_SAFE), incident.sos.needs)
        assertEquals(Urgency.LOW, incident.urgency)
    }

    @Test
    fun `each team sees its own kind of request, and All sees everything`() {
        val pregnant = SosDraft(setOf(Need.SHELTER), flags = setOf(Flag.PREGNANT))
        val injuredOnly = SosDraft(setOf(Need.FOOD), injured = 1)
        val list = incidents(
            heard(messages(trapped, 1), 0) + heard(messages(water, 2), 0) + heard(messages(food, 3), 0) +
                heard(messages(pregnant, 4), 0) + heard(messages(injuredOnly, 5), 0),
        )
        fun ids(team: Team) = list.filter { team.wants(it.sos) }.map { it.sos.incidentId }.toSet()
        assertEquals(setOf(1, 2, 3, 4, 5), ids(Team.ALL))
        assertEquals(setOf(1), ids(Team.RESCUE))
        assertEquals(setOf(1, 4, 5), ids(Team.MEDICAL))
        assertEquals(setOf(2), ids(Team.WATER))
        assertEquals(setOf(3, 5), ids(Team.FOOD))
        assertEquals(setOf(4), ids(Team.SHELTER))
    }

    @Test
    fun `replies and place pieces alone make no incident`() {
        val placeOnly = messages(trapped, 8).drop(1)
        assertTrue(incidents(heard(placeOnly, 0)).isEmpty())
    }
}
