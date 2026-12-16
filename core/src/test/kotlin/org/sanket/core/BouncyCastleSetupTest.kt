package org.sanket.core

import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class BouncyCastleSetupTest {
    /** The test-only seed and public key published in docs/03-message-protocol.md. */
    @Test
    fun `Ed25519 gives the public key in the protocol document`() {
        val seed = ByteArray(32) { it.toByte() }

        val publicKey = Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().encoded

        assertEquals(
            "03a107bff3ce10be1d70dd18e74bc09967e4d6309ba50d5f1ddc8664125531b8",
            publicKey.joinToString("") { "%02x".format(it) },
        )
    }
}
