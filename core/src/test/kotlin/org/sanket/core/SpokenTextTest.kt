package org.sanket.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.sanket.core.protocol.Flag
import org.sanket.core.protocol.Need

/**
 * Text as on-device recognisers return it: no punctuation, and the Hindi (hi-IN) recogniser writes
 * Hinglish in Devanagari, English words included. See T14 in docs/04-build-plan.md.
 */
class SpokenTextTest {
    private fun heard(text: String) = SosDraft.from(text).let { listOf(it.needs, it.affected, it.injured, it.floor) }

    @Test
    fun `Hindi recogniser output for the demo sentence`() {
        assertEquals(
            listOf(setOf(Need.RESCUE, Need.MEDICAL), 3, 1, 3),
            heard("बिल्डिंग गिर गई तीसरी मंजिल पे तीन लोग फंसे हैं एक को चोट लगी है"),
        )
    }

    @Test
    fun `Hindi recogniser output with English words and digits`() {
        assertEquals(
            listOf(setOf(Need.RESCUE, Need.MEDICAL), 3, 1, 3),
            heard("बिल्डिंग गिर गई 3 फ्लोर पर 3 लोग फंसे हैं 1 इंजर्ड है"),
        )
    }

    @Test
    fun `English recogniser output with no punctuation`() {
        assertEquals(
            listOf(setOf(Need.RESCUE, Need.MEDICAL), 4, 2, 2),
            heard("the building collapsed we are four people stuck on the second floor two are injured"),
        )
    }

    @Test
    fun `spoken negation still works`() {
        assertEquals(emptySet<Need>(), SosDraft.from("कोई फंसा नहीं है सब ठीक हैं").needs - Need.REPORTS_SAFE)
    }

    @Test
    fun `spoken health words become flags`() {
        val draft = SosDraft.from("मेरी मां को ऑक्सीजन चाहिए और बहुत ब्लीडिंग हो रही है")
        assertEquals(setOf(Flag.OXYGEN, Flag.SEVERE_BLEEDING), draft.flags)
    }
}
