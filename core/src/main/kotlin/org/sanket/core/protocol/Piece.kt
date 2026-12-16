package org.sanket.core.protocol

import java.security.MessageDigest

enum class PieceType(internal val code: Int) { PLACE(TYPE_PLACE), ACK(TYPE_ACK) }

/** One part of a place text or reply that is too long for a single broadcast. */
class Piece private constructor(
    val type: PieceType,
    override val incidentId: Int,
    override val hops: Hops,
    val bodyCheck: Int,
    val index: Int,
    val total: Int,
    internal val content: ByteArray,
) : Frame {
    companion object {
        private const val HEADER = 8
        private const val CONTENT = MAX_FRAME_BYTES - HEADER
        internal const val MAX_PLACE_BODY = 6 * CONTENT

        internal fun split(type: PieceType, incidentId: Int, body: ByteArray): List<ByteArray> {
            val total = piecesFor(body.size)
            return List(total) { index ->
                val content = body.copyOfRange(index * CONTENT, minOf(body.size, (index + 1) * CONTENT))
                ByteArray(HEADER + content.size).also {
                    it.put(0, 1, versionAndType(type.code))
                    it.put(1, 1, Hops().encode())
                    it.put(2, 4, incidentId)
                    it.put(6, 1, bodyCheck(body))
                    it.put(7, 1, (index shl 4) or total)
                    content.copyInto(it, HEADER)
                }
            }
        }

        internal fun decode(bytes: ByteArray, type: PieceType): Piece? {
            if (bytes.size !in HEADER + 1..MAX_FRAME_BYTES) return null
            val index = bytes.u8(7) shr 4
            val total = bytes.u8(7) and 0xF
            val contentSize = bytes.size - HEADER
            val isLast = index == total - 1
            val possible = index < total && (isLast || contentSize == CONTENT) && when (type) {
                PieceType.PLACE -> total <= piecesFor(MAX_PLACE_BODY)
                PieceType.ACK -> total == piecesFor(Ack.SIZE) &&
                    (!isLast || contentSize == Ack.SIZE - index * CONTENT)
            }
            if (!possible) return null
            return Piece(
                type = type,
                incidentId = bytes.uint(2, 4),
                hops = Hops.decode(bytes.u8(1)) ?: return null,
                bodyCheck = bytes.u8(6),
                index = index,
                total = total,
                content = bytes.copyOfRange(HEADER, bytes.size),
            )
        }

        private fun piecesFor(size: Int) = (size + CONTENT - 1) / CONTENT

        internal fun bodyCheck(body: ByteArray) = sha256(body).u8(0)
    }
}

/**
 * Collects pieces until a body is complete. Call it from one thread.
 *
 * The body check is one byte, so anyone can forge a piece that seems to belong. The newest copy of
 * each piece therefore wins: the sender's repeats replace a forged one. Give it every copy heard,
 * including repeats, for that to work.
 */
class Rejoiner(private val maxPartial: Int = 256) {
    private data class Key(val type: PieceType, val incidentId: Int, val bodyCheck: Int, val total: Int)

    private val partial = LinkedHashMap<Key, Array<ByteArray?>>(16, 0.75f, true) // least recently used first

    /** Returns the whole body when this piece completes or changes it, otherwise null. */
    fun add(piece: Piece): ByteArray? {
        val parts = partial.getOrPut(Key(piece.type, piece.incidentId, piece.bodyCheck, piece.total)) {
            arrayOfNulls(piece.total)
        }
        if (partial.size > maxPartial) partial.remove(partial.keys.first())

        if (parts[piece.index].contentEquals(piece.content)) return null
        parts[piece.index] = piece.content
        if (parts.any { it == null }) return null
        val body = parts.filterNotNull().reduce(ByteArray::plus)
        return body.takeIf { Piece.bodyCheck(it) == piece.bodyCheck }
    }
}

internal fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
