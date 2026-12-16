package org.sanket.core.protocol

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.random.Random

private fun hex(text: String) =
    text.filterNot { it.isWhitespace() }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

private fun ByteArray.hex() = joinToString(" ") { "%02x".format(it) }

private fun ByteArray.with(index: Int, value: Int) = copyOf().also { it[index] = value.toByte() }

/** The vectors in docs/03-message-protocol.md. */
class ProtocolTest {
    private val incident = 0xA1B2C3D4.toInt()
    private val created = minutesSinceEpoch(Instant.parse("2026-12-17T06:00:00Z"))

    private val sos = Sos(
        incidentId = incident,
        senderTag = 0x5E21,
        needs = setOf(Need.RESCUE, Need.MEDICAL),
        placeTextFollows = true,
        affected = 3,
        injured = 1,
        urgency = Urgency.CRITICAL,
        revision = 0,
        location = Location(LocationSource.LIVE, 28.6139, 77.2090, Accuracy.UP_TO_30_M, Age.UNDER_5_MIN),
        floor = 3,
        createdMinutes = created,
    )
    private val sosBytes = hex("21 80 a1 b2 c3 d4 5e 21 83 00 00 31 c1 a8 b2 00 b6 e7 77 20 03 07 b2 28")

    private val placeBytes = listOf(
        hex("22 80 a1 b2 c3 d4 3d 02 00 4e 65 61 72 20 53 68 69 76 20 4d 61 6e 64 69"),
        hex("22 80 a1 b2 c3 d4 3d 12 72 2c 20 62 6c 75 65 20 67 61 74 65"),
    )

    private val seed = ByteArray(32) { it.toByte() }
    private val publicKey = hex("03a107bff3ce10be1d70dd18e74bc09967e4d6309ba50d5f1ddc8664125531b8")
    private val signed = hex("23 a1 b2 c3 d4 00 01 56 47 00 01 07 b2 2c")
    private val signature = hex(
        "8e416bf67d0209dff2238b90fc7d9adff92d71e4e68b19e0b7aca4b90901213c" +
            "e2abb62a3ed6b2d9258abd90dda024a913483a35d47e197223bc51de5355830d",
    )
    private val ack = Ack.sign(seed, incident, 0, AckStatus.ACCEPTED, 1, created + 4)

    private fun rejoin(pieces: List<ByteArray>): ByteArray? {
        val rejoiner = Rejoiner()
        return pieces.mapNotNull { rejoiner.add(Frame.decode(it) as Piece) }.lastOrNull()
    }

    // SOS

    @Test
    fun `SOS vector encodes byte for byte`() = assertEquals(sosBytes.hex(), sos.encode().hex())

    @Test
    fun `SOS vector decodes`() {
        val decoded = Frame.decode(sosBytes) as Sos
        assertEquals(28.6139, decoded.location!!.latitude, 0.00002)
        assertEquals(77.2090, decoded.location.longitude, 0.00003)
        assertEquals(sos, decoded.copy(location = sos.location))
    }

    @Test
    fun `an SOS with no details still encodes`() {
        val bare = Sos(incidentId = 1, senderTag = 2, needs = setOf(Need.RESCUE), urgency = Urgency.HIGH, createdMinutes = 0)
        val decoded = Frame.decode(bare.encode()) as Sos
        assertEquals(bare, decoded)
        assertNull(decoded.affected)
        assertNull(decoded.floor)
        assertNull(decoded.location)
    }

    @Test
    fun `every need and flag has its own bit`() {
        Need.entries.forEachIndexed { bit, need ->
            assertEquals(1 shl bit, sos.copy(needs = setOf(need), placeTextFollows = false).encode()[8].toInt() and 0xFF)
        }
        Flag.entries.forEachIndexed { bit, flag ->
            val bytes = sos.copy(flags = setOf(flag)).encode()
            assertEquals(1 shl bit, ((bytes[9].toInt() and 0xFF) shl 8) or (bytes[10].toInt() and 0xFF))
            assertEquals(setOf(flag), (Frame.decode(bytes) as Sos).flags)
        }
    }

    @Test
    fun `out of range details are limited, never a reason to fail`() {
        val extreme = sos.copy(
            affected = 20, injured = 99, floor = 500, createdMinutes = -5,
            location = sos.location!!.copy(latitude = 200.0, longitude = -999.0),
        )
        val decoded = Frame.decode(extreme.encode()) as Sos
        assertEquals(15, decoded.affected)
        assertEquals(15, decoded.injured)
        assertEquals(126, decoded.floor)
        assertEquals(0, decoded.createdMinutes)
        assertEquals(90.0, decoded.location!!.latitude)
        assertEquals(-180.0, decoded.location.longitude)

        val broken = sos.copy(location = sos.location.copy(latitude = Double.NaN))
        assertNull((Frame.decode(broken.encode()) as Sos).location)
    }

    @Test
    fun `roof and basement floors survive`() {
        listOf(Sos.ROOF, -2, 0, 126).forEach {
            assertEquals(it, (Frame.decode(sos.copy(floor = it).encode()) as Sos).floor)
        }
    }

    @Test
    fun `accuracy and age use the published steps`() {
        assertEquals(Accuracy.UP_TO_10_M, Accuracy.of(10.0))
        assertEquals(Accuracy.UP_TO_30_M, Accuracy.of(10.1))
        assertEquals(Accuracy.UP_TO_2_KM, Accuracy.of(2000.0))
        assertEquals(Accuracy.OVER_2_KM, Accuracy.of(2000.1))
        assertEquals(Accuracy.UNKNOWN, Accuracy.of(null))
        assertEquals(Accuracy.UNKNOWN, Accuracy.of(Double.NaN))
        assertEquals(Age.UNDER_5_MIN, Age.ofMinutes(4))
        assertEquals(Age.UNDER_30_MIN, Age.ofMinutes(5))
        assertEquals(Age.UNDER_3_DAYS, Age.ofMinutes(3 * 24 * 60 - 1))
        assertEquals(Age.THREE_DAYS_OR_MORE, Age.ofMinutes(3 * 24 * 60))
        assertEquals(Age.UNKNOWN, Age.ofMinutes(-1))
        assertEquals(Age.UNKNOWN, Age.ofMinutes(null))
    }

    @Test
    fun `an SOS with reserved codes is kept, not dropped`() {
        assertNull((Frame.decode(sosBytes.with(12, 0xC3)) as Sos).location) // reserved location source
        assertEquals(Accuracy.UNKNOWN, (Frame.decode(sosBytes.with(19, 0xC0)) as Sos).location!!.accuracy)
        assertEquals(emptySet<Flag>(), (Frame.decode(sosBytes.with(9, 0xFF)) as Sos).flags)
    }

    // Malformed input

    @Test
    fun `malformed frames are rejected`() {
        assertNull(Frame.decode(byteArrayOf()))
        assertNull(Frame.decode(sosBytes.copyOf(23)), "short SOS")
        assertNull(Frame.decode(sosBytes.copyOf(25)), "long SOS")
        assertNull(Frame.decode(sosBytes.with(0, 0x41)), "version 2")
        assertNull(Frame.decode(sosBytes.with(0, 0x3F)), "range-test frame")
        assertNull(Frame.decode(sosBytes.with(1, 0x90)), "9 hops left")
        assertNull(Frame.decode(sosBytes.with(1, 0x81)), "hops do not add up to 8")

        val place = placeBytes[0]
        assertNull(Frame.decode(place.copyOf(8)), "no content")
        assertNull(Frame.decode(place.copyOf(20)), "short piece that is not the last")
        assertNull(Frame.decode(place.copyOf(25)), "long piece")
        assertNull(Frame.decode(place.with(7, 0x00)), "no pieces")
        assertNull(Frame.decode(place.with(7, 0x22)), "index past the total")
        assertNull(Frame.decode(place.with(7, 0x07)), "seven place pieces")

        val reply = ack.toPieces()
        assertNull(Frame.decode(reply[0].with(7, 0x04)), "four reply pieces")
        assertNull(Frame.decode(reply[4].copyOf(21)), "short last reply piece")
        assertNull(Frame.decode(reply[4].copyOf(24)), "long last reply piece")
    }

    @Test
    fun `random and damaged input never crashes`() {
        val random = Random(1)
        val rejoiner = Rejoiner()
        val samples = listOf(sosBytes) + placeBytes + ack.toPieces()
        repeat(200_000) { round ->
            val bytes = if (round % 2 == 0) {
                random.nextBytes(random.nextInt(0, 32))
            } else {
                samples.random(random).let { it.with(random.nextInt(it.size), random.nextInt(256)) }
            }
            val frame = Frame.decode(bytes)
            if (frame is Piece) {
                rejoiner.add(frame)?.let { body ->
                    PlaceText.decode(body)
                    Ack.decode(body, frame.incidentId)?.isSignedBy(publicKey)
                }
            }
            random.nextBytes(random.nextInt(0, 100)).let {
                PlaceText.decode(it)
                Ack.decode(it, incident)
            }
        }
    }

    // Place text

    @Test
    fun `place vector encodes byte for byte and rejoins in any order`() {
        val place = PlaceText(0, "Near Shiv Mandir, blue gate")
        assertEquals(placeBytes.map { it.hex() }, place.toPieces(incident).map { it.hex() })
        assertEquals(place, PlaceText.decode(rejoin(placeBytes)!!))
        assertEquals(place, PlaceText.decode(rejoin(placeBytes.reversed())!!))
    }

    @Test
    fun `long place text is cut to 95 bytes without splitting a character`() {
        assertEquals("a".repeat(95), PlaceText.limited(0, "a".repeat(200))!!.text)
        assertEquals("a".repeat(94), PlaceText.limited(0, "a".repeat(94) + "é")!!.text)
        assertEquals("a".repeat(92), PlaceText.limited(0, "a".repeat(92) + "😀")!!.text)
        // The vowel sign must not be separated from its letter.
        assertEquals("a".repeat(90), PlaceText.limited(0, "a".repeat(90) + "कि")!!.text)

        val hindi = PlaceText.limited(3, "शिव मंदिर के पास नीला गेट दूसरी गली में बड़ा पेड़")!!
        val pieces = hindi.toPieces(incident)
        assertTrue(pieces.size <= 6)
        assertEquals(hindi, PlaceText.decode(rejoin(pieces)!!))
    }

    @Test
    fun `blank place text gives nothing to send`() = assertNull(PlaceText.limited(0, "  "))

    @Test
    fun `invalid place bodies are rejected`() {
        assertNull(PlaceText.decode(byteArrayOf(0)))
        assertNull(PlaceText.decode(byteArrayOf(8, 65)), "revision 8")
        assertNull(PlaceText.decode(byteArrayOf(0, 0xC3.toByte())), "broken UTF-8")
        assertNull(PlaceText.decode(ByteArray(97)), "too long")
    }

    // Rejoining

    @Test
    fun `a missing piece or wrong body check gives nothing`() {
        assertNull(rejoin(placeBytes.take(1)))
        assertNull(rejoin(placeBytes.map { it.with(6, 0x3E) }))
    }

    @Test
    fun `a forged piece cannot block the real reply`() {
        val pieces = ack.toPieces()
        val body = rejoin(listOf(pieces[0].with(20, 0)) + pieces.drop(1) + listOf(pieces[0]))
        assertTrue(Ack.decode(body!!, incident)!!.isSignedBy(publicKey))
    }

    @Test
    fun `old part-finished messages make room for new ones`() {
        val rejoiner = Rejoiner(maxPartial = 2)
        fun piece(id: Int, index: Int) =
            Frame.decode(PlaceText(0, "Near Shiv Mandir, blue gate").toPieces(id)[index]) as Piece
        (1..3).forEach { rejoiner.add(piece(it, 0)) }
        assertNull(rejoiner.add(piece(1, 1)))
        assertNotNull(rejoiner.add(piece(3, 1)))
    }

    // Replies

    @Test
    fun `reply vector signs and splits byte for byte`() {
        assertArrayEquals(publicKey, ResponderKeys.publicKey(seed))
        assertEquals(0x5647, ResponderKeys.keyId(publicKey))
        assertEquals((signed + signature).hex(), ack.body.hex())

        val pieces = ack.toPieces()
        assertEquals(5, pieces.size)
        assertEquals("23 80 a1 b2 c3 d4 55 05 23 a1 b2 c3 d4 00 01 56 47 00 01 07 b2 2c 8e 41", pieces[0].hex())
        assertEquals("23 80 a1 b2 c3 d4 55 45 3a 35 d4 7e 19 72 23 bc 51 de 53 55 83 0d", pieces[4].hex())
        assertEquals((signed + signature).hex(), pieces.flatMap { it.drop(8) }.toByteArray().hex())
    }

    @Test
    fun `reply rejoins, decodes and verifies`() {
        val decoded = Ack.decode(rejoin(ack.toPieces().shuffled(Random(2)))!!, incident)!!
        assertEquals(incident, decoded.incidentId)
        assertEquals(0, decoded.revision)
        assertEquals(AckStatus.ACCEPTED, decoded.status)
        assertEquals(0x5647, decoded.keyId)
        assertEquals(1, decoded.sequence)
        assertEquals(created + 4, decoded.timeMinutes)
        assertTrue(decoded.isSignedBy(publicKey))
    }

    @Test
    fun `changing any byte of a reply makes it invalid`() {
        ack.body.indices.forEach { index ->
            val changed = ack.body.with(index, ack.body[index].toInt() xor 1)
            assertFalse(Ack.decode(changed, incident)?.isSignedBy(publicKey) ?: false, "byte $index")
        }
    }

    @Test
    fun `another key or a malformed key does not verify`() {
        val otherKey = ResponderKeys.publicKey(ByteArray(32) { 9 })
        assertFalse(ack.isSignedBy(otherKey))
        assertFalse(ack.isSignedBy(ByteArray(0)))
        assertFalse(ack.isSignedBy(ByteArray(32) { -1 }))
    }

    @Test
    fun `impossible replies are rejected`() {
        assertNull(Ack.decode(ack.body, incident + 1), "pieces were labelled with another incident")
        assertNull(Ack.decode(ack.body.copyOf(77), incident))
        assertNull(Ack.decode(ack.body.with(0, 0x21), incident))
        assertNull(Ack.decode(ack.body.with(5, 8), incident), "revision 8")
        assertNull(Ack.decode(ack.body.with(6, 5), incident), "status 5")
        assertThrows(IllegalArgumentException::class.java) {
            Ack.sign(seed, incident, 0, AckStatus.SEEN, 0x10000, created)
        }
    }
}
