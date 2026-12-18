package org.sanket.core

import org.sanket.core.protocol.Accuracy
import org.sanket.core.protocol.Age
import org.sanket.core.protocol.Location
import org.sanket.core.protocol.LocationSource
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** A fix from the phone may count as live for this long. */
private const val LIVE_MINUTES = 5L

/** Phone clocks and GPS times can disagree a little. Beyond this, the age is unknown. */
private const val CLOCK_SLACK_MINUTES = 5L

/**
 * A position as the phone reported it.
 *
 * @property accuracyMetres null = unknown
 * @property timeMillis when the phone took the fix
 */
data class Fix(val latitude: Double, val longitude: Double, val accuracyMetres: Double?, val timeMillis: Long) {
    /**
     * What goes in the SOS, with the age at [nowMillis], when this version of the SOS is made.
     * Null for a position no phone could be at; the SOS is then sent without one.
     */
    fun location(nowMillis: Long): Location? {
        if (!latitude.isFinite() || !longitude.isFinite()) return null
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
        if (latitude == 0.0 && longitude == 0.0) return null
        val minutes = Math.floorDiv(nowMillis - timeMillis, 60_000L)
        val age = when {
            minutes >= 0 -> minutes
            -minutes <= CLOCK_SLACK_MINUTES -> 0
            else -> null
        }
        return Location(
            source = if (age != null && age < LIVE_MINUTES) LocationSource.LIVE else LocationSource.LAST_KNOWN,
            latitude = latitude,
            longitude = longitude,
            accuracy = Accuracy.of(accuracyMetres),
            age = Age.ofMinutes(age),
        )
    }
}

enum class Direction { N, NE, E, SE, S, SW, W, NW }

object Positions {
    private const val EARTH_METRES = 6_371_000.0

    /** Great-circle distance. */
    fun distanceMetres(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = p2 - p1
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * EARTH_METRES * atan2(sqrt(a), sqrt(1 - a))
    }

    /** Which way to go from the first position to reach the second. */
    fun direction(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Direction {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lon2 - lon1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        val degrees = (Math.toDegrees(atan2(y, x)) + 360) % 360
        return Direction.entries[(degrees / 45).roundToInt() % 8]
    }
}
