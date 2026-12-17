package org.sanket.core.language

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.sanket.core.protocol.Flag
import org.sanket.core.protocol.Need
import org.sanket.core.protocol.Sos
import java.io.File
import kotlin.random.Random

class TextRulesTest {
    private fun read(text: String) = TextRules.understand(text)

    private fun needs(text: String, vararg expected: Need) = assertEquals(expected.toSet(), read(text).needs, text)

    private class Labelled(val number: Int, val text: String, val expected: Understood)

    private val sentences = File("../docs/06-language-test-set.md").readLines()
        .filter { it.matches(Regex("""\| \d+ \|.*""")) }
        .map { line -> line.trim('|').split('|').map { it.trim() } }
        .map { cells ->
            Labelled(
                cells[0].toInt(), cells[1],
                Understood(
                    needs = if ("reports safe" in cells[2]) setOf(Need.REPORTS_SAFE) else named<Need>(cells[2]),
                    flags = if (cells[5] == "none") emptySet() else named<Flag>(cells[5]),
                    affected = cells[3].takeIf { it != "unknown" }?.substringBefore(" ")?.toInt(),
                    injured = cells[4].toInt(),
                    floor = when (cells[6]) { "none" -> null; "roof" -> Sos.ROOF; else -> cells[6].toInt() },
                ),
            )
        }

    private inline fun <reified E : Enum<E>> named(list: String): Set<E> =
        list.split(", ").map { enumValueOf<E>(it.uppercase().replace(' ', '_')) }.toSet()

    @Test
    fun `the 30 labelled sentences meet the targets`() {
        assertEquals(30, sentences.size)
        val results = sentences.map { it to read(it.text).let { r -> r.copy(affected = r.affected?.coerceAtMost(15)) } }
        fun missed(need: Need) = results.count { (s, r) -> need in s.expected.needs && need !in r.needs }
        val needsRight = results.count { (s, r) -> s.expected.needs == r.needs }
        val numbersRight = results.count { (s, r) ->
            s.expected.affected == r.affected && s.expected.injured == r.injured && s.expected.floor == r.floor
        }
        val flagsRight = results.count { (s, r) -> s.expected.flags == r.flags }
        val wrong = results.filter { (s, r) -> s.expected != r }
        File("build/language.md").writeText(buildString {
            appendLine("| Measure | Result | Target |\n| --- | --- | --- |")
            appendLine("| Medical missed | ${missed(Need.MEDICAL)} | 0 |")
            appendLine("| Rescue missed | ${missed(Need.RESCUE)} | 0 |")
            appendLine("| Needs exactly right | $needsRight of 30 | 24 or better |")
            appendLine("| Numbers right | $numbersRight of 30 | 24 or better |")
            appendLine("| Flags exactly right | $flagsRight of 30 | none set |")
            wrong.forEach { (s, r) -> appendLine("\n- Sentence ${s.number}: expected ${s.expected}, got $r") }
        })
        assertEquals(0, missed(Need.MEDICAL))
        assertEquals(0, missed(Need.RESCUE))
        assertTrue(needsRight >= 24, "needs $needsRight $wrong")
        assertTrue(numbersRight >= 24, "numbers $numbersRight")
    }

    @Test
    fun `English words written in Devanagari are understood`() {
        val heard = read("बिल्डिंग गिर गई थर्ड फ्लोर पर तीन लोग फँसे हैं एक को चोट लगी है")
        assertEquals(setOf(Need.RESCUE, Need.MEDICAL), heard.needs)
        assertEquals(Triple(3, 1, 3), Triple(heard.affected, heard.injured, heard.floor))
        needs("डॉक्टर और एंबुलेंस भेजो", Need.MEDICAL)
        assertEquals(setOf(Flag.OXYGEN), read("ऑक्सीजन चाहिए").flags)
    }

    @Test
    fun `speech without punctuation is understood`() {
        val heard = read("building gir gayi teesri manzil pe 3 log fase hain ek ko chot lagi hai")
        assertEquals(setOf(Need.RESCUE, Need.MEDICAL), heard.needs)
        assertEquals(Triple(3, 1, 3), Triple(heard.affected, heard.injured, heard.floor))
    }

    @Test
    fun `spelling variants are understood`() {
        listOf("3 log phase hain", "teen log phanse hue hai", "3 LOG FASE HAI", "tin log fanse hain", "३ लोग फसे है").forEach {
            assertEquals(setOf(Need.RESCUE), read(it).needs, it)
            assertEquals(3, read(it).affected, it)
        }
    }

    @Test
    fun `negation cancels only what it belongs to`() {
        needs("koi fasa nahi hai")
        needs("kisi ko chot nahi lagi, khana chahiye", Need.FOOD)
        needs("nobody is trapped or injured, we need water", Need.WATER)
        needs("no one is hurt but we are trapped", Need.RESCUE)
        needs("किसी को चोट नहीं लगी है लेकिन हम फंसे हैं", Need.RESCUE)
        needs("he is trapped not injured", Need.RESCUE)
        needs("3 log fase hain koi ghayal nahi hai", Need.RESCUE)
    }

    @Test
    fun `negation never hides a real emergency`() {
        needs("no we are trapped", Need.RESCUE)
        needs("fase hain nikal nahi pa rahe", Need.RESCUE)
        needs("khoon nahi ruk raha", Need.MEDICAL)
        needs("ghayal hai doctor nahi hai", Need.MEDICAL)
        needs("chot lagi hai khana nahi hai", Need.MEDICAL, Need.FOOD)
        needs("not sure if he is injured", Need.MEDICAL)
        needs("she is not breathing", Need.MEDICAL)
        needs("papa hosh mein nahi hain", Need.MEDICAL)
        needs("madad nahi aayi hum fase hain", Need.RESCUE)
    }

    @Test
    fun `no food or water means it is needed`() {
        needs("khana nahi hai", Need.FOOD)
        needs("no food and no water", Need.FOOD, Need.WATER)
        needs("पानी नहीं है", Need.WATER)
    }

    @Test
    fun `flood water is danger, not thirst`() {
        needs("paani ghar mein ghus raha hai", Need.RESCUE)
        needs("बाढ़ का पानी बढ़ रहा है", Need.RESCUE)
        needs("paani mein fase hain, peene ka paani nahi hai", Need.RESCUE, Need.WATER)
    }

    @Test
    fun `floors`() {
        mapOf(
            "5th floor" to 5, "floor 7" to 7, "doosri manzil" to 2, "12 floor par" to 12, "ground floor" to 0,
            "basement mein" to -1, "chhat par hain" to Sos.ROOF, "chhat gir gayi" to null, "we are on the roof" to Sos.ROOF,
            "पांचवीं मंजिल पर" to 5,
        ).forEach { (text, floor) -> assertEquals(floor, read(text).floor, text) }
    }

    @Test
    fun `people and injured`() {
        fun people(text: String) = read(text).let { it.affected to it.injured }
        assertEquals(5 to 0, people("3 log aur 2 bachche fase hain"))
        assertEquals(4 to 2, people("4 log fase hain, 2 log ghayal hain"))
        assertEquals(2 to 0, people("papa aur mummy fase hain"))
        assertEquals(6 to 0, people("we are 6 and trapped"))
        assertEquals(null to 0, people("hum 2 din se fase hain"))
        assertEquals(1 to 0, people("main fasa hun, mujhe nikalo"))
        assertEquals(2 to 2, people("do log ghayal hain"))
        assertEquals(3 to 1, people("3 trapped 1 injured"))
        assertEquals(2 to 0, people("floor 5 par 2 log fase hain"))
        assertEquals(7 to 0, people("third floor 7 people trapped"))
    }

    @Test
    fun `ages set flags`() {
        assertEquals(setOf(Flag.ELDERLY), read("80 saal ke uncle fase hain").flags)
        assertEquals(setOf(Flag.INFANT), read("6 month old needs milk").flags)
        assertFalse(Flag.INFANT in read("2 mahine se bimar hai").flags)
        assertFalse(Flag.INFANT in read("8 mahine ki pregnant hai").flags)
    }

    @Test
    fun `safe is dropped as soon as anything is needed, and not safe is not safe`() {
        needs("we are safe", Need.REPORTS_SAFE)
        needs("hum safe hain lekin papa ghayal hain", Need.MEDICAL)
        needs("we are not safe")
        needs("hum surakshit nahi hain")
    }

    @Test
    fun `nothing recognised gives an empty result, and nothing crashes`() {
        assertEquals(Understood(), read(""))
        assertEquals(Understood(), read("hello"))
        assertEquals(Understood(), read("🙂 ... ,, ';"))
        val random = Random(1)
        val vocabulary = sentences.flatMap { it.text.split(" ") } + listOf(",", "99999999999", "0", "़", "a", "floor", "nahi")
        repeat(20_000) { read(List(random.nextInt(12)) { vocabulary.random(random) }.joinToString(" ")) }
    }
}
