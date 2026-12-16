package org.sanket.core.mesh

import kotlinx.coroutines.flow.Flow

/** The radio. Everything above it depends only on this, so tests can use a simulated one. */
interface MeshTransport {
    /** Every copy heard, including repeats: relaying counts them and rejoining needs them. */
    val received: Flow<ReceivedFrame>

    /** Repeats [frame] for [durationMs], then returns. Calls take turns. Throws [MeshException] if it cannot send. */
    suspend fun broadcast(frame: ByteArray, durationMs: Long)

    fun start()
    fun stop()
}

/**
 * @property address the sender's radio address. Phones change it from time to time, so it tells
 * apart phones heard at about the same time and nothing more.
 * @property atMs time on this phone's steady clock, not the time of day
 */
class ReceivedFrame(val bytes: ByteArray, val rssi: Int, val address: String, val atMs: Long)

class MeshException(message: String) : Exception(message)
