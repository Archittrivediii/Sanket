package org.sanket.core.protocol

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

/** Where the person is, in their own words. [revision] is the SOS revision it belongs to. */
data class PlaceText(val revision: Int, val text: String) {
    init {
        require(revision in 0..MAX_REVISION)
        require(text.isNotEmpty() && text.toByteArray().size <= MAX_TEXT)
    }

    fun toPieces(incidentId: Int): List<ByteArray> =
        Piece.split(PieceType.PLACE, incidentId, byteArrayOf(revision.toByte()) + text.toByteArray())

    companion object {
        private const val MAX_TEXT = Piece.MAX_PLACE_BODY - 1
        private val MARKS = setOf(
            CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK, CharCategory.ENCLOSING_MARK,
        )

        /** Cuts [text] to what fits, between whole characters. Returns null if it is blank. */
        fun limited(revision: Int, text: String): PlaceText? {
            val trimmed = text.trim()
            var end = 0
            var bytes = 0
            while (end < trimmed.length) {
                val next = trimmed.offsetByCodePoints(end, 1)
                bytes += trimmed.substring(end, next).toByteArray().size
                if (bytes > MAX_TEXT) break
                end = next
            }
            // Keep vowel signs and other marks with the letter they belong to.
            while (end in 1 until trimmed.length && trimmed[end].category in MARKS) {
                end = trimmed.offsetByCodePoints(end, -1)
            }
            return trimmed.substring(0, end).trim().takeIf { it.isNotEmpty() }?.let { PlaceText(revision, it) }
        }

        /** Returns null if [body] is not a valid place text. */
        fun decode(body: ByteArray): PlaceText? {
            if (body.size !in 2..Piece.MAX_PLACE_BODY || body.u8(0) > MAX_REVISION) return null
            val text = try {
                Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(body, 1, body.size - 1)).toString()
            } catch (_: CharacterCodingException) {
                return null
            }
            return PlaceText(body.u8(0), text)
        }
    }
}
