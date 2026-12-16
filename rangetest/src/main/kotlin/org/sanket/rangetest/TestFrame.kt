package org.sanket.rangetest

const val MESSAGES_PER_RUN = 20
const val SECONDS_PER_MESSAGE = 60

enum class Condition(val label: String) {
    TRIAL("Desk trial"),
    HELD("Open, held up"),
    POCKET("Open, in pocket"),
    WALL("Through wall"),
}

data class RunSetup(val condition: Condition, val distanceMetres: Int, val longRange: Boolean)

/**
 * One range-test broadcast, 24 bytes like a real SOS so that the radio result carries over.
 * It uses type 31, which the Sanket protocol does not define, so the real app ignores it.
 *
 * Phone clocks are not in step, so the frame carries how long this message has been on air.
 * The value in the first copy heard is the time to first copy.
 */
data class TestFrame(
    val senderTag: Int,
    val runId: Int,
    val message: Int,
    val setup: RunSetup,
    val elapsedSeconds: Int,
) {
    fun encode() = ByteArray(SIZE).also {
        it[0] = VERSION_AND_TYPE
        it[1] = MARKER
        it[2] = (senderTag shr 8).toByte()
        it[3] = senderTag.toByte()
        it[4] = (runId shr 8).toByte()
        it[5] = runId.toByte()
        it[6] = message.toByte()
        it[7] = MESSAGES_PER_RUN.toByte()
        it[8] = (setup.condition.ordinal or (if (setup.longRange) 0x80 else 0)).toByte()
        it[9] = setup.distanceMetres.toByte()
        it[10] = elapsedSeconds.toByte()
    }

    companion object {
        const val SIZE = 24
        private const val VERSION_AND_TYPE: Byte = 0x3F
        private const val MARKER: Byte = 0x52

        fun decode(bytes: ByteArray?): TestFrame? {
            if (bytes == null || bytes.size != SIZE) return null
            if (bytes[0] != VERSION_AND_TYPE || bytes[1] != MARKER) return null
            fun u8(index: Int) = bytes[index].toInt() and 0xFF
            if (u8(7) != MESSAGES_PER_RUN) return null
            val condition = Condition.entries.getOrNull(u8(8) and 0x7F) ?: return null
            val message = u8(6).takeIf { it in 1..MESSAGES_PER_RUN } ?: return null
            val elapsed = u8(10).takeIf { it < SECONDS_PER_MESSAGE } ?: return null
            return TestFrame(
                senderTag = (u8(2) shl 8) or u8(3),
                runId = (u8(4) shl 8) or u8(5),
                message = message,
                setup = RunSetup(condition, u8(9), longRange = u8(8) and 0x80 != 0),
                elapsedSeconds = elapsed,
            )
        }
    }
}
