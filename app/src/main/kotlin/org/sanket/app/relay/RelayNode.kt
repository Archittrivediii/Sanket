package org.sanket.app.relay

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onEach
import org.sanket.app.trust.TrustStore
import org.sanket.app.trust.nowMinutes
import org.sanket.app.wrapRadio
import org.sanket.core.mesh.MeshTransport
import org.sanket.core.mesh.Relay
import org.sanket.core.mesh.RelayEvent
import org.sanket.core.mesh.messageKey
import org.sanket.core.protocol.Ack
import org.sanket.core.protocol.AckStatus
import org.sanket.core.protocol.Frame
import org.sanket.core.trust.ReplyChecker
import org.sanket.core.trust.ReplyResult
import org.sanket.core.trust.ResponderList
import org.sanket.mesh.BleTransport
import org.sanket.mesh.RadioStatus
import kotlin.random.Random

/** This phone's part in the mesh. [RelayService] keeps it running; screens read and send through it. */
class RelayNode(context: Context, private val trust: TrustStore) {
    private val transport = BleTransport(context)
    private val dao = SanketDatabase.open(context).frames()
    private val store = RoomFrameStore(dao)
    private val nearby = NearbyPhones()
    private val radio = wrapRadio(context, transport).let { radio ->
        object : MeshTransport by radio {
            override val received = radio.received.onEach {
                if (Frame.decode(it.bytes) != null) nearby.heard(it.address, it.atMs)
            }
        }
    }
    private val relay = Relay(radio, SystemClock::elapsedRealtime, Random.Default, store, ::onEvent)

    val status: StateFlow<RadioStatus> = transport.status
    val frames: Flow<List<FrameRow>> = dao.all().catch {
        Log.e("Sanket", "Could not read messages", it)
        emit(emptyList())
    }

    /** See [NearbyPhones]. */
    fun phonesHeard(): Int = nearby.count(SystemClock.elapsedRealtime())

    /** Returns once the messages are queued and saved. The relay service must be running to send them. */
    suspend fun send(messages: List<ByteArray>) = relay.send(messages)

    /** For this phone's own verified "Resolved" reply. */
    fun resolved(ack: Ack) = relay.resolved(ack)

    internal suspend fun run() {
        transport.start()
        try {
            relay.run()
        } finally {
            transport.stop()
        }
    }

    private var checkedWith: ResponderList? = null
    private var checker = ReplyChecker(null, 0)

    private suspend fun onEvent(event: RelayEvent) {
        when (event) {
            is RelayEvent.OwnSosRepeated -> store.markRepeated(messageKey(event.sos.encode()))
            is RelayEvent.UnverifiedReply -> {
                // Only a verified "Resolved" may stop this phone repeating an SOS.
                val verified = synchronized(this) {
                    val now = nowMinutes()
                    val list = trust.state.value.list?.takeIf { it.isValidAt(now) }
                    if (list !== checkedWith) {
                        checkedWith = list
                        checker = ReplyChecker(list, now)
                    }
                    checker.check(event.ack).result == ReplyResult.VERIFIED
                }
                if (verified && event.ack.status == AckStatus.RESOLVED) relay.resolved(event.ack)
            }
            else -> Unit
        }
    }
}
