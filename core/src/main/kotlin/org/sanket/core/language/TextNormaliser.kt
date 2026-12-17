package org.sanket.core.language

import java.text.Normalizer

/** Marks the end of a clause. */
internal const val BREAK = ","

private val TOKEN = Regex("""[\p{L}\p{M}]+|\d+|[.,;:!?।\n]""")
private val LATIN_FOLDS = listOf(
    Regex("aa+") to "a", Regex("ee+") to "i", Regex("oo+") to "u", Regex("ph") to "f",
    Regex("c+h+(c+h+)?") to "ch", Regex("w") to "v", Regex("z") to "j", Regex("(.)\\1+") to "$1",
)
private val DEVANAGARI_FOLDS = mapOf('ी' to 'ि', 'ू' to 'ु', 'ई' to 'इ', 'ऊ' to 'उ', 'ॉ' to 'ा', 'ऑ' to 'आ', 'ॅ' to 'े')
private val DROPPED = setOf('़', 'ं', 'ँ', 'ः', '‌', '‍')

/**
 * Splits text into words, and folds spellings that vary, such as "teesri" and "tisri", or "फँसे" and
 * "फसे". The word lists go through the same folding, so they can use ordinary spelling.
 */
internal fun tokens(text: String): List<String> {
    val plain = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("['’`]"), "") // can't -> cant
        .map { if (it.isDigit()) Character.getNumericValue(it).digitToChar() else it }.joinToString("")
        .replace(Regex("""(\d)([\p{L}])"""), "$1 $2") // 3rd -> 3 rd
    return TOKEN.findAll(plain).map { it.value }
        .map { if (it[0] in ".,;:!?।\n") BREAK else fold(it) }
        .filter { it.isNotEmpty() }.toList()
}

private fun fold(word: String): String =
    if (word[0] in 'a'..'z') {
        LATIN_FOLDS.fold(word) { folded, (pattern, with) -> pattern.replace(folded, with) }
    } else {
        word.filter { it !in DROPPED }.map { DEVANAGARI_FOLDS[it] ?: it }.joinToString("")
    }

/**
 * A phrase to look for. A word ending in `*` matches any word that starts with it, and `~` allows
 * up to two words in between.
 */
internal class Phrase(source: String) {
    private class Part(val text: String, val isPrefix: Boolean, val gapBefore: Int)

    private val parts: List<Part> = buildList {
        var gap = 0
        source.split(" ").forEach { word ->
            if (word == "~") {
                gap = 2
            } else {
                add(Part(tokens(word.removeSuffix("*")).single(), word.endsWith("*"), gap))
                gap = 0
            }
        }
    }
    val size get() = parts.size

    /** Positions of the matched words if the phrase starts at [start], otherwise null. */
    fun match(words: List<String>, start: Int): List<Int>? {
        val found = mutableListOf<Int>()
        var next = start
        for (part in parts) {
            val at = (next..next + part.gapBefore).firstOrNull { i ->
                val word = words.getOrNull(i) ?: return@firstOrNull false
                (next until i).none { words[it] == BREAK } &&
                    if (part.isPrefix) word.startsWith(part.text) else word == part.text
            } ?: return null
            found += at
            next = at + 1
        }
        return found
    }
}

internal fun phrases(vararg lists: String): List<Phrase> =
    lists.flatMap { it.split("|") }.map { Phrase(it.trim()) }
