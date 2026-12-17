package org.sanket.app.debug

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull
import org.sanket.core.mesh.MeshTransport
import org.sanket.core.mesh.ReceivedFrame
import org.sanket.core.protocol.Ack
import org.sanket.core.protocol.AckStatus
import org.sanket.core.protocol.Sos
import java.security.SecureRandom
import kotlin.math.abs

/** Where this phone stands in the demo line. Each phone hears only the ones next to it. */
enum class LinePosition {
    OFF, A, B, C, D;

    fun hears(other: LinePosition) = this != OFF && other != OFF && abs(ordinal - other.ordinal) == 1
}

/**
 * Debug builds only. Forces separate hops when all the phones share a room, by adding the sender's
 * position as one last byte. Turn it on for every phone or for none.
 */
class NeighbourFilter(
    private val radio: MeshTransport,
    private val position: () -> LinePosition,
) : MeshTransport by radio {
    override val received: Flow<ReceivedFrame> = radio.received.mapNotNull { heard ->
        if (position() == LinePosition.OFF) return@mapNotNull heard
        val sender = heard.bytes.lastOrNull()?.let { LinePosition.entries.getOrNull(it.toInt()) }
        if (sender == null || !position().hears(sender)) return@mapNotNull null
        ReceivedFrame(heard.bytes.copyOf(heard.bytes.size - 1), heard.rssi, heard.address, heard.atMs)
    }

    override suspend fun broadcast(frame: ByteArray, durationMs: Long) {
        val sender = position()
        radio.broadcast(if (sender == LinePosition.OFF) frame else frame + sender.ordinal.toByte(), durationMs)
    }
}

/** Remembers the position, so that it survives a restart of the app or the service. */
class LinePositionSetting(context: Context) {
    private val preferences = context.getSharedPreferences("demo", Context.MODE_PRIVATE)

    @Volatile
    var position = LinePosition.entries.getOrElse(preferences.getInt("position", 0)) { LinePosition.OFF }
        set(value) {
            field = value
            preferences.edit().putInt("position", value.ordinal).apply()
        }
}

/** A reply signed with a throwaway key that no one has enrolled, to show that it is not believed. */
fun fakeReply(sos: Sos, nowMinutes: Int): List<ByteArray> {
    val strangerKey = ByteArray(32).also(SecureRandom()::nextBytes)
    return Ack.sign(strangerKey, sos.incidentId, sos.revision, AckStatus.ACCEPTED, 1, nowMinutes).toPieces()
}
