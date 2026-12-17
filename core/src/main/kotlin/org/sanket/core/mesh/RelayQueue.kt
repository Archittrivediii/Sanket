package org.sanket.core.mesh

import org.sanket.core.protocol.Ack
import org.sanket.core.protocol.Frame
import org.sanket.core.protocol.Hops
import org.sanket.core.protocol.Piece
import org.sanket.core.protocol.PieceType
import org.sanket.core.protocol.Sos
import org.sanket.core.protocol.withHops
import org.sanket.core.ruledUrgency
import kotlin.random.Random

private const val SECOND = 1000L
private const val MINUTE = 60 * SECOND
private const val HOUR = 60 * MINUTE

private const val REPEAT_FOR = 24 * HOUR
internal const val REMEMBER_FOR = 9 * 24 * HOUR // longer than eight phones could each repeat it
private const val RETRY_AFTER = 5 * SECOND
private const val ENOUGH_OTHERS = 3
private const val OPEN_INCIDENTS_PER_TAG = 3

private fun repeatEvery(age: Long) = when {
    age < 2 * MINUTE -> 10 * SECOND
    age < 30 * MINUTE -> 30 * SECOND
    age < 6 * HOUR -> 2 * MINUTE
    else -> 10 * MINUTE
}

/** What the radio should do now. */
sealed interface Turn {
    class Send internal constructor(val bytes: ByteArray, internal val key: String) : Turn

    /** Nothing to send until [untilMs], or until a new message arrives if null. */
    data class Wait(val untilMs: Long?) : Turn
}

/**
 * @property frame as this phone stores it, with one more hop taken
 * @property bytes the same, encoded
 * @property isChanged true if it is new or its hop count went up, so it needs saving
 */
class Heard(
    val frame: Frame,
    val bytes: ByteArray,
    val isNew: Boolean,
    val isOwn: Boolean,
    val isChanged: Boolean = isNew,
)

/**
 * Decides what to repeat and when, by the rules in docs/03-message-protocol.md. It has no clock of
 * its own: times are milliseconds on any steady clock.
 *
 * It only orders and repeats messages. Showing reports is separate, so nothing here hides one.
 */
class RelayQueue(private val random: Random, private val maxMessages: Int = 10_000) {
    private class Entry(var frame: Frame, var bytes: ByteArray, val own: Boolean, val since: Long, var nextAt: Long) {
        var lastSentAt: Long? = null
        var skippedLast = false
        val othersHeard = HashSet<String>()

        val isReply get() = (frame as? Piece)?.type == PieceType.ACK
        val sos get() = frame as? Sos
        val waitingSince get() = lastSentAt ?: since
    }

    private val entries = LinkedHashMap<String, Entry>()
    private val resolved = HashMap<Int, Ack>()
    private var turns = 0
    private var lastWasReply = false

    /** Adds a message that this phone created. */
    @Synchronized
    fun originate(bytes: ByteArray, nowMs: Long) {
        val frame = requireNotNull(Frame.decode(bytes)) { "Not a valid message" }
        add(messageKey(bytes), Entry(frame, bytes, own = true, since = nowMs, nextAt = nowMs + pause()))
    }

    /** Puts back a message saved before a restart. It keeps its age, so it still expires on time. */
    @Synchronized
    fun restore(stored: StoredFrame, nowMs: Long): Frame? {
        val frame = Frame.decode(stored.bytes) ?: return null
        val since = nowMs - stored.ageMs.coerceAtLeast(0)
        add(messageKey(stored.bytes), Entry(frame, stored.bytes, stored.own, since, nextAt = nowMs + pause()))
        return frame
    }

    /** Handles one copy heard. Returns null if it is not a valid message. */
    @Synchronized
    fun receive(bytes: ByteArray, address: String, nowMs: Long): Heard? {
        val hopsLeft = ((Frame.decode(bytes) ?: return null).hops.left - 1).coerceAtLeast(0)
        val key = messageKey(bytes)
        val known = entries[key]
        if (known == null) {
            val stored = bytes.withHops(Hops(hopsLeft))
            val entry = Entry(Frame.decode(stored)!!, stored, own = false, since = nowMs, nextAt = nowMs + pause())
            add(key, entry)
            return Heard(entry.frame, stored, isNew = true, isOwn = false)
        }
        known.othersHeard += address
        val moreHops = hopsLeft > known.frame.hops.left
        if (moreHops) {
            if (known.frame.hops.left == 0) known.nextAt = nowMs + pause()
            known.bytes = known.bytes.withHops(Hops(hopsLeft))
            known.frame = Frame.decode(known.bytes)!!
        }
        return Heard(known.frame, known.bytes, isNew = false, isOwn = known.own, isChanged = moreHops)
    }

    /**
     * Call only with a "resolved" reply whose signature has been verified. It stops repeats of the
     * SOS revisions that the responder saw, once the reply itself has been passed on.
     */
    @Synchronized
    fun resolved(verified: Ack) {
        val previous = resolved[verified.incidentId]
        if (previous == null || verified.revision >= previous.revision) resolved[verified.incidentId] = verified
    }

    /** Chooses the next message and counts it as sent. */
    @Synchronized
    fun next(nowMs: Long): Turn {
        entries.values.removeIf { nowMs - it.since >= REMEMBER_FOR }
        val finished = finishedIncidents()
        val active = entries.filterValues {
            it.frame.hops.left > 0 && nowMs - it.since < REPEAT_FOR && !isFinished(it, finished)
        }
        active.values.filter { it.nextAt <= nowMs && it.othersHeard.size >= ENOUGH_OTHERS && !it.skippedLast }
            .forEach {
                it.skippedLast = true
                schedule(it, nowMs)
            }
        val due = active.filterValues { it.nextAt <= nowMs }
        if (due.isEmpty()) return Turn.Wait(active.values.minOfOrNull { it.nextAt })

        val (key, entry) = choose(due)
        turns++
        lastWasReply = entry.isReply
        entry.lastSentAt = nowMs
        entry.skippedLast = false
        schedule(entry, nowMs)
        return Turn.Send(entry.bytes, key)
    }

    /** Puts back a message that the radio could not send. */
    @Synchronized
    fun failed(turn: Turn.Send, nowMs: Long) {
        entries[turn.key]?.nextAt = nowMs + RETRY_AFTER
    }

    private fun choose(due: Map<String, Entry>): Map.Entry<String, Entry> {
        val excess = excessIncidents()
        fun isExcess(entry: Entry) = !entry.own && when (val frame = entry.frame) {
            is Sos -> (frame.senderTag to frame.incidentId) in excess
            is Piece -> false
        }
        if (turns % 4 == 3) {
            return due.entries.minWith(compareBy({ isExcess(it.value) }, { it.value.waitingSince }))
        }

        val sosWaiting = due.values.any { it.sos != null && !isExcess(it) }
        val replies = due.filterValues { it.isReply }
        if (replies.isNotEmpty() && !(lastWasReply && sosWaiting)) return replies.entries.minBy { it.value.waitingSince }

        val newest = HashMap<Pair<Int, Int>, Int>()
        entries.values.mapNotNull { it.sos }.forEach { newest.merge(it.senderTag to it.incidentId, it.revision, ::maxOf) }
        fun rank(entry: Entry): Int {
            val sos = entry.sos ?: return 2 // place text
            return when {
                isExcess(entry) -> 3
                sos.revision < newest.getValue(sos.senderTag to sos.incidentId) -> 1
                else -> 0
            }
        }
        return due.filterValues { !it.isReply }.entries.minWith(
            compareBy(
                { rank(it.value) },
                { -(it.value.sos?.ruledUrgency?.ordinal ?: 0) },
                { it.value.waitingSince },
            ),
        )
    }

    /** Incidents beyond the first few from one sender tag. They go last, but are never dropped for it. */
    private fun excessIncidents(): Set<Pair<Int, Int>> =
        entries.values.mapNotNull { it.sos }
            .map { it.senderTag to it.incidentId }.distinct()
            .groupBy { it.first }.values
            .flatMap { it.drop(OPEN_INCIDENTS_PER_TAG) }.toSet()

    /** Resolved incidents whose reply has been passed on, except disputed ones: the reply does not say which was seen. */
    private fun finishedIncidents(): Map<Int, Int> = resolved.filterKeys { id ->
        val reports = entries.values.mapNotNull { it.sos }.filter { it.incidentId == id }
        val disputed = reports.distinctBy { it.senderTag }.size > 1 || reports.distinctBy { it.revision }.size < reports.size
        val unsentReply = entries.values.any {
            it.isReply && it.frame.incidentId == id && it.lastSentAt == null && it.frame.hops.left > 0
        }
        !disputed && !unsentReply
    }.mapValues { it.value.revision }

    private fun isFinished(entry: Entry, finished: Map<Int, Int>): Boolean {
        val seen = finished[entry.frame.incidentId] ?: return false
        return when (val frame = entry.frame) {
            is Sos -> frame.revision <= seen
            is Piece -> frame.type == PieceType.PLACE && entries.values.none {
                it.sos?.incidentId == frame.incidentId && it.sos!!.revision > seen
            }
        }
    }

    private fun add(key: String, entry: Entry) {
        if (key in entries) return
        entries[key] = entry
        if (entries.size > maxMessages) {
            val excess = excessIncidents()
            val least = entries.entries.filter { it.value !== entry && !it.value.own }.minWithOrNull(
                compareBy(
                    { (key, old) -> // finished first, then floods, then pieces, then SOS
                        val sos = old.sos
                        when {
                            entry.since - old.since >= REPEAT_FOR -> 0
                            sos == null -> 2
                            (sos.senderTag to sos.incidentId) in excess -> 1
                            else -> 3
                        }
                    },
                    { it.value.since },
                ),
            )
            least?.let { entries.remove(it.key) }
        }
    }

    private fun schedule(entry: Entry, nowMs: Long) {
        entry.othersHeard.clear()
        entry.nextAt = nowMs + repeatEvery(nowMs - entry.since) + pause()
    }

    private fun pause() = random.nextLong(100, 501)
}
