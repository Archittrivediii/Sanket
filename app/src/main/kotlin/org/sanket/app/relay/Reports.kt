package org.sanket.app.relay

import org.sanket.core.SosDraft
import org.sanket.core.protocol.Ack
import org.sanket.core.protocol.Frame
import org.sanket.core.protocol.Need
import org.sanket.core.protocol.Piece
import org.sanket.core.protocol.PieceType
import org.sanket.core.protocol.PlaceText
import org.sanket.core.protocol.Rejoiner
import org.sanket.core.protocol.Sos
import org.sanket.core.protocol.minutesSinceEpoch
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
 * @property hasUnverifiedReply a reply arrived that proves nothing. It must never change the status.
 */
class OwnReport(
    val sos: Sos,
    val place: String,
    val sentAt: Long,
    val relayedAt: Long?,
    val earlierRelayed: Boolean,
    val hasUnverifiedReply: Boolean,
) {
    val draft get() = SosDraft.of(sos, place)
    val isSafe get() = sos.needs == setOf(Need.REPORTS_SAFE)

    fun isOver(now: Long) = now - sentAt >= REPEAT_FOR_MS
}

/** This phone's own SOS messages, newest first. */
fun ownReports(rows: List<FrameRow>): List<OwnReport> {
    val frames = rows.mapNotNull { row -> Frame.decode(row.bytes)?.let { row to it } }
    val places = places(frames.filter { it.first.own })
    val replied = repliedTo(frames.filter { !it.first.own })
    return frames.filter { it.first.own && it.second is Sos }.groupBy { it.second.incidentId }.values.map { versions ->
        val (row, frame) = versions.maxBy { (_, frame) -> (frame as Sos).revision }
        val sos = frame as Sos
        OwnReport(
            sos = sos,
            place = if (sos.placeTextFollows) places[sos.incidentId to sos.revision].orEmpty() else "",
            sentAt = row.receivedAt,
            relayedAt = row.repeatedAt,
            earlierRelayed = row.repeatedAt == null && versions.any { it.first.repeatedAt != null },
            hasUnverifiedReply = sos.incidentId in replied,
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

// No responder can be enrolled until T11, so every reply is unverified for now.
private fun repliedTo(frames: List<Pair<FrameRow, Frame>>): Set<Int> {
    val rejoiner = Rejoiner()
    return frames.mapNotNull { it.second as? Piece }.filter { it.type == PieceType.ACK }
        .mapNotNull { piece -> rejoiner.add(piece)?.let { Ack.decode(it, piece.incidentId) }?.incidentId }.toSet()
}

class Outgoing(val incidentId: Int, val messages: List<ByteArray>)

/**
 * Turns [draft] into messages. With [updating], it becomes the next version of that SOS. The last
 * version is kept for "I am safe", so a further edit after that starts a new SOS.
 */
fun compose(draft: SosDraft, own: List<OwnReport>, updating: Int?, now: Long, random: Random = Random): Outgoing {
    val lastEdit = if (draft == SosDraft.SAFE) LAST_REVISION else LAST_REVISION - 1
    val previous = own.find { it.sos.incidentId == updating }?.sos?.takeIf { it.revision < lastEdit }
    if (previous != null) {
        return Outgoing(
            previous.incidentId,
            draft.messages(previous.incidentId, previous.senderTag, previous.revision + 1, previous.createdMinutes),
        )
    }
    val id = random.nextInt()
    val tag = own.firstOrNull()?.takeIf { !it.isOver(now) }?.sos?.senderTag ?: random.nextInt(0x10000)
    return Outgoing(id, draft.messages(id, tag, revision = 0, minutesSinceEpoch(Instant.ofEpochMilli(now))))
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
