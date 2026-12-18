package org.sanket.app.relay

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.sanket.core.SosDraft
import org.sanket.core.mesh.messageKey
import org.sanket.core.protocol.Ack
import org.sanket.core.protocol.AckStatus
import org.sanket.core.protocol.Frame
import org.sanket.core.protocol.Need
import org.sanket.core.protocol.ResponderKeys
import org.sanket.core.protocol.Sos
import org.sanket.core.protocol.minutesSinceEpoch
import org.sanket.core.trust.CoordinatorPass
import org.sanket.core.trust.CoordinatorSetup
import org.sanket.core.trust.ResponderCard
import org.sanket.core.trust.ResponderList
import java.time.Instant
import org.sanket.app.ui.Radio
import org.sanket.app.ui.SosStatus
import org.sanket.app.ui.statusOf
import org.sanket.mesh.RadioStatus
import kotlin.random.Random

private const val HOUR = 60 * 60_000L
private const val NOW = 1_797_500_000_000L

class ReportsTest {
    private val draft = SosDraft(setOf(Need.WATER), affected = 2, place = "Near Shiv Mandir")

    private fun rows(messages: List<ByteArray>, at: Long = NOW, own: Boolean = true, repeatedAt: Long? = null) =
        messages.map { FrameRow(messageKey(it), it, own, at, repeatedAt) }

    private fun send(draft: SosDraft, rows: List<FrameRow> = emptyList(), updating: Int? = null, at: Long = NOW) =
        rows + rows(compose(draft, ownReports(rows), updating, at, Random(rows.size)).messages, at)

    private fun FrameRow.sos() = Frame.decode(bytes) as? Sos

    @Test
    fun `a sent SOS is shown with its place and starts as not heard`() {
        val report = ownReports(send(draft)).single()
        assertEquals(setOf(Need.WATER), report.sos.needs)
        assertEquals("Near Shiv Mandir", report.place)
        assertNull(report.relayedAt)
        assertEquals(draft, report.draft)
    }

    @Test
    fun `it counts as relayed only when the SOS itself was repeated`() {
        val sent = send(draft)
        val placeOnly = sent.map { if (it.sos() == null) FrameRow(it.key, it.bytes, true, NOW, NOW + 5) else it }
        assertNull(ownReports(placeOnly).single().relayedAt)
        val sos = sent.map { if (it.sos() != null) FrameRow(it.key, it.bytes, true, NOW, NOW + 5) else it }
        assertEquals(NOW + 5, ownReports(sos).single().relayedAt)
    }

    @Test
    fun `an update keeps the incident and must be relayed again`() {
        val first = send(draft).map { FrameRow(it.key, it.bytes, true, NOW, NOW + 5) }
        val id = first.first().sos()!!.incidentId
        val report = ownReports(send(draft.copy(place = "School"), first, id, NOW + HOUR)).single()
        assertEquals(id, report.sos.incidentId)
        assertEquals(1, report.sos.revision)
        assertEquals("School", report.place)
        assertNull(report.relayedAt)
        assertTrue(report.earlierRelayed)
        assertEquals(NOW + HOUR, report.sentAt)
        assertEquals(first.first().sos()!!.createdMinutes, report.sos.createdMinutes)
    }

    @Test
    fun `an update that removes the place does not show the old one`() {
        val first = send(draft)
        val id = first.first().sos()!!.incidentId
        assertEquals("", ownReports(send(draft.copy(place = ""), first, id)).single().place)
    }

    @Test
    fun `there is always a revision left for I am safe`() {
        var rows = send(draft)
        val id = rows.first().sos()!!.incidentId
        repeat(6) { rows = send(draft.copy(affected = it + 3), rows, id) }
        assertEquals(6, ownReports(rows).single().sos.revision)

        val further = ownReports(send(draft, rows, id))
        assertEquals(2, further.size)
        assertEquals(0, further.first { it.sos.incidentId != id }.sos.revision)

        val safe = ownReports(send(SosDraft.SAFE, rows, id)).single()
        assertEquals(7, safe.sos.revision)
        assertTrue(safe.isSafe)
    }

    @Test
    fun `the sender tag lasts 24 hours from the last SOS`() {
        val first = send(draft)
        val tag = ownReports(first).single().sos.senderTag
        assertEquals(tag, ownReports(send(draft, first, at = NOW + 23 * HOUR)).first().sos.senderTag)
        val later = ownReports(send(draft, first, at = NOW + 24 * HOUR))
        assertNotEquals(tag, later.first().sos.senderTag)
    }

    @Test
    fun `a long hold adds Rescue to the open SOS instead of making a second one`() {
        val rows = send(draft)
        val held = hold(ownReports(rows), NOW)
        assertEquals(ownReports(rows).single().sos.incidentId, held.updating)
        assertEquals(draft.copy(needs = setOf(Need.RESCUE, Need.WATER)), held.draft)
    }

    @Test
    fun `a repeated hold does not flood the mesh`() {
        assertNull(hold(ownReports(send(SosDraft.RESCUE)), NOW).draft)
    }

    @Test
    fun `a hold starts a new SOS when there is none, or the last is safe or over`() {
        assertEquals(Hold(SosDraft.RESCUE, null), hold(emptyList(), NOW))
        val rows = send(SosDraft.RESCUE)
        assertEquals(Hold(SosDraft.RESCUE, null), hold(ownReports(rows), NOW + 24 * HOUR))
        val safe = send(SosDraft.SAFE, rows, rows.first().sos()!!.incidentId)
        assertEquals(Hold(SosDraft.RESCUE, null), hold(ownReports(safe), NOW))
    }

    @Test
    fun `a hold finds an open SOS that is older than an I am safe`() {
        val rescue = send(SosDraft.RESCUE)
        val water = send(draft, rescue, at = NOW + 1)
        val waterId = ownReports(water).first().sos.incidentId
        val rows = send(SosDraft.SAFE, water, waterId, NOW + 2)
        assertEquals(Hold(null, rescue.first().sos()!!.incidentId), hold(ownReports(rows), NOW + 3))
    }

    @Test
    fun `the status never claims more than is known`() {
        fun status(rows: List<FrameRow>, radio: RadioStatus, now: Long = NOW) =
            statusOf(ownReports(rows).single(), Radio(radio, allowed = true), now)
        val sent = send(SosDraft.RESCUE)
        val relayed = sent.map { FrameRow(it.key, it.bytes, true, NOW, NOW + 5) }
        assertEquals(SosStatus.SENDING, status(sent, RadioStatus.LISTENING))
        assertEquals(SosStatus.NOT_SENDING, status(sent, RadioStatus.BLUETOOTH_OFF))
        assertEquals(SosStatus.RELAYED, status(relayed, RadioStatus.BLUETOOTH_OFF))
        assertEquals(SosStatus.OVER, status(relayed, RadioStatus.LISTENING, NOW + 24 * HOUR))
    }

    @Test
    fun `only other people's SOS messages are counted as carried, once each, for 24 hours`() {
        val own = send(draft)
        val other = compose(draft, emptyList(), null, NOW, Random(50))
        val changed = (Frame.decode(other.messages.first()) as Sos).copy(revision = 1).encode()
        val carried = rows(other.messages + listOf(changed), own = false)
        assertEquals(1, carrying(own + carried, NOW))
        assertEquals(0, carrying(own + carried, NOW + 24 * HOUR))
        assertEquals(0, carrying(own, NOW))
        assertEquals(1, ownReports(own + carried).size)
    }

    @Test
    fun `an unverified reply never changes the status`() {
        val sent = send(draft)
        val id = sent.first().sos()!!.incidentId
        val reply = Ack.sign(ByteArray(32) { 9 }, id, 0, AckStatus.ACCEPTED, 1, 5).toPieces()
        val report = ownReports(sent + rows(reply, own = false)).single()
        assertTrue(report.hasUnverifiedReply)
        assertNull(report.relayedAt)
        assertFalse(ownReports(sent + rows(reply.dropLast(1), own = false)).single().hasUnverifiedReply)
    }

    private val minutes = minutesSinceEpoch(Instant.ofEpochMilli(NOW))
    private val asha = ByteArray(32) { 3 }
    private val trusted = ResponderList.sign(
        CoordinatorSetup(
            ByteArray(32) { 2 },
            CoordinatorPass.issue(ByteArray(32) { 1 }, ResponderKeys.publicKey(ByteArray(32) { 2 }), minutes + 30 * 24 * 60),
        ),
        listOf(ResponderCard(ResponderKeys.publicKey(asha), "Asha")),
        issuedAt = minutes, validUntil = minutes + 7 * 24 * 60,
    )

    private fun reply(sent: List<FrameRow>, sequence: Int, status: AckStatus, seed: ByteArray = asha) =
        Ack.sign(seed, sent.first().sos()!!.incidentId, 0, status, sequence, minutes).toPieces()

    private fun statusWith(rows: List<FrameRow>) =
        statusOf(ownReports(rows, trusted, minutes).single(), Radio(RadioStatus.LISTENING, true), NOW)

    @Test
    fun `a reply signed by an enrolled responder acknowledges the SOS`() {
        val sent = send(draft)
        val rows = sent + rows(reply(sent, 1, AckStatus.ACCEPTED), NOW + 1, own = false)
        val report = ownReports(rows, trusted, minutes).single()
        assertEquals("Asha", report.replies.single().responder)
        assertFalse(report.hasUnverifiedReply)
        assertEquals(SosStatus.ACKNOWLEDGED, statusWith(rows))
        val onTheWay = rows + rows(reply(sent, 2, AckStatus.ON_THE_WAY), NOW + 2, own = false)
        assertEquals(SosStatus.HELP_ON_THE_WAY, statusWith(onTheWay))
    }

    @Test
    fun `without the list, the same reply is only unverified`() {
        val sent = send(draft)
        val report = ownReports(sent + rows(reply(sent, 1, AckStatus.ON_THE_WAY), own = false)).single()
        assertTrue(report.replies.isEmpty())
        assertTrue(report.hasUnverifiedReply)
        assertEquals(SosStatus.SENDING, statusOf(report, Radio(RadioStatus.LISTENING, true), NOW))
    }

    @Test
    fun `an altered reply and an old one change nothing`() {
        val sent = send(draft)
        val altered = reply(sent, 1, AckStatus.ON_THE_WAY).mapIndexed { i, piece ->
            if (i == 4) piece.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() } else piece
        }
        val withAltered = sent + rows(altered, own = false)
        assertEquals(SosStatus.SENDING, statusWith(withAltered))
        assertFalse(ownReports(withAltered, trusted, minutes).single().hasUnverifiedReply)

        val newer = rows(reply(sent, 5, AckStatus.ACCEPTED), NOW + 1, own = false)
        val replayed = rows(reply(sent, 3, AckStatus.ON_THE_WAY), NOW + 2, own = false)
        assertEquals(SosStatus.ACKNOWLEDGED, statusWith(sent + newer + replayed))
    }

    @Test
    fun `a reply from a stranger is unverified even with a list`() {
        val sent = send(draft)
        val rows = sent + rows(reply(sent, 1, AckStatus.ON_THE_WAY, ByteArray(32) { 8 }), own = false)
        assertTrue(ownReports(rows, trusted, minutes).single().hasUnverifiedReply)
        assertEquals(SosStatus.SENDING, statusWith(rows))
    }

    @Test
    fun `nearby phones are forgotten after five minutes`() {
        val nearby = NearbyPhones()
        nearby.heard("a", 0)
        nearby.heard("a", 60_000)
        nearby.heard("b", 100_000)
        assertEquals(2, nearby.count(120_000))
        assertEquals(1, nearby.count(370_000))
        assertEquals(0, nearby.count(400_000))
    }
}
