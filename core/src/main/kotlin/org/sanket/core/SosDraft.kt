package org.sanket.core

import org.sanket.core.language.TextRules
import org.sanket.core.protocol.Flag
import org.sanket.core.protocol.Location
import org.sanket.core.protocol.Need
import org.sanket.core.protocol.PlaceText
import org.sanket.core.protocol.Sos

private const val MOST_PEOPLE = 15 // the message holds no more; it means "15 or more"

/**
 * What the person checks and edits before sending. Every part is optional.
 *
 * @property affected null = unknown
 * @property floor null = unknown; [Sos.ROOF] = roof
 */
data class SosDraft(
    val needs: Set<Need> = emptySet(),
    val flags: Set<Flag> = emptySet(),
    val affected: Int? = null,
    val injured: Int = 0,
    val floor: Int? = null,
    val place: String = "",
) {
    fun withAffected(people: Int?) = copy(affected = people?.coerceIn(maxOf(1, injured), MOST_PEOPLE))

    fun withInjured(people: Int): SosDraft {
        val hurt = people.coerceIn(0, MOST_PEOPLE)
        return copy(injured = hurt, affected = affected?.coerceAtLeast(hurt))
    }

    /**
     * The SOS first, then any place text. Anything that does not fit is shortened, never refused.
     * [location] is the phone's position, if it has one; the SOS never waits for it.
     */
    fun messages(
        incidentId: Int,
        senderTag: Int,
        revision: Int,
        createdMinutes: Int,
        location: Location? = null,
    ): List<ByteArray> {
        val placeText = PlaceText.limited(revision, place)
        val sos = Sos(
            incidentId = incidentId,
            senderTag = senderTag,
            needs = needs,
            flags = flags,
            placeTextFollows = placeText != null,
            affected = affected,
            injured = injured,
            urgency = urgencyOf(needs, flags, injured),
            revision = revision,
            floor = floor,
            location = location,
            createdMinutes = createdMinutes,
        )
        return listOf(sos.encode()) + placeText?.toPieces(incidentId).orEmpty()
    }

    companion object {
        /** Sent by holding the SOS button, with nothing typed. */
        val RESCUE = SosDraft(setOf(Need.RESCUE))

        val SAFE = SosDraft(setOf(Need.REPORTS_SAFE))

        fun from(text: String): SosDraft = TextRules.understand(text).let {
            SosDraft(it.needs, it.flags, it.affected, it.injured, it.floor)
        }

        fun of(sos: Sos, place: String) =
            SosDraft(sos.needs, sos.flags, sos.affected, sos.injured, sos.floor, place)
    }
}
