package org.sanket.core.trust

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.sanket.core.protocol.Ack
import org.sanket.core.protocol.AckStatus
import org.sanket.core.protocol.ResponderKeys

class TrustTest {
    private val now = 1_000_000
    private val day = 24 * 60

    private fun seed(n: Int) = ByteArray(32) { (it * 7 + n).toByte() }

    private val rootSeed = seed(1)
    private val root = ResponderKeys.publicKey(rootSeed)
    private val coordinatorSeed = seed(2)
    private val setup = CoordinatorSetup(
        coordinatorSeed,
        CoordinatorPass.issue(rootSeed, ResponderKeys.publicKey(coordinatorSeed), validUntil = now + 30 * day),
    )
    private val asha = seed(3)
    private val ravi = seed(4)
    private val stranger = seed(5)

    private fun card(seed: ByteArray, name: String) = ResponderCard(ResponderKeys.publicKey(seed), name)

    private val list = ResponderList.sign(
        setup, listOf(card(asha, "Asha, NDRF 2"), card(ravi, "रवि")), issuedAt = now, validUntil = now + 7 * day,
    )

    private fun reply(seed: ByteArray, sequence: Int, status: AckStatus = AckStatus.ACCEPTED, incident: Int = 0x0A0B0C0D) =
        Ack.sign(seed, incident, 0, status, sequence, now)

    // Cards and QR text

    @Test
    fun `a responder card survives the QR text`() {
        val text = QrText.encode(card(asha, "Asha, NDRF 2").encode())
        assertTrue(text.startsWith("SANKET:"))
        val back = ResponderCard.decode(QrText.decode(text)!!)!!
        assertArrayEquals(ResponderKeys.publicKey(asha), back.publicKey)
        assertEquals("Asha, NDRF 2", back.name)
    }

    @Test
    fun `text that is not a Sanket QR code is refused`() {
        assertNull(QrText.decode("https://example.com"))
        assertNull(QrText.decode("SANKET:***"))
        assertNull(QrText.decode("SANKET:"))
    }

    @Test
    fun `a broken responder card is refused`() {
        val good = card(asha, "Asha").encode()
        assertNull(ResponderCard.decode(good.copyOf(good.size - 1)), "cut short")
        assertNull(ResponderCard.decode(good + 0), "bytes left over")
        assertNull(ResponderCard.decode(good.copyOf().also { it[0] = 0x53 }), "another kind of card")
        val badUtf8 = good.copyOf().also { it[34] = 0xC3.toByte(); it[35] = 0x28 }
        assertNull(ResponderCard.decode(badUtf8), "not UTF-8")
        val noName = good.copyOf(34).also { it[33] = 0 }
        assertNull(ResponderCard.decode(noName), "empty name")
    }

    @Test
    fun `a name is cut to 24 bytes without breaking a character`() {
        val name = ResponderCard.fitName("  रविन्द्र कुमार सिंह  ")
        assertTrue(name.toByteArray().size <= 24)
        assertTrue("रविन्द्र कुमार सिंह".startsWith(name))
        assertEquals("Asha", ResponderCard.fitName(" Asha \n"))
        assertThrows<IllegalArgumentException> { ResponderCard(ResponderKeys.publicKey(asha), "") }
        assertThrows<IllegalArgumentException> { ResponderCard(ResponderKeys.publicKey(asha), "x".repeat(25)) }
    }

    // Coordinator pass and setup

    @Test
    fun `a coordinator setup survives the QR text and checks out`() {
        val back = CoordinatorSetup.decode(QrText.decode(QrText.encode(setup.encode()))!!, root)!!
        assertArrayEquals(coordinatorSeed, back.seed)
        assertTrue(back.isValidAt(now))
        assertFalse(back.isValidAt(now + 30 * day))
    }

    @Test
    fun `a coordinator setup from another root, or with the wrong seed, is refused`() {
        assertNull(CoordinatorSetup.decode(setup.encode(), ResponderKeys.publicKey(stranger)))
        val swapped = CoordinatorSetup(stranger, setup.pass)
        assertNull(CoordinatorSetup.decode(swapped.encode(), root))
    }

    // Responder lists

    @Test
    fun `a signed list survives the QR text`() {
        val back = ResponderList.decode(QrText.decode(QrText.encode(list.encode()))!!, root)!!
        assertEquals(listOf("Asha, NDRF 2", "रवि"), back.responders.map { it.name })
        assertEquals(now, back.issuedAt)
        assertEquals(now + 7 * day, back.validUntil)
        assertEquals("रवि", back.find(ResponderKeys.keyId(ResponderKeys.publicKey(ravi)))?.name)
    }

    @Test
    fun `changing any byte of a list makes it fail`() {
        val bytes = list.encode()
        for (index in bytes.indices) {
            val changed = bytes.copyOf().also { it[index] = (it[index].toInt() xor 1).toByte() }
            assertNull(ResponderList.decode(changed, root), "byte $index")
        }
        assertNull(ResponderList.decode(bytes + 0, root), "bytes left over")
        assertNull(ResponderList.decode(bytes.copyOf(bytes.size - 1), root), "cut short")
    }

    @Test
    fun `a list from a coordinator that the root did not approve is refused`() {
        val fakeRoot = seed(9)
        val fake = CoordinatorSetup(
            coordinatorSeed,
            CoordinatorPass.issue(fakeRoot, ResponderKeys.publicKey(coordinatorSeed), now + day),
        )
        val forged = ResponderList.sign(fake, listOf(card(stranger, "Mallory")), now, now + day)
        assertNull(ResponderList.decode(forged.encode(), root))
    }

    @Test
    fun `a list stops counting when it or its pass runs out`() {
        assertTrue(list.isValidAt(now + 7 * day - 1))
        assertFalse(list.isValidAt(now + 7 * day))
        assertThrows<IllegalArgumentException> {
            ResponderList.sign(setup, listOf(card(asha, "Asha")), now, now + 31 * day)
        }
    }

    @Test
    fun `a list cannot hold two keys with the same key ID`() {
        val seen = HashMap<Int, ByteArray>()
        var n = 100
        var pair: Pair<ByteArray, ByteArray>? = null
        while (pair == null) {
            val s = seed(n++)
            val id = ResponderKeys.keyId(ResponderKeys.publicKey(s))
            pair = seen[id]?.let { it to s }
            seen[id] = s
        }
        assertThrows<IllegalArgumentException> {
            ResponderList.sign(setup, listOf(card(pair.first, "One"), card(pair.second, "Two")), now, now + day)
        }
        val one = card(pair.first, "One")
        assertEquals(AddResult.SAME_KEY_ID, Enrolment.add(listOf(one), card(pair.second, "Two")).result)
    }

    @Test
    fun `enrolment adds new responders and refuses repeats`() {
        val first = Enrolment.add(emptyList(), card(asha, "Asha"))
        assertEquals(AddResult.ADDED, first.result)
        assertEquals(AddResult.ALREADY_ADDED, Enrolment.add(first.cards, card(asha, "Asha again")).result)
        val full = (0 until Enrolment.MAX).map { card(seed(200 + it), "R$it") }
        assertEquals(AddResult.FULL, Enrolment.add(full, card(asha, "Asha")).result)
        assertEquals(Enrolment.MAX, full.size)
    }

    @Test
    fun `a full list still fits in one QR code`() {
        val full = (0 until Enrolment.MAX).map { card(seed(300 + it), "x".repeat(24)) }
        val text = QrText.encode(ResponderList.sign(setup, full, now, now + 7 * day).encode())
        assertTrue(text.length <= 2_000, "${text.length} characters")
    }

    @Test
    fun `a phone keeps the newest valid list`() {
        val newer = ResponderList.sign(setup, listOf(card(asha, "Asha")), now + 60, now + 7 * day)
        assertEquals(ListChoice.LOADED, ResponderList.choose(list.encode(), null, root, now).choice)
        assertEquals(ListChoice.LOADED, ResponderList.choose(newer.encode(), list, root, now + 61).choice)
        val sameMinute = ResponderList.sign(setup, listOf(card(ravi, "Ravi")), now, now + 7 * day)
        assertEquals(ListChoice.LOADED, ResponderList.choose(sameMinute.encode(), list, root, now).choice)
        val shortLived = ResponderList.sign(setup, listOf(card(ravi, "Ravi")), now + 5, now + 10)
        assertEquals(ListChoice.LOADED, ResponderList.choose(list.encode(), shortLived, root, now + 20).choice, "kept list expired")
        assertEquals(ListChoice.OLDER, ResponderList.choose(list.encode(), newer, root, now + 61).choice)
        assertEquals(ListChoice.SAME, ResponderList.choose(list.encode(), list, root, now).choice)
        assertEquals(ListChoice.EXPIRED, ResponderList.choose(list.encode(), null, root, now + 8 * day).choice)
        assertEquals(ListChoice.INVALID, ResponderList.choose(byteArrayOf(0x53), null, root, now).choice)
    }

    @Test
    fun `a phone is a responder only if its own key is in the list`() {
        assertTrue(list.includes(ResponderKeys.publicKey(asha)))
        assertFalse(list.includes(ResponderKeys.publicKey(stranger)))
    }

    // Replies, as docs/05-test-and-demo.md describes them

    @Test
    fun `a reply from an enrolled responder is verified`() {
        val checked = ReplyChecker(list, now).check(reply(asha, 1))
        assertEquals(ReplyResult.VERIFIED, checked.result)
        assertEquals("Asha, NDRF 2", checked.responder?.name)
    }

    @Test
    fun `a reply from a key that is not enrolled is unverified`() {
        assertEquals(ReplyResult.UNVERIFIED, ReplyChecker(list, now).check(reply(stranger, 1)).result)
    }

    @Test
    fun `with no list, or an expired one, every reply is unverified`() {
        assertEquals(ReplyResult.UNVERIFIED, ReplyChecker(null, now).check(reply(asha, 1)).result)
        assertEquals(ReplyResult.UNVERIFIED, ReplyChecker(list, now + 7 * day).check(reply(asha, 1)).result)
    }

    @Test
    fun `an altered reply is rejected`() {
        val body = reply(asha, 1).body
        for (index in body.indices.filter { it !in 7..8 }) { // bytes 7 and 8 are the key ID
            val changed = body.copyOf().also { it[index] = (it[index].toInt() xor 1).toByte() }
            val ack = Ack.decode(changed, 0x0A0B0C0D) ?: continue // some changes are already malformed
            assertEquals(ReplyResult.REJECTED, ReplyChecker(list, now).check(ack).result, "byte $index")
        }
    }

    @Test
    fun `an old sequence number is ignored`() {
        val checker = ReplyChecker(list, now)
        assertEquals(ReplyResult.VERIFIED, checker.check(reply(asha, 5, AckStatus.ON_THE_WAY)).result)
        assertEquals(ReplyResult.OLD, checker.check(reply(asha, 3, AckStatus.CANNOT_TAKE)).result)
        assertEquals(ReplyResult.OLD, checker.check(reply(asha, 5, AckStatus.ON_THE_WAY)).result)
        assertEquals(ReplyResult.VERIFIED, checker.check(reply(asha, 6, AckStatus.RESOLVED)).result)
    }

    @Test
    fun `sequence numbers are kept per responder and per incident`() {
        val checker = ReplyChecker(list, now)
        assertEquals(ReplyResult.VERIFIED, checker.check(reply(asha, 5)).result)
        assertEquals(ReplyResult.VERIFIED, checker.check(reply(ravi, 1)).result)
        assertEquals(ReplyResult.VERIFIED, checker.check(reply(asha, 2, incident = 7)).result)
    }

    @Test
    fun `a rejected or unverified reply does not use up a sequence number`() {
        val checker = ReplyChecker(list, now)
        val forged = reply(asha, 9).body.copyOf().also { it[20] = (it[20].toInt() xor 1).toByte() }
        assertEquals(ReplyResult.REJECTED, checker.check(Ack.decode(forged, 0x0A0B0C0D)!!).result)
        assertEquals(ReplyResult.VERIFIED, checker.check(reply(asha, 2)).result)
    }
}
