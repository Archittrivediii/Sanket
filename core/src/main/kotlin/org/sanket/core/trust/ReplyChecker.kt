package org.sanket.core.trust

import org.sanket.core.protocol.Ack

/** See "Checking a reply" in docs/03-message-protocol.md. Only [VERIFIED] may change an SOS status. */
enum class ReplyResult { VERIFIED, UNVERIFIED, REJECTED, OLD }

/** [responder] is set only when [result] is [ReplyResult.VERIFIED]. */
class CheckedReply(val ack: Ack, val result: ReplyResult, val responder: ResponderCard?)

/**
 * Checks replies against [list], which may be null if this phone has none. Give it replies in the
 * order they arrived: it remembers the last verified sequence number per responder and incident.
 */
class ReplyChecker(private val list: ResponderList?, nowMinutes: Int) {
    private val usable = list?.takeIf { it.isValidAt(nowMinutes) }
    private val lastSequence = HashMap<Pair<Int, Int>, Int>()

    fun check(ack: Ack): CheckedReply {
        val responder = usable?.find(ack.keyId) ?: return CheckedReply(ack, ReplyResult.UNVERIFIED, null)
        if (!ack.isSignedBy(responder.publicKey)) return CheckedReply(ack, ReplyResult.REJECTED, null)
        val key = ack.incidentId to ack.keyId
        val last = lastSequence[key]
        if (last != null && ack.sequence <= last) return CheckedReply(ack, ReplyResult.OLD, null)
        lastSequence[key] = ack.sequence
        return CheckedReply(ack, ReplyResult.VERIFIED, responder)
    }
}
