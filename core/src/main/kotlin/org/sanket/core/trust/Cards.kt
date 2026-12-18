package org.sanket.core.trust

import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.sanket.core.protocol.MAX_UINT24
import org.sanket.core.protocol.ResponderKeys
import org.sanket.core.protocol.put
import org.sanket.core.protocol.u8
import org.sanket.core.protocol.uint
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.Base64

// The card formats are in docs/03-message-protocol.md, under "Trust cards".

private const val KIND_RESPONDER = 0x51
private const val KIND_PASS = 0x52
private const val KIND_LIST = 0x53
private const val KIND_SETUP = 0x54
private const val KEY = 32
private const val SIGNATURE = 64

/** Cards travel from screen to camera as `SANKET:` and URL-safe Base64. */
object QrText {
    private const val PREFIX = "SANKET:"

    fun encode(bytes: ByteArray): String = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    /** Null if [text] is not a Sanket card. */
    fun decode(text: String): ByteArray? {
        if (!text.startsWith(PREFIX)) return null
        return try {
            Base64.getUrlDecoder().decode(text.substring(PREFIX.length).trim()).takeIf { it.isNotEmpty() }
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

/** A responder's public key and name, shown by the responder and scanned by the coordinator. Not signed. */
class ResponderCard(val publicKey: ByteArray, val name: String) {
    init {
        require(publicKey.size == KEY)
        require(name.isNotEmpty() && name.toByteArray().size <= MAX_NAME_BYTES)
    }

    val keyId get() = ResponderKeys.keyId(publicKey)

    fun encode(): ByteArray = byteArrayOf(KIND_RESPONDER.toByte()) + entry()

    internal fun entry(): ByteArray = name.toByteArray().let { publicKey + it.size.toByte() + it }

    companion object {
        const val MAX_NAME_BYTES = 24

        /** Trims [text] and cuts it to fit, never inside a character. */
        fun fitName(text: String): String {
            var name = text.trim().replace(Regex("\\s+"), " ")
            while (name.toByteArray().size > MAX_NAME_BYTES) {
                name = name.dropLast(if (name.length >= 2 && name[name.length - 1].isLowSurrogate()) 2 else 1)
            }
            return name.trim()
        }

        fun decode(bytes: ByteArray): ResponderCard? {
            if (bytes.isEmpty() || bytes.u8(0) != KIND_RESPONDER) return null
            val reader = Reader(bytes, 1)
            return reader.card()?.takeIf { reader.atEnd }
        }
    }
}

/** The root's approval of one coordinator key, until [validUntil]. */
class CoordinatorPass private constructor(private val bytes: ByteArray) {
    val publicKey: ByteArray get() = bytes.copyOfRange(1, 1 + KEY)
    val validUntil get() = bytes.uint(SIGNED, 3)

    fun encode() = bytes.copyOf()

    internal fun isSignedBy(root: ByteArray) =
        verify(root, bytes.copyOf(SIGNED + 3), bytes.copyOfRange(SIGNED + 3, SIZE))

    companion object {
        private const val SIGNED = 1 + KEY
        internal const val SIZE = SIGNED + 3 + SIGNATURE

        /** Run only on the organisation's computer, which holds [rootSeed]. */
        fun issue(rootSeed: ByteArray, coordinatorKey: ByteArray, validUntil: Int): CoordinatorPass {
            require(coordinatorKey.size == KEY && validUntil in 0..MAX_UINT24)
            val signed = byteArrayOf(KIND_PASS.toByte()) + coordinatorKey + ByteArray(3).also { it.put(0, 3, validUntil) }
            return CoordinatorPass(signed + sign(rootSeed, signed))
        }

        /** Null unless well formed and signed by [root]. */
        internal fun decode(bytes: ByteArray, root: ByteArray): CoordinatorPass? =
            CoordinatorPass(bytes.copyOf()).takeIf { bytes.size == SIZE && bytes.u8(0) == KIND_PASS && it.isSignedBy(root) }
    }
}

/** Makes this phone a coordinator. It holds a private key, so it must never be saved as a file or photo. */
class CoordinatorSetup(val seed: ByteArray, val pass: CoordinatorPass) {
    fun encode(): ByteArray = byteArrayOf(KIND_SETUP.toByte()) + seed + pass.encode()

    fun isValidAt(nowMinutes: Int) = nowMinutes < pass.validUntil

    companion object {
        /** Null unless the pass is signed by [root] and is for [seed]'s own key. Does not check the time. */
        fun decode(bytes: ByteArray, root: ByteArray): CoordinatorSetup? {
            if (bytes.size != 1 + KEY + CoordinatorPass.SIZE || bytes.u8(0) != KIND_SETUP) return null
            val seed = bytes.copyOfRange(1, 1 + KEY)
            val pass = CoordinatorPass.decode(bytes.copyOfRange(1 + KEY, bytes.size), root) ?: return null
            return CoordinatorSetup(seed, pass).takeIf { ResponderKeys.publicKey(seed).contentEquals(pass.publicKey) }
        }
    }
}

/** What happened when a phone scanned a responder list. */
enum class ListChoice { LOADED, SAME, OLDER, EXPIRED, INVALID }

class ListScan(val choice: ListChoice, val list: ResponderList?)

/** The coordinator's signed list of responders. A phone is a responder only while its key is in a valid one. */
class ResponderList private constructor(
    val pass: CoordinatorPass,
    val issuedAt: Int,
    val validUntil: Int,
    val responders: List<ResponderCard>,
    private val bytes: ByteArray,
) {
    fun encode() = bytes.copyOf()

    fun isValidAt(nowMinutes: Int) = nowMinutes < validUntil && nowMinutes < pass.validUntil

    fun find(keyId: Int) = responders.find { it.keyId == keyId }

    fun includes(publicKey: ByteArray) = find(ResponderKeys.keyId(publicKey))?.publicKey?.contentEquals(publicKey) == true

    companion object {
        private const val HEADER = 1 + CoordinatorPass.SIZE + 3 + 3 + 1

        fun sign(setup: CoordinatorSetup, responders: List<ResponderCard>, issuedAt: Int, validUntil: Int): ResponderList {
            require(responders.size in 1..Enrolment.MAX)
            require(responders.map { it.keyId }.toSet().size == responders.size) { "two keys share a key ID" }
            require(issuedAt in 0..MAX_UINT24 && validUntil in issuedAt..setup.pass.validUntil)
            val signed = byteArrayOf(KIND_LIST.toByte()) + setup.pass.encode() +
                ByteArray(7).also {
                    it.put(0, 3, issuedAt)
                    it.put(3, 3, validUntil)
                    it.put(6, 1, responders.size)
                } + responders.flatMap { it.entry().toList() }
            val bytes = signed + sign(setup.seed, signed)
            return ResponderList(setup.pass, issuedAt, validUntil, responders, bytes)
        }

        /** Null unless well formed, signed by its coordinator, and the coordinator is approved by [root]. Does not check the time. */
        fun decode(bytes: ByteArray, root: ByteArray): ResponderList? {
            if (bytes.size < HEADER + SIGNATURE || bytes.u8(0) != KIND_LIST) return null
            val pass = CoordinatorPass.decode(bytes.copyOfRange(1, 1 + CoordinatorPass.SIZE), root) ?: return null
            val signedSize = bytes.size - SIGNATURE
            if (!verify(pass.publicKey, bytes.copyOf(signedSize), bytes.copyOfRange(signedSize, bytes.size))) return null
            val at = 1 + CoordinatorPass.SIZE
            val issuedAt = bytes.uint(at, 3)
            val validUntil = bytes.uint(at + 3, 3)
            val count = bytes.u8(at + 6)
            if (count !in 1..Enrolment.MAX || validUntil !in issuedAt..pass.validUntil) return null
            val reader = Reader(bytes.copyOf(signedSize), HEADER)
            val responders = List(count) { reader.card() ?: return null }
            if (!reader.atEnd || responders.map { it.keyId }.toSet().size != count) return null
            return ResponderList(pass, issuedAt, validUntil, responders, bytes.copyOf())
        }

        /** Decides whether a scanned list replaces [current]. A valid one replaces it unless it was issued earlier. */
        fun choose(scanned: ByteArray, current: ResponderList?, root: ByteArray, nowMinutes: Int): ListScan {
            val list = decode(scanned, root) ?: return ListScan(ListChoice.INVALID, null)
            val choice = when {
                !list.isValidAt(nowMinutes) -> ListChoice.EXPIRED
                current != null && current.bytes.contentEquals(list.bytes) -> ListChoice.SAME
                current != null && current.isValidAt(nowMinutes) && list.issuedAt < current.issuedAt -> ListChoice.OLDER
                else -> ListChoice.LOADED
            }
            return ListScan(choice, list)
        }
    }
}

enum class AddResult { ADDED, ALREADY_ADDED, SAME_KEY_ID, FULL }

class Added(val result: AddResult, val cards: List<ResponderCard>)

/** The coordinator's list before it is signed. */
object Enrolment {
    /** Keeps a full list small enough to scan from a phone screen. */
    const val MAX = 20

    fun add(cards: List<ResponderCard>, card: ResponderCard): Added {
        val clash = cards.find { it.keyId == card.keyId }
        val result = when {
            clash != null && clash.publicKey.contentEquals(card.publicKey) -> AddResult.ALREADY_ADDED
            clash != null -> AddResult.SAME_KEY_ID // replies could not tell the two apart
            cards.size >= MAX -> AddResult.FULL
            else -> AddResult.ADDED
        }
        return Added(result, if (result == AddResult.ADDED) cards + card else cards)
    }
}

/** Reads responder entries: a key, a name length and a name. */
private class Reader(private val bytes: ByteArray, private var at: Int) {
    val atEnd get() = at == bytes.size

    fun card(): ResponderCard? {
        if (at + KEY + 1 > bytes.size) return null
        val key = bytes.copyOfRange(at, at + KEY)
        val length = bytes.u8(at + KEY)
        val start = at + KEY + 1
        if (length !in 1..ResponderCard.MAX_NAME_BYTES || start + length > bytes.size) return null
        val name = try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, start, length)).toString()
        } catch (_: CharacterCodingException) {
            return null
        }
        at = start + length
        return ResponderCard(key, name)
    }
}

private fun sign(seed: ByteArray, data: ByteArray): ByteArray = Ed25519Signer().run {
    init(true, Ed25519PrivateKeyParameters(seed, 0))
    update(data, 0, data.size)
    generateSignature()
}

private fun verify(publicKey: ByteArray, data: ByteArray, signature: ByteArray): Boolean {
    val key = try {
        Ed25519PublicKeyParameters(publicKey, 0)
    } catch (_: IllegalArgumentException) {
        return false
    }
    return Ed25519Signer().run {
        init(false, key)
        update(data, 0, data.size)
        verifySignature(signature)
    }
}
