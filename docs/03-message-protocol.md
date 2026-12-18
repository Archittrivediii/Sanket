# Message protocol v1

Every message piece is at most 24 bytes. With the 4-byte manufacturer header it uses 28 of the 31 bytes in an ordinary Bluetooth broadcast.

Numbers are big-endian. Bits are counted from 0, the lowest.

## SOS message: 24 bytes

| Bytes | Field | Contents |
| --- | --- | --- |
| 0 | Version and type | Top 3 bits version = 1; low 5 bits type = 1 |
| 1 | Hops | Top 4 bits hops left, starting at 8; low 4 bits hops taken |
| 2–5 | Incident ID | Random 32-bit number, kept for the whole incident |
| 6–7 | Sender tag | Random 16-bit number, renewed every 24 hours with no open incident |
| 8 | Needs | 0 rescue, 1 medical, 2 food, 3 water, 4 shelter, 5 other, 6 reports safe, 7 place text follows |
| 9–10 | Flags | 0 insulin, 1 oxygen, 2 severe bleeding, 3 pregnant, 4 infant, 5 elderly, 6 mobility, 7 breathing or unconscious; the rest 0 |
| 11 | People | Top 4 bits affected; low 4 bits injured. Affected 0 = unknown; 15 = 15 or more |
| 12 | Urgency, revision, location source | 2 bits urgency (0 low to 3 critical); 3 bits revision; 3 bits source |
| 13–15 | Latitude | `round((lat + 90) / 180 × 16777215)` |
| 16–18 | Longitude | `round((lon + 180) / 360 × 16777215)` |
| 19 | Accuracy and age | 3 bits accuracy; 3 bits age; 2 bits 0 |
| 20 | Floor | Signed; -128 = unknown; 127 = roof |
| 21–23 | Created | Minutes since 1 Jan 2026, 00:00 UTC |

Position steps are about 1.2 m north–south and at most 2.4 m east–west.

The age is how old the position was when this revision was made, not when the incident was created. A fix under 5 minutes old is sent as a live fix; anything older as last known. A fix more than 5 minutes in the future (a wrong clock) has an unknown age. A position of exactly 0, 0 is never sent, because that is what a broken GPS reports.

| Code | Location source | Accuracy | Age |
| --- | --- | --- | --- |
| 0 | None; ignore bytes 13–19 | up to 10 m | under 5 min |
| 1 | Live fix | up to 30 m | under 30 min |
| 2 | Last known | up to 100 m | under 2 h |
| 3 | Reserved | up to 500 m | under 6 h |
| 4 | Reserved | up to 2 km | under 24 h |
| 5 | Reserved | over 2 km | under 3 days |
| 6 | Reserved | Reserved | 3 days or more |
| 7 | Reserved | Unknown | Unknown |

An incident allows revisions 0 to 7. An edit raises the revision. The app keeps revision 7 for “I am safe”, so an edit after revision 6 starts a new incident. “I am safe” sends only the reports-safe need.

## Split messages: place text and acknowledgement

Both use the same piece format, with up to 16 bytes of content in each.

| Bytes | Field | Contents |
| --- | --- | --- |
| 0 | Version and type | Type 2 = place text; type 3 = acknowledgement |
| 1 | Hops | Same as the SOS |
| 2–5 | Incident ID | The incident it belongs to |
| 6 | Body check | First byte of SHA-256 of the whole body |
| 7 | Piece number | Top 4 bits index from 0; low 4 bits total pieces |
| 8–23 | Content | Up to 16 bytes |

**Place body:** 1 byte revision, then up to 95 bytes of UTF-8 text in at most 6 pieces. That is 95 English letters or about 31 Devanagari characters. Never cut inside a character.

**Acknowledgement body:** 78 bytes, always 5 pieces.

| Bytes | Field |
| --- | --- |
| 0 | `0x23` (version 1, type 3) |
| 1–4 | Incident ID |
| 5 | Incident revision seen |
| 6 | Status: 0 seen, 1 accepted, 2 on the way, 3 resolved, 4 cannot take |
| 7–8 | Responder key ID: first 2 bytes of SHA-256 of the public key |
| 9–10 | Sequence number, raised for every reply from this key |
| 11–13 | Time, in the same minutes as the SOS |
| 14–77 | Ed25519 signature of bytes 0–13 |

The hop byte is outside the signature because relays change it. The coordinator refuses to enrol two keys with the same key ID.

## Receiving and relaying

1. Drop a message with the wrong version, an unknown type, a bad length or an impossible value.
2. Two messages are the same only if every byte except the hop byte matches. An altered copy is therefore kept beside the real one, and can neither replace nor block it.
3. If it is new, save it with one hop fewer left and one more taken. Show it even when no hops remain, but do not repeat it.
4. If it is a repeat with more hops left, keep the higher count.
5. Wait a random 100 to 500 ms, then broadcast for 3 seconds.
6. Repeat using the schedule below. Skip one turn if three other radio addresses repeated it since the last turn; never skip twice in a row.
7. Choose the next message in this order:
   - Every fourth turn goes to the longest-waiting message.
   - Otherwise, acknowledgements and SOS messages take turns when both are waiting. One acknowledgement is 5 pieces, so sending them all first would hold back new SOS messages.
   - SOS messages go by urgency. Among equals, the longest-waiting goes first. An older revision goes after all current ones.
   - Place text goes last.
8. Keep repeating at most three incidents per sender tag at normal priority. Further ones from that tag go after everything else, but are still shown and repeated.

| Age on this phone | Repeat about every |
| --- | --- |
| First 2 minutes | 10 seconds |
| Up to 30 minutes | 30 seconds |
| Up to 6 hours | 2 minutes |
| After 6 hours | 10 minutes, then stop at 24 hours |

These are targets. When many messages wait, the queue order decides and intervals stretch. Expiry uses the time since this phone received the message, since offline clocks can be wrong.

**Impossible values in step 1:**

- Any message: hops left above 8, or hops left plus hops taken not equal to 8.
- Split messages: no content, a piece number past the total, more than 6 place pieces, a reply without exactly 5 pieces, or a piece of the wrong length. Only the last piece may be shorter than 16 bytes.
- Rejoined bodies: a wrong body check, a revision above 7, an unknown reply status, text that is not valid UTF-8, or a reply for a different incident from the one on its pieces.

Never drop an SOS because of its details. Read a reserved location source as no location, a reserved accuracy as unknown, and ignore reserved flag bits. Relays change only the hop byte and pass the rest on as received.

**Rejoining:** the newest copy of each piece replaces the older one, so the sender's repeats can correct a forged piece.

**Same incident ID, but a different sender tag or different contents in the same revision:** keep both and mark them as conflicting. Never overwrite the first.

**Verified reply:** accept a sequence number only if it is higher than the last one from that key for that incident. “Seen” does not stop relaying. “Resolved” ends repeats of the SOS revisions the responder saw, after the reply has been passed on. It does not end repeats of a newer revision, or of an incident marked as conflicting.

**Demo builds only:** add one byte at the end with the transmitting phone’s number, so each phone can ignore all but its chosen neighbours.

## Trust cards: QR codes for enrolment

These never go over Bluetooth. They pass from screen to camera as QR codes. Each QR code holds the text `SANKET:` and then the card's bytes in URL-safe Base64 without padding. Byte 0 says which card it is. Times are in the same minutes as the SOS. Names are UTF-8, 1 to 24 bytes, and never cut inside a character.

**Responder card** (`0x51`): a responder's phone shows it, and the coordinator scans it. It is not signed: the coordinator checks the person face to face.

| Bytes | Field |
| --- | --- |
| 0 | `0x51` |
| 1–32 | Responder's Ed25519 public key |
| 33 | Name length *n* |
| 34 to 33+*n* | Name |

**Coordinator pass** (`0x52`, 100 bytes): made on the organisation's computer and signed with the root key. The root public key is built into the app.

| Bytes | Field |
| --- | --- |
| 0 | `0x52` |
| 1–32 | Coordinator's Ed25519 public key |
| 33–35 | Valid until |
| 36–99 | Root's Ed25519 signature of bytes 0–35 |

**Coordinator setup** (`0x54`, 133 bytes): shown once on the organisation's computer and scanned by the coordinator's phone. Byte 0 is `0x54`, bytes 1–32 are the coordinator's private seed, and bytes 33–132 are its pass. It is secret: never save it as a file, photo or screenshot.

**Responder list** (`0x53`): the coordinator's phone shows it, and every other phone scans it.

| Bytes | Field |
| --- | --- |
| 0 | `0x53` |
| 1–100 | Coordinator pass |
| 101–103 | Issued at |
| 104–106 | Valid until |
| 107 | Number of responders, 1 to 20 |
| then, for each | 32-byte public key, 1-byte name length, name |
| last 64 | Coordinator's signature of every byte before it |

**Checking a list.** Refuse it if any of these is true:

- The pass is not signed by the built-in root key.
- The list is not signed by the key in its pass.
- This phone's clock is past the pass's or the list's valid-until time.
- The list is valid for longer than its pass.
- Two responders share a key ID, the count is outside 1 to 20, a name is empty, too long or not valid UTF-8, or there are bytes left over.

A phone keeps one list. A valid list issued at the same time or later replaces it; one issued earlier is refused, unless the kept list has expired. The coordinator makes lists valid for 7 days, and never past its pass.

**Roles.** A phone is a responder only while its own public key is in its valid list. A phone is a coordinator while it holds a coordinator setup whose pass is valid. Only these phones may show other people's SOS details (R13).

**Checking a reply.** Take replies in the order this phone received them.

| Case | Result |
| --- | --- |
| No valid list on this phone | Unverified |
| Key ID not in the list | Unverified |
| Key ID in the list, but the signature fails | Rejected: not shown, not counted |
| Valid, but the sequence number is not higher than the last verified one from that key for that incident | Old: ignored |
| Valid, with a higher sequence number | Verified |

Only a verified reply may change an SOS status.

## Test vectors

A reference script generated these. The Kotlin encoder must produce exactly the same bytes.

**SOS:** 3 people, 1 injured, floor 3, Rescue and Medical, Critical, place text follows, live fix at 28.6139, 77.2090, up to 30 m, under 5 min, 17 Dec 2026 06:00 UTC, sender tag `5E21`.

```
21 80 a1 b2 c3 d4 5e 21 83 00 00 31 c1 a8 b2 00 b6 e7 77 20 03 07 b2 28
```

**Place text:** revision 0, “Near Shiv Mandir, blue gate”.

```
22 80 a1 b2 c3 d4 3d 02 00 4e 65 61 72 20 53 68 69 76 20 4d 61 6e 64 69
22 80 a1 b2 c3 d4 3d 12 72 2c 20 62 6c 75 65 20 67 61 74 65
```

**Acknowledgement:** accepted, sequence 1, four minutes later. The private seed is bytes `00` to `1f`, for tests only.

```
public key  03a107bff3ce10be1d70dd18e74bc09967e4d6309ba50d5f1ddc8664125531b8
key ID      5647
signed      23 a1 b2 c3 d4 00 01 56 47 00 01 07 b2 2c
signature   8e416bf67d0209dff2238b90fc7d9adff92d71e4e68b19e0b7aca4b90901213c
            e2abb62a3ed6b2d9258abd90dda024a913483a35d47e197223bc51de5355830d
piece 0     23 80 a1 b2 c3 d4 55 05 23 a1 b2 c3 d4 00 01 56 47 00 01 07 b2 2c 8e 41
piece 4     23 80 a1 b2 c3 d4 55 45 3a 35 d4 7e 19 72 23 bc 51 de 53 55 83 0d
```
