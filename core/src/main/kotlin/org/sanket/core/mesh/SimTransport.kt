package org.sanket.core.mesh

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlin.random.Random

/**
 * Simulated phones for tests, and for a clearly labelled demo backup. Each broadcast reaches each
 * linked phone once, or not at all with probability [loss]. It does not model signal strength,
 * interference, or Android's limits, so it says nothing about real Bluetooth.
 */
class SimNetwork(private val nowMs: () -> Long, private val random: Random, private val loss: Double) {
    private val links = LinkedHashSet<Pair<SimTransport, SimTransport>>()

    fun phone(name: String) = SimTransport(this, name)

    fun link(a: SimTransport, b: SimTransport) {
        links += a to b
        links += b to a
    }

    fun unlink(a: SimTransport, b: SimTransport) {
        links -= a to b
        links -= b to a
    }

    internal fun deliver(from: SimTransport, frame: ByteArray) {
        links.filter { (sender, receiver) -> sender === from && receiver.isOn && random.nextDouble() >= loss }
            .forEach { (_, receiver) ->
                receiver.received.tryEmit(ReceivedFrame(frame.copyOf(), -70, from.name, nowMs()))
            }
    }
}

class SimTransport internal constructor(private val network: SimNetwork, val name: String) : MeshTransport {
    internal var isOn = false
        private set

    override val received = MutableSharedFlow<ReceivedFrame>(
        extraBufferCapacity = 512,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    override suspend fun broadcast(frame: ByteArray, durationMs: Long) {
        if (!isOn) throw MeshException("The radio is stopped")
        delay(durationMs)
        if (isOn) network.deliver(this, frame)
    }

    override fun start() {
        isOn = true
    }

    override fun stop() {
        isOn = false
    }
}
