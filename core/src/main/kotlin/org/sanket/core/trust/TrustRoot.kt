package org.sanket.core.trust

import java.util.HexFormat

/**
 * The organisation's root public key. Every coordinator pass must be signed by it. The private half
 * stays in a file on the organisation's computer and is never committed; see `tools/README.md`.
 * If it is lost, make a new root and rebuild the app with its public key here.
 */
object TrustRoot {
    val PUBLIC_KEY: ByteArray = HexFormat.of().parseHex(
        "a3429b5f5ec1655b7fdb0d993f96732f68dc27d9e7a4fbcb53b193e7c60023be",
    )
}
