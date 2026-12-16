package org.sanket.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.sanket.core.protocol.Flag
import org.sanket.core.protocol.Frame
import org.sanket.core.protocol.Need
import org.sanket.core.protocol.Sos
import org.sanket.core.protocol.Urgency
import java.io.File

/** The urgency table in docs/02-technical-design.md. */
class UrgencyRulesTest {
    private fun check(expected: Urgency, vararg needs: Need, flags: Set<Flag> = emptySet(), injured: Int = 0) =
        assertEquals(expected, urgencyOf(needs.toSet(), flags, injured), "${needs.toList()} $flags injured=$injured")

    // One test per row

    @Test
    fun `critical row`() {
        check(Urgency.CRITICAL, Need.RESCUE, injured = 1)
        check(Urgency.CRITICAL, Need.RESCUE, Need.MEDICAL, injured = 2)
    }

    @Test
    fun `high row`() {
        check(Urgency.HIGH, Need.RESCUE)
        check(Urgency.HIGH, Need.RESCUE, Need.MEDICAL)
        check(Urgency.HIGH, Need.MEDICAL, injured = 1)
        check(Urgency.HIGH, Need.FOOD, injured = 1)
        check(Urgency.HIGH, injured = 1)
    }

    @Test
    fun `moderate row`() {
        check(Urgency.MODERATE, Need.MEDICAL)
        check(Urgency.MODERATE, Need.WATER)
        check(Urgency.MODERATE, Need.FOOD, Need.WATER)
        check(Urgency.MODERATE)
    }

    @Test
    fun `low row`() {
        check(Urgency.LOW, Need.FOOD)
        check(Urgency.LOW, Need.SHELTER)
        check(Urgency.LOW, Need.OTHER)
        check(Urgency.LOW, Need.FOOD, Need.SHELTER)
        check(Urgency.LOW, Need.REPORTS_SAFE)
    }

    // One test per flag. Food alone is Low, so any rise comes from the flag.

    @Test fun `insulin is high`() = flag(Flag.INSULIN, Urgency.HIGH)
    @Test fun `oxygen is critical`() = flag(Flag.OXYGEN, Urgency.CRITICAL)
    @Test fun `severe bleeding is critical`() = flag(Flag.SEVERE_BLEEDING, Urgency.CRITICAL)
    @Test fun `pregnant is high`() = flag(Flag.PREGNANT, Urgency.HIGH)
    @Test fun `infant is moderate`() = flag(Flag.INFANT, Urgency.MODERATE)
    @Test fun `elderly is moderate`() = flag(Flag.ELDERLY, Urgency.MODERATE)
    @Test fun `mobility is moderate`() = flag(Flag.MOBILITY, Urgency.MODERATE)
    @Test fun `breathing or unconscious is critical`() = flag(Flag.BREATHING_OR_UNCONSCIOUS, Urgency.CRITICAL)

    private fun flag(flag: Flag, expected: Urgency) {
        check(expected, Need.FOOD, flags = setOf(flag))
        check(expected, flags = setOf(flag, Flag.INFANT))
    }

    @Test
    fun `reporting safe never lowers a request for help`() {
        check(Urgency.HIGH, Need.REPORTS_SAFE, Need.RESCUE)
        check(Urgency.MODERATE, Need.REPORTS_SAFE, Need.WATER)
        check(Urgency.CRITICAL, Need.REPORTS_SAFE, flags = setOf(Flag.SEVERE_BLEEDING))
    }

    @Test
    fun `adding a need, flag or injury never lowers urgency, except to say what is needed`() {
        val needSets = Need.entries.fold(listOf(emptySet<Need>())) { sets, need -> sets + sets.map { it + need } }
        val flagSets = Flag.entries.fold(listOf(emptySet<Flag>())) { sets, flag -> sets + sets.map { it + flag } }
        for (needs in needSets) for (flags in flagSets) for (injured in 0..1) {
            val before = urgencyOf(needs, flags, injured)
            if (needs.isNotEmpty()) Need.entries.forEach { assert(urgencyOf(needs + it, flags, injured) >= before) }
            Flag.entries.forEach { assert(urgencyOf(needs, flags + it, injured) >= before) }
            assert(urgencyOf(needs, flags, injured + 1) >= before)
        }
    }

    @Test
    fun `receivers ignore the urgency the sender claims`() {
        val lying = Sos(
            incidentId = 1, senderTag = 2, needs = setOf(Need.FOOD), urgency = Urgency.CRITICAL, createdMinutes = 0,
        )
        val received = Frame.decode(lying.encode()) as Sos
        assertEquals(Urgency.CRITICAL, received.urgency)
        assertEquals(Urgency.LOW, received.ruledUrgency)
    }

    @Test
    fun `rules agree with every labelled sentence`() {
        val rows = File("../docs/06-language-test-set.md").readLines()
            .filter { it.matches(Regex("""\| \d+ \|.*""")) }
            .map { line -> line.trim('|').split('|').map { it.trim() } }
        assertEquals(30, rows.size)
        rows.forEach { (number, _, needs, _, injured, flags, _, urgency) ->
            val needSet = if ("reports safe" in needs) setOf(Need.REPORTS_SAFE) else named<Need>(needs)
            val flagSet = if (flags == "none") emptySet() else named<Flag>(flags)
            val expected = if (urgency == "Safe") Urgency.LOW else Urgency.valueOf(urgency.uppercase())
            assertEquals(expected, urgencyOf(needSet, flagSet, injured.toInt()), "sentence $number")
        }
    }

    private inline fun <reified E : Enum<E>> named(list: String): Set<E> =
        list.split(", ").map { enumValueOf<E>(it.uppercase().replace(' ', '_')) }.toSet()

    private operator fun <T> List<T>.component6() = this[5]
    private operator fun <T> List<T>.component7() = this[6]
    private operator fun <T> List<T>.component8() = this[7]
}
