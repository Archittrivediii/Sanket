package org.sanket.core.mesh

/** Keeps messages through a restart. Failures are the store's to report; relaying carries on without it. */
interface FrameStore {
    /**
     * Saves a message, or updates its hop byte if [key] is already saved. The store records the
     * time of the first save, because the relay's own clock starts again after a restart.
     */
    suspend fun save(key: String, bytes: ByteArray, own: Boolean)

    /** Messages saved within the last [withinMs], oldest first. */
    suspend fun load(withinMs: Long): List<StoredFrame>
}

class StoredFrame(val bytes: ByteArray, val own: Boolean, val ageMs: Long)

/** The same for every copy of one message: all its bytes except the hop byte. */
fun messageKey(bytes: ByteArray): String =
    bytes.withIndex().joinToString("") { (index, byte) -> if (index == 1) "00" else "%02x".format(byte) }
