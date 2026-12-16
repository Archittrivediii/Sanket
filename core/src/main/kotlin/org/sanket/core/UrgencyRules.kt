package org.sanket.core

import org.sanket.core.protocol.Flag
import org.sanket.core.protocol.Need
import org.sanket.core.protocol.Sos
import org.sanket.core.protocol.Urgency

private val CRITICAL_FLAGS = setOf(Flag.SEVERE_BLEEDING, Flag.OXYGEN, Flag.BREATHING_OR_UNCONSCIOUS)
private val HIGH_FLAGS = setOf(Flag.INSULIN, Flag.PREGNANT)
private val MODERATE_FLAGS = setOf(Flag.INFANT, Flag.ELDERLY, Flag.MOBILITY)

/**
 * The fixed, published rules in docs/02-technical-design.md. The first matching row wins.
 * Nothing else may set urgency, and AI never does.
 */
fun urgencyOf(needs: Set<Need>, flags: Set<Flag>, injured: Int): Urgency = when {
    flags.any { it in CRITICAL_FLAGS } || (Need.RESCUE in needs && injured > 0) -> Urgency.CRITICAL
    Need.RESCUE in needs || injured > 0 || flags.any { it in HIGH_FLAGS } -> Urgency.HIGH
    Need.MEDICAL in needs || Need.WATER in needs || needs.isEmpty() ||
        flags.any { it in MODERATE_FLAGS } -> Urgency.MODERATE
    else -> Urgency.LOW
}

/** Urgency worked out from the contents. Use this on received messages, never the sender's claim. */
val Sos.ruledUrgency: Urgency get() = urgencyOf(needs, flags, injured)
