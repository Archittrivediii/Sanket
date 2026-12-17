package org.sanket.app.relay

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import org.sanket.app.wrapRadio
import org.sanket.core.mesh.Relay
import org.sanket.core.mesh.RelayEvent
import org.sanket.core.mesh.messageKey
import org.sanket.mesh.BleTransport
import org.sanket.mesh.RadioStatus
import kotlin.random.Random

/** This phone's part in the mesh. [RelayService] keeps it running; screens read and send through it. */
class RelayNode(context: Context) {
    private val transport = BleTransport(context)
    private val dao = SanketDatabase.open(context).frames()
    private val store = RoomFrameStore(dao)
    private val relay = Relay(wrapRadio(context, transport), SystemClock::elapsedRealtime, Random.Default, store, ::onEvent)

    val status: StateFlow<RadioStatus> = transport.status
    val frames: Flow<List<FrameRow>> = dao.all()

    /** Returns once the messages are queued and saved. The relay service must be running to send them. */
    suspend fun send(messages: List<ByteArray>) = relay.send(messages)

    internal suspend fun run() {
        transport.start()
        try {
            relay.run()
        } finally {
            transport.stop()
        }
    }

    private suspend fun onEvent(event: RelayEvent) {
        if (event is RelayEvent.OwnSosRepeated) store.markRepeated(messageKey(event.sos.encode()))
    }
}
