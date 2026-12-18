package org.sanket.app.relay

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.sanket.core.SosDraft
import org.sanket.core.mesh.messageKey
import org.sanket.core.protocol.Ack
import org.sanket.core.protocol.AckStatus
import org.sanket.core.protocol.Need
import org.sanket.core.protocol.ResponderKeys
import org.sanket.core.trust.CoordinatorPass
import org.sanket.core.trust.CoordinatorSetup
import org.sanket.core.trust.ResponderCard
import org.sanket.core.trust.ResponderList

class RespondingTest {
    private val now = 500_000
    private val me = ByteArray(32) { 3 }
    private val other = ByteArray(32) { 4 }
    private val myKeyId = ResponderKeys.keyId(ResponderKeys.publicKey(me))
    private val list = ResponderList.sign(
        CoordinatorSetup(ByteArray(32) { 2 }, CoordinatorPass.issue(ByteArray(32) { 1 }, ResponderKeys.publicKey(ByteArray(32) { 2 }), now + 99_999)),
        listOf(ResponderCard(ResponderKeys.publicKey(me), "Me"), ResponderCard(ResponderKeys.publicKey(other), "Ravi")),
        now, now + 10_000,
    )

    private fun rows(messages: List<ByteArray>, own: Boolean, at: Long) = messages.map { FrameRow(messageKey(it), it, own, at) }

    private val water = rows(SosDraft(setOf(Need.WATER)).messages(1, 9, 0, 0), own = false, at = 0)
    private val trapped = rows(SosDraft(setOf(Need.RESCUE), injured = 1).messages(2, 9, 0, 0), own = false, at = 10)
    private val mySos = rows(SosDraft(setOf(Need.FOOD)).messages(3, 7, 0, 0), own = true, at = 0)

    private fun reply(seed: ByteArray, id: Int, status: AckStatus, sequence: Int, own: Boolean) =
        rows(Ack.sign(seed, id, 0, status, sequence, now).toPieces(), own, at = 20)

    @Test
    fun `only other people's SOS messages are listed, most urgent first`() {
        val list = requests(water + trapped + mySos, list, now, myKeyId)
        assertEquals(listOf(2, 1), list.map { it.incident.sos.incidentId })
    }

    @Test
    fun `this phone's own reply and other responders' replies are shown`() {
        val all = water + trapped + reply(me, 2, AckStatus.ACCEPTED, 1, own = true) +
            reply(other, 2, AckStatus.CANNOT_TAKE, 4, own = false)
        val request = requests(all, list, now, myKeyId).first()
        assertEquals(AckStatus.ACCEPTED, request.mine?.status)
        assertEquals(setOf("Me", "Ravi"), request.replies.map { it.responder }.toSet())
        assertNull(requests(all, list, now, myKeyId)[1].mine)
    }

    @Test
    fun `resolved requests go after open ones but stay listed`() {
        val all = water + trapped + reply(other, 2, AckStatus.RESOLVED, 1, own = false)
        val list = requests(all, list, now, myKeyId)
        assertEquals(listOf(1, 2), list.map { it.incident.sos.incidentId })
        assertTrue(list.last().isResolved)
    }

    @Test
    fun `sequence numbers keep rising across incidents`() {
        assertEquals(1, nextSequence(water, myKeyId))
        val sent = reply(me, 2, AckStatus.ACCEPTED, 1, own = true) + reply(me, 1, AckStatus.CANNOT_TAKE, 2, own = true)
        assertEquals(3, nextSequence(water + sent, myKeyId))
        assertEquals(1, nextSequence(reply(other, 2, AckStatus.SEEN, 9, own = true), myKeyId))
    }
}
