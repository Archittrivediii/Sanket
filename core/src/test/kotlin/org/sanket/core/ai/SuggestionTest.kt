package org.sanket.core.ai

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.sanket.core.SosDraft
import org.sanket.core.protocol.Flag
import org.sanket.core.protocol.Need

class SuggestionTest {
    private val example = """{"needs":["rescue","medical"],"affected":3,"injured":1,"flags":[],"floor":3,"place":null}"""

    @Test
    fun `the documented example is read exactly`() {
        val ai = AiReply.parse(example)!!
        assertEquals(setOf(Need.RESCUE, Need.MEDICAL), ai.needs)
        assertEquals(3, ai.affected)
        assertEquals(1, ai.injured)
        assertEquals(emptySet<Flag>(), ai.flags)
        assertEquals(3, ai.floor)
        assertNull(ai.place)
    }

    @Test
    fun `code fences and spaces around the JSON are allowed`() {
        val fenced = "```json\n{ \"needs\" : [\"water\"], \"affected\": null, \"injured\": 0, \"flags\": [\"elderly\", \"oxygen\"], \"floor\": null, \"place\": \"Shiv Mandir\" }\n```"
        val ai = AiReply.parse(fenced)!!
        assertEquals(setOf(Need.WATER), ai.needs)
        assertEquals(setOf(Flag.ELDERLY, Flag.OXYGEN), ai.flags)
        assertEquals("Shiv Mandir", ai.place)
    }

    @Test
    fun `anything that is not exactly the format is dropped`() {
        val bad = listOf(
            "",
            "Sure! Here is the JSON: $example",
            "{}",
            example.dropLast(1) + ""","urgency":"critical"}""", // AI may never set urgency
            example.replace("\"rescue\"", "2"), // not a name at all
            example.replace("\"affected\":3", "\"affected\":\"3\""), // wrong type
            example.replace("\"affected\":3", "\"affected\":-1"),
            example.replace("\"injured\":1", "\"injured\":500"),
            example.replace("\"floor\":3", "\"floor\":3.5"),
            example.replace("\"place\":null", "\"place\":\"${"x".repeat(200)}\""),
            "$example $example",
            """{"needs":["rescue","medical"],"affected":3,"injured":1,"flags":[],"floor":3,"place":null,}""",
        )
        bad.forEach { assertNull(AiReply.parse(it), it) }
    }

    @Test
    fun `a place that is the whole message copied back is not suggested`() {
        val text = "papa ko insulin chahiye do din se nahi mili"
        val copied = AiReply(emptySet(), null, 0, emptySet(), null, text)
        assertNull(Suggestions.from(SosDraft(), copied, text).place)
        val real = copied.copy(place = "school ke paas")
        assertEquals("school ke paas", Suggestions.from(SosDraft(), real, "nani ko saans nahi aa rahi, hum school ke paas hain").place)
    }

    @Test
    fun `an answer with no place still gives its other suggestions`() {
        // Found on 19 December: a null place made the whole set of suggestions fail.
        val ai = AiReply(setOf(Need.WATER), 2, 1, setOf(Flag.INFANT), null, null)
        val suggested = Suggestions.from(SosDraft(), ai, "paani nahi hai, chhota bachcha hai")
        assertEquals(setOf(Need.WATER), suggested.needs)
        assertEquals(setOf(Flag.INFANT), suggested.flags)
        assertNull(suggested.place)
    }

    @Test
    fun `a place given as a list of words is read as one place`() {
        val ai = AiReply.parse("""{"needs":["medical"],"affected":1,"injured":1,"flags":[],"place":["post office"]}""")!!
        assertEquals("post office", ai.place)
        assertNull(AiReply.parse("""{"needs":[],"place":[3]}"""))
    }

    @Test
    fun `a missing key means nothing to suggest`() {
        val ai = AiReply.parse("""{"needs":["food"],"affected":12,"flags":[],"floor":null}""")!!
        assertEquals(setOf(Need.FOOD), ai.needs)
        assertEquals(0, ai.injured)
        assertNull(ai.place)
    }

    @Test
    fun `unknown names in a list are skipped, and safe is never taken from the AI`() {
        val ai = AiReply.parse(
            example.replace("\"rescue\",\"medical\"", "\"safe\",\"helicopter\",\"Medical\"")
                .replace("\"flags\":[]", "\"flags\":[\"water\",\"broken\",\"elderly\"]"),
        )!!
        assertEquals(setOf(Need.MEDICAL), ai.needs)
        assertEquals(setOf(Flag.ELDERLY), ai.flags)
    }

    @Test
    fun `the AI only suggests what the rules and the person do not already have`() {
        val rules = SosDraft(setOf(Need.RESCUE), setOf(Flag.ELDERLY), affected = 3, injured = 0, floor = null, place = "")
        val ai = AiReply(
            needs = setOf(Need.RESCUE, Need.WATER),
            affected = 5, // the rules already found 3: never changed
            injured = 2,
            flags = setOf(Flag.ELDERLY, Flag.INSULIN),
            floor = 2,
            place = "Near the school",
        )
        val suggested = Suggestions.from(rules, ai)
        assertEquals(setOf(Need.WATER), suggested.needs)
        assertEquals(setOf(Flag.INSULIN), suggested.flags)
        assertNull(suggested.affected)
        assertEquals(2, suggested.injured)
        assertNull(suggested.floor) // never suggested: the model makes floors up
        assertEquals("Near the school", suggested.place)
    }

    @Test
    fun `suggestions are added only when the person taps them, and never remove anything`() {
        val rules = SosDraft(setOf(Need.RESCUE), affected = 3, injured = 1)
        val suggested = Suggestions(needs = setOf(Need.WATER), flags = setOf(Flag.INFANT), injured = null, affected = null, floor = 4, place = null)
        val accepted = suggested.acceptNeed(rules, Need.WATER).let { suggested.acceptFloor(it) }
        assertEquals(setOf(Need.RESCUE, Need.WATER), accepted.needs)
        assertEquals(3, accepted.affected)
        assertEquals(1, accepted.injured)
        assertEquals(4, accepted.floor)
        assertTrue(Suggestions.from(rules, AiReply(emptySet(), null, 0, emptySet(), null, null)).isEmpty)
    }

    @Test
    fun `a suggested injured count never makes people fewer than the injured`() {
        val rules = SosDraft(setOf(Need.RESCUE), affected = 2, injured = 0)
        val suggested = Suggestions.from(rules, AiReply(emptySet(), null, 4, emptySet(), null, null))
        val accepted = suggested.acceptInjured(rules)
        assertEquals(4, accepted.injured)
        assertTrue(accepted.affected!! >= 4)
    }

    @Test
    fun `the prompt holds the person's words and the exact format`() {
        val prompt = Prompt.build("teesri manzil pe 3 log")
        assertTrue("teesri manzil pe 3 log" in prompt)
        assertTrue("\"needs\"" in prompt && "\"place\"" in prompt)
    }
}
