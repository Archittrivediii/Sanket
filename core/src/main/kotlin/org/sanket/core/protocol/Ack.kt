package org.sanket.core.protocol

import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer

/** In code order. */
enum class AckStatus { SEEN, ACCEPTED, ON_THE_WAY, RESOLVED, CANNOT_TAKE }

/**
 * A responder's signed reply. Decoding one proves nothing: only [isSignedBy] with an enrolled
 * responder's key does. The caller must also reject old sequence numbers.
 */
class Ack private constructor(val body: ByteArray) {
    val incidentId get() = body.uint(1, 4)
    val revision get() = body.u8(5)
    val status get() = AckStatus.entries[body.u8(6)]
    val keyId get() = body.uint(7, 2)
    val sequence get() = body.uint(9, 2)
    val timeMinutes get() = body.uint(11, 3)

    fun isSignedBy(publicKey: ByteArray): Boolean {
        if (publicKey.size != ResponderKeys.KEY_SIZE || ResponderKeys.keyId(publicKey) != keyId) return false
        val key = try {
            Ed25519PublicKeyParameters(publicKey, 0)
        } catch (_: IllegalArgumentException) {
            return false // not a valid Ed25519 key
        }
        return Ed25519Signer().run {
            init(false, key)
            update(body, 0, SIGNED_SIZE)
            verifySignature(body.copyOfRange(SIGNED_SIZE, SIZE))
        }
    }

    fun toPieces(): List<ByteArray> = Piece.split(PieceType.ACK, incidentId, body)

    companion object {
        private const val SIGNED_SIZE = 14
        internal const val SIZE = SIGNED_SIZE + 64

        /** [privateSeed] is the responder's 32-byte Ed25519 private key. */
        fun sign(
            privateSeed: ByteArray,
            incidentId: Int,
            revision: Int,
            status: AckStatus,
            sequence: Int,
            timeMinutes: Int,
        ): Ack {
            require(revision in 0..MAX_REVISION)
            require(sequence in 0..MAX_UINT16)
            val signed = ByteArray(SIGNED_SIZE).also {
                it.put(0, 1, versionAndType(TYPE_ACK))
                it.put(1, 4, incidentId)
                it.put(5, 1, revision)
                it.put(6, 1, status.ordinal)
                it.put(7, 2, ResponderKeys.keyId(ResponderKeys.publicKey(privateSeed)))
                it.put(9, 2, sequence)
                it.put(11, 3, timeMinutes.coerceIn(0, MAX_UINT24))
            }
            val signature = Ed25519Signer().run {
                init(true, ResponderKeys.privateKey(privateSeed))
                update(signed, 0, signed.size)
                generateSignature()
            }
            return Ack(signed + signature)
        }

        /** [incidentId] is the one on the pieces. Returns null if [body] is malformed or is for another incident. */
        fun decode(body: ByteArray, incidentId: Int): Ack? {
            val valid = body.size == SIZE && body.u8(0) == versionAndType(TYPE_ACK) &&
                body.uint(1, 4) == incidentId && body.u8(5) <= MAX_REVISION && body.u8(6) < AckStatus.entries.size
            return if (valid) Ack(body.copyOf()) else null
        }
    }
}

object ResponderKeys {
    internal const val KEY_SIZE = 32

    internal fun privateKey(seed: ByteArray): Ed25519PrivateKeyParameters {
        require(seed.size == KEY_SIZE)
        return Ed25519PrivateKeyParameters(seed, 0)
    }

    fun publicKey(privateSeed: ByteArray): ByteArray = privateKey(privateSeed).generatePublicKey().encoded

    /** Two keys can share an ID, so enrolment must refuse the second one. */
    fun keyId(publicKey: ByteArray): Int = sha256(publicKey).uint(0, 2)
}
