package org.sanket.core.ai

import org.sanket.core.SosDraft
import org.sanket.core.protocol.Flag
import org.sanket.core.protocol.Need

// See "Understanding the message" in docs/02-technical-design.md. Rules always run first. The model
// may only suggest additions, and the person must tap a suggestion to add it. It never sets urgency.

private val NEED_NAMES = mapOf(
    "rescue" to Need.RESCUE, "medical" to Need.MEDICAL, "food" to Need.FOOD,
    "water" to Need.WATER, "shelter" to Need.SHELTER, "other" to Need.OTHER,
) // no "safe": a model must never report someone safe

private val FLAG_NAMES = mapOf(
    "insulin" to Flag.INSULIN, "oxygen" to Flag.OXYGEN, "bleeding" to Flag.SEVERE_BLEEDING,
    "pregnant" to Flag.PREGNANT, "infant" to Flag.INFANT, "elderly" to Flag.ELDERLY,
    "mobility" to Flag.MOBILITY, "breathing" to Flag.BREATHING_OR_UNCONSCIOUS,
)

private val KEYS = setOf("needs", "affected", "injured", "flags", "floor", "place")
private const val MOST_PEOPLE = 100
private const val MAX_PLACE_BYTES = 95

/** What the model said, after strict checking. Nothing here is used until the person accepts it. */
data class AiReply(
    val needs: Set<Need>,
    val affected: Int?,
    val injured: Int,
    val flags: Set<Flag>,
    val floor: Int?,
    val place: String?,
) {
    companion object {
        /** Null unless [text] is exactly the documented JSON object, optionally in a code fence. */
        fun parse(text: String): AiReply? {
            val body = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val json = StrictJson(body).readObject() ?: return null
            // Extra keys (such as "urgency") make it fail. A missing key only means "nothing to suggest".
            if (json.isEmpty() || !KEYS.containsAll(json.keys)) return null
            // The shape must be exact. A list entry that is a string but not a known name is skipped,
            // because small models often put a right word in the wrong list; nothing unknown is ever used.
            val needs = names(json["needs"] ?: emptyList<Any>(), NEED_NAMES) ?: return null
            val flags = names(json["flags"] ?: emptyList<Any>(), FLAG_NAMES) ?: return null
            val affected = json["affected"].let { if (it == null) null else (it as? Long ?: return null) }
            val injured = json["injured"].let { if (it == null) 0L else (it as? Long ?: return null) }
            val floor = json["floor"].let { if (it == null) null else (it as? Long ?: return null) }
            val place = json["place"].let { if (it == null) null else (it as? String ?: return null) }
            if (affected != null && affected !in 0..MOST_PEOPLE) return null
            if (injured !in 0..MOST_PEOPLE || (floor != null && floor !in -9..126)) return null
            if (place != null && place.toByteArray().size > MAX_PLACE_BYTES) return null
            return AiReply(
                needs, affected?.toInt()?.takeIf { it > 0 }, injured.toInt(), flags,
                floor?.toInt(), place?.trim()?.ifEmpty { null },
            )
        }
    }
}

private fun <T> names(value: Any?, known: Map<String, T>): Set<T>? {
    val list = value as? List<*> ?: return null
    if (list.any { it !is String }) return null
    return list.mapNotNull { known[(it as String).trim().lowercase()] }.toSet()
}

/** Additions the person may tap to accept. Empty fields mean "nothing to suggest". */
data class Suggestions(
    val needs: Set<Need> = emptySet(),
    val flags: Set<Flag> = emptySet(),
    val affected: Int? = null,
    val injured: Int? = null,
    val floor: Int? = null,
    val place: String? = null,
) {
    val isEmpty get() = this == Suggestions()

    fun acceptNeed(draft: SosDraft, need: Need) = if (need in needs) draft.copy(needs = draft.needs + need) else draft
    fun acceptFlag(draft: SosDraft, flag: Flag) = if (flag in flags) draft.copy(flags = draft.flags + flag) else draft
    fun acceptAffected(draft: SosDraft) = affected?.let { draft.withAffected(it) } ?: draft
    fun acceptInjured(draft: SosDraft) = injured?.let { hurt ->
        draft.withInjured(hurt).let { it.withAffected(maxOf(it.affected ?: 0, it.injured)) }
    } ?: draft
    fun acceptFloor(draft: SosDraft) = floor?.let { draft.copy(floor = it) } ?: draft
    fun acceptPlace(draft: SosDraft) = place?.let { draft.copy(place = it) } ?: draft

    companion object {
        /** Keeps only what [rules] did not already find. A number the rules found is never replaced. */
        fun from(rules: SosDraft, ai: AiReply, text: String = "") = Suggestions(
            needs = ai.needs - rules.needs,
            flags = ai.flags - rules.flags,
            affected = ai.affected.takeIf { rules.affected == null },
            injured = ai.injured.takeIf { rules.injured == 0 && it > 0 },
            floor = null, // tested on 18 December: the model's floors were made up, and the rules read floors well
            // A "place" that is most of the message is the message copied back, not a place.
            place = ai.place.takeIf { rules.place.isBlank() && (text.isBlank() || it!!.length * 2 <= text.trim().length) },
        )
    }
}

/** The fixed instruction given to the model with the person's words. */
object Prompt {
    fun build(text: String) = """
        |You read emergency messages from India, in English, Hinglish or Hindi, and fill in a form.
        |Reply with one JSON object only, no other words, with exactly these keys:
        |"needs": a list from "rescue" (trapped or must be moved), "medical", "food", "water", "shelter", "other"
        |"affected": number of people needing help, or null if not said
        |"injured": number of injured people, 0 if not said
        |"flags": a list from "insulin", "oxygen", "bleeding", "pregnant", "infant", "elderly" (grandparent or old person), "mobility" (cannot walk), "breathing" (trouble breathing or unconscious)
        |"floor": the floor number if the message names one (ground = 0), otherwise null
        |"place": the place words from the message, such as a landmark, otherwise null
        |Use null or an empty list for anything the message does not say. Never guess.
        |
        |Message: building gir gayi, teesri manzil pe 3 log fase hain, ek ko chot lagi hai
        |{"needs":["rescue","medical"],"affected":3,"injured":1,"flags":[],"floor":3,"place":null}
        |
        |Message: dada ji ko insulin chahiye, hum mandir ke peeche wali gali mein hain
        |{"needs":["medical"],"affected":1,"injured":0,"flags":["insulin","elderly"],"floor":null,"place":"mandir ke peeche wali gali"}
        |
        |Message: ${text.replace("\n", " ").take(500)}
        """.trimMargin()
}

/**
 * Reads one JSON object with string, whole-number, null and list values: all the format needs.
 * Anything else, including trailing text, makes it fail.
 */
private class StrictJson(private val text: String) {
    private var at = 0

    fun readObject(): Map<String, Any?>? = try {
        val value = obj()
        space()
        value.takeIf { at == text.length }
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun obj(): Map<String, Any?> {
        expect('{')
        val map = LinkedHashMap<String, Any?>()
        space()
        if (peek() == '}') { at++; return map }
        while (true) {
            space()
            val key = string()
            space(); expect(':'); space()
            require(key !in map) // no repeated keys
            map[key] = value()
            space()
            when (next()) {
                ',' -> continue
                '}' -> return map
                else -> throw IllegalArgumentException()
            }
        }
    }

    private fun value(): Any? = when (peek()) {
        '"' -> string()
        '[' -> list()
        'n' -> { word("null"); null }
        else -> number()
    }

    private fun list(): List<Any?> {
        expect('[')
        val items = ArrayList<Any?>()
        space()
        if (peek() == ']') { at++; return items }
        while (true) {
            space()
            items += value()
            space()
            when (next()) {
                ',' -> continue
                ']' -> return items
                else -> throw IllegalArgumentException()
            }
        }
    }

    private fun string(): String {
        expect('"')
        val out = StringBuilder()
        while (true) {
            val c = next()
            when {
                c == '"' -> return out.toString()
                c == '\\' -> out.append(
                    when (next()) {
                        '"' -> '"'; '\\' -> '\\'; '/' -> '/'; 'n' -> '\n'; 't' -> '\t'
                        'u' -> text.substring(at, at + 4).toInt(16).toChar().also { at += 4 }
                        else -> throw IllegalArgumentException()
                    },
                )
                c < ' ' -> throw IllegalArgumentException()
                else -> out.append(c)
            }
        }
    }

    private fun number(): Long {
        val start = at
        if (peek() == '-') at++
        while (at < text.length && text[at].isDigit()) at++
        require(at > start && text.substring(start, at) != "-")
        require(at == text.length || text[at] !in ".eE") // whole numbers only
        return text.substring(start, at).toLongOrNull() ?: throw IllegalArgumentException()
    }

    private fun word(w: String) {
        require(text.startsWith(w, at)); at += w.length
    }

    private fun space() {
        while (at < text.length && text[at].isWhitespace()) at++
    }

    private fun peek(): Char = text.getOrNull(at) ?: throw IllegalArgumentException()
    private fun next(): Char = peek().also { at++ }
    private fun expect(c: Char) = require(next() == c)
}
