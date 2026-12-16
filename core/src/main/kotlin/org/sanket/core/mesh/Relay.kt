package org.sanket.core.mesh

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.sanket.core.protocol.Ack
import org.sanket.core.protocol.Hops
import org.sanket.core.protocol.Piece
import org.sanket.core.protocol.PieceType
import org.sanket.core.protocol.PlaceText
import org.sanket.core.protocol.Rejoiner
import org.sanket.core.protocol.Sos
import kotlin.random.Random

private const val BURST_MS = 3_000L

sealed interface RelayEvent {
    /** A report this phone has not seen before. It is not verified: anyone can send one. */
    data class NewSos(val sos: Sos) : RelayEvent

    /** Another phone was heard repeating this phone's own SOS. */
    data class OwnSosRepeated(val sos: Sos) : RelayEvent

    data class Place(val incidentId: Int, val place: PlaceText) : RelayEvent

    /** Proves nothing until its signature is checked against an enrolled responder's key. */
    class UnverifiedReply(val ack: Ack, val hops: Hops) : RelayEvent
}

/** Connects the [RelayQueue] to a radio. Start the transport separately, then call [run]. */
class Relay(
    private val transport: MeshTransport,
    private val nowMs: () -> Long,
    random: Random,
    private val onEvent: suspend (RelayEvent) -> Unit,
) {
    private val queue = RelayQueue(random)
    private val rejoiner = Rejoiner()
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /** Adds messages that this phone created. They are repeated until they expire. */
    fun send(messages: List<ByteArray>) {
        messages.forEach { queue.originate(it, nowMs()) }
        wake.trySend(Unit)
    }

    /** See [RelayQueue.resolved]: verified replies only. */
    fun resolved(verified: Ack) {
        queue.resolved(verified)
        wake.trySend(Unit)
    }

    /** Receives and repeats until cancelled. */
    suspend fun run(): Unit = coroutineScope {
        launch(start = CoroutineStart.UNDISPATCHED) { transport.received.collect(::onReceived) }
        while (true) {
            when (val turn = queue.next(nowMs())) {
                is Turn.Send -> try {
                    transport.broadcast(turn.bytes, BURST_MS)
                } catch (_: MeshException) {
                    queue.failed(turn, nowMs())
                }
                is Turn.Wait -> {
                    val until = turn.untilMs
                    if (until == null) wake.receive() else withTimeoutOrNull(until - nowMs()) { wake.receive() }
                }
            }
        }
    }

    private suspend fun onReceived(received: ReceivedFrame) {
        val heard = queue.receive(received.bytes, received.address, nowMs()) ?: return
        if (heard.isNew) wake.trySend(Unit)
        when (val frame = heard.frame) {
            is Sos -> when {
                heard.isOwn -> onEvent(RelayEvent.OwnSosRepeated(frame))
                heard.isNew -> onEvent(RelayEvent.NewSos(frame))
            }
            is Piece -> if (!heard.isOwn) {
                val body = rejoiner.add(frame) ?: return
                when (frame.type) {
                    PieceType.PLACE -> PlaceText.decode(body)
                        ?.let { onEvent(RelayEvent.Place(frame.incidentId, it)) }
                    PieceType.ACK -> Ack.decode(body, frame.incidentId)
                        ?.let { onEvent(RelayEvent.UnverifiedReply(it, frame.hops)) }
                }
            }
        }
    }
}
