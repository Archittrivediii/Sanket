package org.sanket.app.relay

import org.sanket.core.SosDraft
import org.sanket.core.protocol.Ack
import org.sanket.core.protocol.Frame
import org.sanket.core.protocol.Location
import org.sanket.core.protocol.Need
import org.sanket.core.protocol.Piece
import org.sanket.core.protocol.PieceType
import org.sanket.core.protocol.PlaceText
import org.sanket.core.protocol.Rejoiner
import org.sanket.core.protocol.Sos
import org.sanket.core.protocol.minutesSinceEpoch
import org.sanket.core.trust.ReplyChecker
import org.sanket.core.trust.ReplyResult
import org.sanket.core.trust.ResponderList
import java.time.Instant
import kotlin.random.Random

/** A phone repeats each message for this long, then stops. */
private const val REPEAT_FOR_MS = 24 * 60 * 60_000L
private const val LAST_REVISION = 7

/**
 * One SOS sent from this phone, in its newest version.
 *
 * @property sentAt when this version was sent, in milliseconds
 * @property relayedAt when another phone was first heard repeating this version
 * @property earlierRelayed true if only an earlier version was heard being repeated
 * @property replies the newest verified reply from each responder, newest first. Only these may change the status.
 * @property hasUnverifiedReply a reply arrived that proves nothing. It must never change the status.
 */
class OwnReport(
    val sos: Sos,
    val place: String,
    val sentAt: Long,
    val relayedAt: Long?,
    val earlierRelayed: Boolean,
    val replies: List<VerifiedReply> = emptyList(),
    val hasUnverifiedReply: Boolean = false,
) {
    val draft get() = SosDraft.of(sos, place)
    val isSafe get() = sos.needs == setOf(Need.REPORTS_SAFE)

    fun isOver(now: Long) = now - sentAt >= REPEAT_FOR_MS
}

/**
 * A reply signed by an enrolled responder.
 *
 * @property receivedAt this phone's time when the reply was complete
 */
class VerifiedReply(val ack: Ack, val responder: String, val receivedAt: Long)

class Replies(val verified: Map<Int, List<VerifiedReply>>, val unverified: Set<Int>)

/** This phone's own SOS messages, newest first. Replies are checked against [list], if this phone has one. */
fun ownReports(rows: List<FrameRow>, list: ResponderList? = null, nowMinutes: Int = 0): List<OwnReport> {
    val frames = rows.mapNotNull { row -> Frame.decode(row.bytes)?.let { row to it } }
    val places = places(frames.filter { it.first.own })
    val replies = replies(frames.filter { !it.first.own }, list, nowMinutes)
    return frames.filter { it.first.own && it.second is Sos }.groupBy { it.second.incidentId }.values.map { versions ->
        val (row, frame) = versions.maxBy { (_, frame) -> (frame as Sos).revision }
        val sos = frame as Sos
        OwnReport(
            sos = sos,
            place = if (sos.placeTextFollows) places[sos.incidentId to sos.revision].orEmpty() else "",
            sentAt = row.receivedAt,
            relayedAt = row.repeatedAt,
            earlierRelayed = row.repeatedAt == null && versions.any { it.first.repeatedAt != null },
            replies = replies.verified[sos.incidentId].orEmpty(),
            hasUnverifiedReply = sos.incidentId in replies.unverified,
        )
    }.sortedByDescending { it.sentAt }
}

/** How many SOS messages from other people this phone is passing on. It says nothing about what is in them. */
fun carrying(rows: List<FrameRow>, now: Long): Int =
    rows.filter { !it.own && now - it.receivedAt < REPEAT_FOR_MS }
        .mapNotNull { (Frame.decode(it.bytes) as? Sos)?.incidentId }.distinct().size

private fun places(frames: List<Pair<FrameRow, Frame>>): Map<Pair<Int, Int>, String> {
    val rejoiner = Rejoiner()
    return frames.mapNotNull { it.second as? Piece }.filter { it.type == PieceType.PLACE }
        .mapNotNull { piece ->
            rejoiner.add(piece)?.let(PlaceText::decode)?.let { (piece.incidentId to it.revision) to it.text }
        }.toMap()
}

/**
 * Checks every reply in the order it arrived, so an old sequence number replayed later is ignored.
 * Rejected and old replies are left out altogether.
 */
fun replies(frames: List<Pair<FrameRow, Frame>>, list: ResponderList?, nowMinutes: Int): Replies {
    val rejoiner = Rejoiner()
    val checker = ReplyChecker(list, nowMinutes)
    val newest = HashMap<Pair<Int, Int>, VerifiedReply>()
    val unverified = HashSet<Int>()
    frames.filter { (it.second as? Piece)?.type == PieceType.ACK }.sortedBy { it.first.receivedAt }.forEach { (row, frame) ->
        val piece = frame as Piece
        val ack = rejoiner.add(piece)?.let { Ack.decode(it, piece.incidentId) } ?: return@forEach
        val checked = checker.check(ack)
        when (checked.result) {
            ReplyResult.VERIFIED ->
                newest[ack.incidentId to ack.keyId] = VerifiedReply(ack, checked.responder!!.name, row.receivedAt)
            ReplyResult.UNVERIFIED -> unverified += ack.incidentId
            ReplyResult.REJECTED, ReplyResult.OLD -> Unit
        }
    }
    val verified = newest.values.groupBy { it.ack.incidentId }
        .mapValues { (_, replies) -> replies.sortedByDescending { it.receivedAt } }
    return Replies(verified, unverified)
}

class Outgoing(val incidentId: Int, val messages: List<ByteArray>)

/**
 * Turns [draft] into messages. With [updating], it becomes the next version of that SOS. The last
 * version is kept for "I am safe", so a further edit after that starts a new SOS.
 */
fun compose(
    draft: SosDraft,
    own: List<OwnReport>,
    updating: Int?,
    now: Long,
    random: Random = Random,
    location: Location? = null,
): Outgoing {
    val lastEdit = if (draft == SosDraft.SAFE) LAST_REVISION else LAST_REVISION - 1
    val previous = own.find { it.sos.incidentId == updating }?.sos?.takeIf { it.revision < lastEdit }
    if (previous != null) {
        return Outgoing(
            previous.incidentId,
            draft.messages(previous.incidentId, previous.senderTag, previous.revision + 1, previous.createdMinutes, location),
        )
    }
    val id = random.nextInt()
    val tag = own.firstOrNull()?.takeIf { !it.isOver(now) }?.sos?.senderTag ?: random.nextInt(0x10000)
    return Outgoing(id, draft.messages(id, tag, revision = 0, minutesSinceEpoch(Instant.ofEpochMilli(now)), location))
}

/** What holding the SOS button should do. A null [draft] means that the same request is already being sent. */
data class Hold(val draft: SosDraft?, val updating: Int?)

/** Adds Rescue to an open SOS, so that a frightened person holding again and again does not flood the mesh. */
fun hold(own: List<OwnReport>, now: Long): Hold {
    val open = own.firstOrNull { !it.isOver(now) && !it.isSafe } ?: return Hold(SosDraft.RESCUE, null)
    val draft = if (Need.RESCUE in open.sos.needs) null else open.draft.let { it.copy(needs = it.needs + Need.RESCUE) }
    return Hold(draft, open.sos.incidentId)
}

/**
 * Counts phones heard in the last five minutes. A phone is heard only while it passes a message on,
 * so zero does not mean that nobody is near.
 */
class NearbyPhones {
    private val lastHeard = HashMap<String, Long>()

    @Synchronized
    fun heard(address: String, atMs: Long) {
        lastHeard[address] = atMs
    }

    @Synchronized
    fun count(nowMs: Long): Int {
        lastHeard.values.removeIf { nowMs - it >= 5 * 60_000 }
        return lastHeard.size
    }
}
