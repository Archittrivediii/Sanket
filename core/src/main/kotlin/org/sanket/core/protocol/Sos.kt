package org.sanket.core.protocol

import kotlin.math.roundToInt

/** In bit order. */
enum class Need { RESCUE, MEDICAL, FOOD, WATER, SHELTER, OTHER, REPORTS_SAFE }

/** In bit order. */
enum class Flag {
    INSULIN, OXYGEN, SEVERE_BLEEDING, PREGNANT, INFANT, ELDERLY, MOBILITY, BREATHING_OR_UNCONSCIOUS
}

/** In code order. */
enum class Urgency { LOW, MODERATE, HIGH, CRITICAL }

enum class LocationSource(internal val code: Int) { LIVE(1), LAST_KNOWN(2) }

enum class Accuracy(internal val code: Int, private val maxMetres: Double) {
    UP_TO_10_M(0, 10.0),
    UP_TO_30_M(1, 30.0),
    UP_TO_100_M(2, 100.0),
    UP_TO_500_M(3, 500.0),
    UP_TO_2_KM(4, 2000.0),
    OVER_2_KM(5, Double.POSITIVE_INFINITY),
    UNKNOWN(7, Double.NaN);

    companion object {
        fun of(metres: Double?): Accuracy =
            if (metres == null || metres < 0) UNKNOWN else entries.firstOrNull { metres <= it.maxMetres } ?: UNKNOWN
    }
}

enum class Age(internal val code: Int, private val underMinutes: Long) {
    UNDER_5_MIN(0, 5),
    UNDER_30_MIN(1, 30),
    UNDER_2_H(2, 2 * 60),
    UNDER_6_H(3, 6 * 60),
    UNDER_24_H(4, 24 * 60),
    UNDER_3_DAYS(5, 3 * 24 * 60),
    THREE_DAYS_OR_MORE(6, Long.MAX_VALUE),
    UNKNOWN(7, Long.MIN_VALUE);

    companion object {
        fun ofMinutes(minutes: Long?): Age =
            if (minutes == null || minutes < 0) UNKNOWN else entries.firstOrNull { minutes < it.underMinutes } ?: UNKNOWN
    }
}

data class Location(
    val source: LocationSource,
    val latitude: Double,
    val longitude: Double,
    val accuracy: Accuracy,
    val age: Age,
)

/**
 * An SOS request. Missing details are null, and [encode] limits out-of-range details instead of
 * failing, so that a bad detail never blocks an SOS.
 *
 * @property affected null = unknown; 15 = 15 or more
 * @property floor null = unknown; [ROOF] = roof
 * @property urgency what the sender claims. Receivers must work it out again from the contents.
 */
data class Sos(
    override val incidentId: Int,
    val senderTag: Int,
    val needs: Set<Need>,
    val flags: Set<Flag> = emptySet(),
    val placeTextFollows: Boolean = false,
    val affected: Int? = null,
    val injured: Int = 0,
    val urgency: Urgency,
    val revision: Int = 0,
    val location: Location? = null,
    val floor: Int? = null,
    val createdMinutes: Int,
    override val hops: Hops = Hops(),
) : Frame {
    init {
        require(senderTag in 0..MAX_UINT16)
        require(revision in 0..MAX_REVISION)
    }

    fun encode() = ByteArray(SIZE).also {
        it.put(0, 1, versionAndType(TYPE_SOS))
        it.put(1, 1, hops.encode())
        it.put(2, 4, incidentId)
        it.put(6, 2, senderTag)
        it.put(8, 1, bits(needs) or (if (placeTextFollows) PLACE_TEXT_BIT else 0))
        it.put(9, 2, bits(flags))
        it.put(11, 1, ((affected ?: 0).coerceIn(0, 15) shl 4) or injured.coerceIn(0, 15))

        val place = location?.takeIf { l -> l.latitude.isFinite() && l.longitude.isFinite() }
        it.put(12, 1, (urgency.ordinal shl 6) or (revision shl 3) or (place?.source?.code ?: 0))
        if (place != null) {
            it.put(13, 3, ((place.latitude.coerceIn(-90.0, 90.0) + 90) / 180 * MAX_UINT24).roundToInt())
            it.put(16, 3, ((place.longitude.coerceIn(-180.0, 180.0) + 180) / 360 * MAX_UINT24).roundToInt())
            it.put(19, 1, (place.accuracy.code shl 5) or (place.age.code shl 2))
        }
        it.put(20, 1, if (floor == null) UNKNOWN_FLOOR else if (floor == ROOF) ROOF else floor.coerceIn(-127, 126))
        it.put(21, 3, createdMinutes.coerceIn(0, MAX_UINT24))
    }

    companion object {
        const val ROOF = 127
        private const val UNKNOWN_FLOOR = -128
        private const val SIZE = 24
        private const val PLACE_TEXT_BIT = 0x80

        /** Keeps an SOS whose details use reserved codes, and reads those details as unknown. */
        internal fun decode(bytes: ByteArray): Sos? {
            if (bytes.size != SIZE) return null
            val floor = bytes[20].toInt()
            return Sos(
                incidentId = bytes.uint(2, 4),
                senderTag = bytes.uint(6, 2),
                needs = fromBits(bytes.u8(8)),
                flags = fromBits(bytes.uint(9, 2)),
                placeTextFollows = bytes.u8(8) and PLACE_TEXT_BIT != 0,
                affected = (bytes.u8(11) shr 4).takeIf { it != 0 },
                injured = bytes.u8(11) and 0xF,
                urgency = Urgency.entries[bytes.u8(12) shr 6],
                revision = (bytes.u8(12) shr 3) and 7,
                location = decodeLocation(bytes),
                floor = floor.takeIf { it != UNKNOWN_FLOOR },
                createdMinutes = bytes.uint(21, 3),
                hops = Hops.decode(bytes.u8(1)) ?: return null,
            )
        }

        private fun decodeLocation(bytes: ByteArray): Location? {
            val source = LocationSource.entries.find { it.code == bytes.u8(12) and 7 } ?: return null
            val accuracy = bytes.u8(19) shr 5
            val age = (bytes.u8(19) shr 2) and 7
            return Location(
                source = source,
                latitude = bytes.uint(13, 3).toDouble() / MAX_UINT24 * 180 - 90,
                longitude = bytes.uint(16, 3).toDouble() / MAX_UINT24 * 360 - 180,
                accuracy = Accuracy.entries.find { it.code == accuracy } ?: Accuracy.UNKNOWN,
                age = Age.entries.first { it.code == age },
            )
        }

        private fun bits(values: Set<Enum<*>>) = values.fold(0) { bits, value -> bits or (1 shl value.ordinal) }

        private inline fun <reified E : Enum<E>> fromBits(bits: Int): Set<E> =
            enumValues<E>().filterTo(LinkedHashSet()) { bits and (1 shl it.ordinal) != 0 }
    }
}
