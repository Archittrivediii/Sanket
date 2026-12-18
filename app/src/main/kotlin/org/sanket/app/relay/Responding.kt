package org.sanket.app.relay

import org.sanket.core.protocol.Ack
import org.sanket.core.protocol.AckStatus
import org.sanket.core.protocol.Frame
import org.sanket.core.protocol.Piece
import org.sanket.core.protocol.PieceType
import org.sanket.core.protocol.Rejoiner
import org.sanket.core.responder.Heard
import org.sanket.core.responder.Incident
import org.sanket.core.responder.incidents
import org.sanket.core.trust.ResponderList

/**
 * One SOS from someone else, with the verified replies to it. Only for responder and coordinator
 * screens (R13): relay phones must never show this.
 *
 * @property replies the newest verified reply from each responder, this phone's own included
 * @property mine this phone's newest reply, if it sent one
 */
class Request(val incident: Incident, val replies: List<VerifiedReply>, val mine: Ack?) {
    val isResolved get() = replies.any { it.ack.status == AckStatus.RESOLVED }
}

/** Other people's SOS messages: open ones first, then by urgency, then the longest waiting. */
fun requests(rows: List<FrameRow>, list: ResponderList?, nowMinutes: Int, myKeyId: Int?): List<Request> {
    val frames = rows.mapNotNull { row -> Frame.decode(row.bytes)?.let { row to it } }
    val replies = replies(frames, list, nowMinutes).verified
    return incidents(frames.filter { !it.first.own }.map { (row, frame) -> Heard(frame, row.receivedAt) })
        .map { incident ->
            val answered = replies[incident.sos.incidentId].orEmpty()
            Request(incident, answered, answered.find { it.ack.keyId == myKeyId }?.ack)
        }
        .sortedBy { it.isResolved } // stable, so the urgency order stays within each part
}

/** One more than the highest sequence number this phone has signed, so no reply is ever taken as old. */
fun nextSequence(rows: List<FrameRow>, myKeyId: Int): Int {
    val rejoiner = Rejoiner()
    val highest = rows.filter { it.own }.mapNotNull { Frame.decode(it.bytes) as? Piece }
        .filter { it.type == PieceType.ACK }
        .mapNotNull { piece -> rejoiner.add(piece)?.let { Ack.decode(it, piece.incidentId) } }
        .filter { it.keyId == myKeyId }
        .maxOfOrNull { it.sequence } ?: 0
    return highest + 1
}
