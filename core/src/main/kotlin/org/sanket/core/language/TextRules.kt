package org.sanket.core.language

import org.sanket.core.protocol.Flag
import org.sanket.core.protocol.Need
import org.sanket.core.protocol.Sos

/**
 * What the rules found in a sentence. The person checks and edits it before anything is sent.
 *
 * @property affected null = not stated
 * @property floor null = not stated; [Sos.ROOF] = roof
 */
data class Understood(
    val needs: Set<Need> = emptySet(),
    val flags: Set<Flag> = emptySet(),
    val affected: Int? = null,
    val injured: Int = 0,
    val floor: Int? = null,
)

/** Finds needs, people and floor in English, Hinglish or Hindi text, with fixed rules and no AI. */
object TextRules {
    fun understand(text: String): Understood = Reading(tokens(text.take(MAX_LENGTH))).result()

    private const val MAX_LENGTH = 1000
}

private class Found(val concept: Concept, val at: List<Int>) {
    var cancelled = false
    val start get() = at.first()
    val end get() = at.last()
}

private class Reading(private val words: List<String>) {
    private val found = findConcepts()
    private val active get() = found.filter { !it.cancelled }

    /** Numbers already used for a floor or a length of time. */
    private val usedNumbers = HashSet<Int>()

    fun result(): Understood {
        cancelNegated()
        val floor = floor()
        val needs = active.mapNotNull { it.concept.need }.toMutableSet()
        if (needs.size > 1) needs -= Need.REPORTS_SAFE
        val injured = injured()
        return Understood(
            needs = Need.entries.filter { it in needs }.toSet(),
            flags = flags(),
            affected = affected(needs, injured),
            injured = injured,
            floor = floor,
        )
    }

    /** The longest phrase at each place wins, and each word is used once. */
    private fun findConcepts(): List<Found> {
        val candidates = words.indices.flatMap { start ->
            Concept.entries.flatMap { concept ->
                concept.phrases.mapNotNull { phrase -> phrase.match(words, start)?.let { Found(concept, it) } }
            }
        }
        val used = HashSet<Int>()
        return candidates.sortedByDescending { it.at.size }
            .filter { candidate -> candidate.at.none { it in used }.also { if (it) used += candidate.at } }
            .sortedBy { it.start }
    }

    private fun cancelNegated() {
        val inPhrase = found.flatMap { it.at }.toSet()
        words.forEachIndexed { i, word ->
            if (i in inPhrase) return@forEachIndexed
            when (word) {
                in NOT_BEFORE -> cancelAfter(i)
                in NOT_AFTER -> cancelBefore(i)
            }
        }
    }

    /** "Nobody is hurt", "not trapped or injured". */
    private fun cancelAfter(not: Int) {
        var reach = not + 4
        var i = not + 1
        while (i <= reach && i < words.size) {
            if (words[i] == BREAK || words[i] in NOT_BLOCKERS) return
            val match = found.find { it.start == i }
            if (match != null) {
                if (match.concept.kind != Kind.CONDITION) return
                match.cancelled = true
                if (words.getOrNull(match.end + 1) !in OR) return
                i = match.end + 1
                reach = i + 3
            }
            i++
        }
    }

    /** "Koi fasa nahi", "chot nahi lagi". Only the nearest thing before it is cancelled. */
    private fun cancelBefore(not: Int) {
        for (i in not - 1 downTo maxOf(0, not - 3)) {
            if (words[i] == BREAK || words[i] in CLAUSE_END) return
            val match = found.find { i in it.at } ?: continue
            if (match.concept.kind == Kind.CONDITION) match.cancelled = true
            return
        }
    }

    private fun flags(): Set<Flag> {
        val flags = active.mapNotNull { it.concept.flag }.toMutableSet()
        words.indices.forEach { i ->
            val age = numberAt(i) ?: return@forEach
            val unit = words.getOrNull(i + 1)
            val aged = words.getOrNull(i + 2) in AGED
            if (unit in YEARS && age in 65..120) flags += Flag.ELDERLY
            if (unit in MONTHS && aged && active.none { it.start == i + 3 && it.concept == Concept.PREGNANT }) {
                flags += Flag.INFANT
            }
        }
        return Flag.entries.filter { it in flags }.toSet()
    }

    private fun floor(): Int? {
        words.indices.forEach { i ->
            if (words[i] !in FLOOR_WORDS) return@forEach
            val before = words.getOrNull(i - 1)
            val label = words.getOrNull(i + 1)
            // Each candidate is the position of the word that gives the floor.
            val at = when {
                before in ORDINALS -> i - 1
                before in ORDINAL_ENDINGS && words.getOrNull(i - 2)?.toIntOrNull() != null -> i - 2
                before?.toIntOrNull() != null -> i - 1
                before != null && number(before) != null && label in ON -> i - 1
                label == "number" || label == "no" -> i + 2
                label !in NUMBER_ARTICLES -> i + 1
                else -> return@forEach
            }
            val floor = words.getOrNull(at)?.let { ORDINALS[it] ?: number(it) }
            if (floor != null && floor in 0..126) {
                usedNumbers += at
                return floor
            }
        }
        fun has(phrases: List<Phrase>) = words.indices.any { i -> phrases.any { it.match(words, i) != null } }
        return when {
            has(ROOF) -> Sos.ROOF
            has(GROUND) -> 0
            has(BASEMENT) -> -1
            else -> null
        }
    }

    private fun injured(): Int {
        val hurt = active.filter { it.concept in HURT }
        if (hurt.isEmpty()) return 0
        val counts = hurt.mapNotNull { match ->
            (match.start - 1 downTo maxOf(0, match.start - 5))
                .takeWhile { words[it] != BREAK && (words[it] !in CLAUSE_END || match.start - it == 1) }
                .firstOrNull { countsPeople(it) }?.let(::numberAt)
        }
        return (counts + 1).max()
    }

    private fun affected(needs: Set<Need>, injured: Int): Int? {
        val stated = statedGroups()
        if (stated != null) return maxOf(stated, injured)
        if (Need.MEDICAL !in needs && Need.RESCUE !in needs) return null
        if (words.any { it in GROUP }) return injured.takeIf { it > 1 }
        val relatives = RELATIVES.count { names -> words.any { it in names } }
        val person = words.any { it in ONE_PERSON } || active.any { it.concept in ABOUT_ONE }
        return maxOf(relatives, injured, if (person) 1 else 0).takeIf { it > 0 }
    }

    /** "3 log", "4 adults and a baby", "seven of us", "hum 5 hain", "3 trapped". */
    private fun statedGroups(): Int? {
        var best: Int? = null
        var previousEnd = -10
        var running = 0
        words.indices.forEach { i ->
            if (!countsPeople(i)) return@forEach
            val count = numberAt(i)!!
            val noun = (i + 1..i + 2).firstOrNull { words.getOrNull(it) in PEOPLE && words.getOrNull(i + 1) != BREAK }
            val ofUs = words.getOrNull(i + 1) == "of" && words.getOrNull(i + 2) in US
            val weAre = words[i] !in NUMBER_ARTICLES && WE_ARE.any { p ->
                (maxOf(0, i - 2) until i).any { p.match(words, it)?.last() == i - 1 }
            }
            val trapped = words[i] !in NUMBER_ARTICLES && found.any {
                it.concept == Concept.TRAPPED && !it.cancelled && it.start in i + 1..i + 2
            }
            val end = noun ?: if (ofUs) i + 2 else if (weAre || trapped) i else return@forEach
            val joined = previousEnd == i - 2 && words[i - 1] in AND
            running = if (joined) running + count else count
            previousEnd = end
            best = maxOf(best ?: 0, running)
        }
        return best
    }

    private fun countsPeople(i: Int) =
        numberAt(i) != null && i !in usedNumbers && words.getOrNull(i + 1) !in UNITS && words.getOrNull(i + 1) !in ORDINAL_ENDINGS

    private fun numberAt(i: Int) = number(words[i])

    private fun number(word: String): Int? = word.toIntOrNull() ?: NUMBERS[word]

    private companion object {
        val HURT = setOf(Concept.INJURY, Concept.BLEEDING, Concept.UNCONSCIOUS)
        val ABOUT_ONE = HURT + Concept.BREATHING + Concept.PREGNANT
        val NUMBER_ARTICLES = setOf("a", "an")
    }
}
