package org.sanket.core.protocol

import java.time.Duration
import java.time.Instant

/** Message protocol v1. docs/03-message-protocol.md holds the exact bytes and wins any conflict. */
internal const val VERSION = 1
internal const val TYPE_SOS = 1
internal const val TYPE_PLACE = 2
internal const val TYPE_ACK = 3
internal const val MAX_FRAME_BYTES = 24
internal const val MAX_REVISION = 7
internal const val MAX_UINT16 = 0xFFFF
internal const val MAX_UINT24 = 0xFFFFFF

private val EPOCH: Instant = Instant.parse("2026-01-01T00:00:00Z")

/** Minutes since 1 Jan 2026 UTC, limited to what the message can hold, because phone clocks can be wrong. */
fun minutesSinceEpoch(time: Instant): Int =
    Duration.between(EPOCH, time).toMinutes().coerceIn(0, MAX_UINT24.toLong()).toInt()

/** The opposite of [minutesSinceEpoch]. */
fun instantOfMinutes(minutes: Int): Instant = EPOCH.plusSeconds(minutes * 60L)

/** Every relay moves one hop from [left] to [taken], so they always add up to [START]. */
data class Hops(val left: Int = START, val taken: Int = START - left) {
    init {
        require(left in 0..START && left + taken == START)
    }

    internal fun encode() = (left shl 4) or taken

    companion object {
        const val START = 8

        internal fun decode(value: Int): Hops? {
            val left = value shr 4
            return if (left <= START && left + (value and 0xF) == START) Hops(left) else null
        }
    }
}

/** One received broadcast: an [Sos], or a [Piece] of place text or of a reply. */
sealed interface Frame {
    val incidentId: Int
    val hops: Hops

    companion object {
        /** Returns null for anything that is not a valid v1 message. Never throws. */
        fun decode(bytes: ByteArray): Frame? {
            if (bytes.size !in 1..MAX_FRAME_BYTES || bytes.u8(0) shr 5 != VERSION) return null
            return when (bytes.u8(0) and 0x1F) {
                TYPE_SOS -> Sos.decode(bytes)
                TYPE_PLACE -> Piece.decode(bytes, PieceType.PLACE)
                TYPE_ACK -> Piece.decode(bytes, PieceType.ACK)
                else -> null
            }
        }
    }
}

internal fun versionAndType(type: Int) = (VERSION shl 5) or type

internal fun ByteArray.u8(index: Int) = this[index].toInt() and 0xFF

/** Reads [count] bytes, big-endian. */
internal fun ByteArray.uint(index: Int, count: Int) =
    (index until index + count).fold(0) { value, i -> (value shl 8) or u8(i) }

/** Writes the low [count] bytes of [value], big-endian. */
internal fun ByteArray.put(index: Int, count: Int, value: Int) {
    for (i in 0 until count) this[index + i] = (value shr (8 * (count - 1 - i))).toByte()
}

/** A copy with only the hop byte changed, which is all a relay may change. */
internal fun ByteArray.withHops(hops: Hops) = copyOf().also { it.put(1, 1, hops.encode()) }
