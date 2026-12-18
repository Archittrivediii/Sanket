package org.sanket.core.responder

import org.sanket.core.protocol.Flag
import org.sanket.core.protocol.Frame
import org.sanket.core.protocol.Hops
import org.sanket.core.protocol.Need
import org.sanket.core.protocol.Piece
import org.sanket.core.protocol.PieceType
import org.sanket.core.protocol.PlaceText
import org.sanket.core.protocol.Rejoiner
import org.sanket.core.protocol.Sos
import org.sanket.core.protocol.Urgency
import org.sanket.core.ruledUrgency

/** A message as this phone received it. [receivedAt] is this phone's time, in milliseconds. */
class Heard(val frame: Frame, val receivedAt: Long)

/**
 * One SOS as a responder sees it.
 *
 * @property sos the newest revision; if versions conflict, the first one heard of it
 * @property firstHeard when this phone first heard any version
 * @property conflicting another sender tag, or other contents in the same revision, used this incident ID.
 *   Both are kept; neither is trusted over the other.
 */
class Incident(val sos: Sos, val place: String, val firstHeard: Long, val conflicting: Boolean) {
    /** Always from the contents. The sender's claim is ignored. */
    val urgency: Urgency get() = sos.ruledUrgency
}

private val MEDICAL_FLAGS = setOf(
    Flag.INSULIN, Flag.OXYGEN, Flag.SEVERE_BLEEDING, Flag.PREGNANT, Flag.BREATHING_OR_UNCONSCIOUS,
)

/** A responder's own choice of what to look at. It filters the view only; nothing is deleted. */
enum class Team {
    ALL, RESCUE, MEDICAL, WATER, FOOD, SHELTER;

    fun wants(sos: Sos) = when (this) {
        ALL -> true
        RESCUE -> Need.RESCUE in sos.needs
        MEDICAL -> Need.MEDICAL in sos.needs || sos.injured > 0 || sos.flags.any { it in MEDICAL_FLAGS }
        WATER -> Need.WATER in sos.needs
        FOOD -> Need.FOOD in sos.needs
        SHELTER -> Need.SHELTER in sos.needs
    }
}

/** Every SOS in [heard], most urgent first and, within a level, the longest waiting first. */
fun incidents(heard: List<Heard>): List<Incident> {
    val inOrder = heard.sortedBy { it.receivedAt }
    val places = places(inOrder)
    return inOrder.filter { it.frame is Sos }.groupBy { it.frame.incidentId }.values.map { copies ->
        val versions = copies.map { it.frame as Sos }
        val newest = versions.maxOf { it.revision }
        val shown = versions.first { it.revision == newest }
        val contents = versions.filter { it.revision == newest }.map { it.copy(hops = Hops()).encode().toList() }.toSet()
        Incident(
            sos = shown,
            place = if (shown.placeTextFollows) places[shown.incidentId to newest].orEmpty() else "",
            firstHeard = copies.first().receivedAt,
            conflicting = contents.size > 1 || versions.map { it.senderTag }.toSet().size > 1,
        )
    }.sortedWith(compareByDescending<Incident> { it.urgency }.thenBy { it.firstHeard })
}

/** The first place text heard for each incident and revision. */
private fun places(heard: List<Heard>): Map<Pair<Int, Int>, String> {
    val rejoiner = Rejoiner()
    val places = HashMap<Pair<Int, Int>, String>()
    heard.mapNotNull { it.frame as? Piece }.filter { it.type == PieceType.PLACE }.forEach { piece ->
        val place = rejoiner.add(piece)?.let(PlaceText::decode) ?: return@forEach
        places.putIfAbsent(piece.incidentId to place.revision, place.text)
    }
    return places
}
