# Technical design

The app is one Android project with a pure Kotlin core, so most logic can be tested on a laptop without phones.

## Approaches considered

| Approach | Strength | Weakness | Decision |
| --- | --- | --- | --- |
| Bluetooth broadcasts | No pairing; tiny messages repeat many times | Small payload; timing is ours to manage | **Proposed** |
| Google Nearby Connections | Quick to start; larger payloads | Phones must connect; less control over relaying | Fallback |
| Direct Bluetooth connections | Larger messages | Links drop at the edge of range | Not used |

## Code modules

| Module | Contains | Android code? |
| --- | --- | --- |
| `:core` | Message encoder, splitting, relay rules, simulated transport, urgency, text rules, signatures, duplicate grouping | No |
| `:mesh` | Bluetooth sending and scanning | Yes |
| `:app` | Compose screens, foreground service, Room database, speech, AI, location | Yes |
| `:rangetest` | Throwaway range-test app | Yes |
| `:tools` | The organisation's root key tool. Runs on a computer, never in the app | No |

Everything above the radio depends on one interface. The simulated version runs many virtual phones in unit tests.

```kotlin
interface MeshTransport {
    val received: Flow<ReceivedFrame>   // bytes, signal strength, radio address, time
    suspend fun broadcast(frame: ByteArray, durationMs: Long)
    fun start()
    fun stop()
}
```

## Platform choices

| Item | Choice |
| --- | --- |
| Minimum Android | 12 (API 31) for the first version; lower later to reach older phones |
| Storage | Room |
| Signatures | Ed25519 through Bouncy Castle, the same code on phone and laptop |
| Private key | Encrypted with an Android Keystore key |
| Speech | `SpeechRecognizer.createOnDeviceSpeechRecognizer`, `hi-IN` and `en-IN`. Typing is always one tap away. Vosk is added only if the team's phones turn out to have no offline Hindi pack |
| AI model | Gemma 3 1B through LiteRT-LM, loaded before the event and not inside the app file |

Gemma 3 1B is [529 MB, and Google recommends at least 4 GB of memory](https://developers.googleblog.com/en/gemma-3-on-mobile-and-web-with-google-ai-edge/). Phones below that use rules only.

## Bluetooth

1. Broadcast with `startAdvertisingSet`: legacy mode, not connectable, high power, about 100 ms interval.
2. Put the message in manufacturer data under company ID `0xFFFF`, which is for testing only. A public release needs an assigned ID.
3. Scan with a filter on that ID, because Android stops unfiltered scans when the screen turns off.
4. Use one broadcast set and swap its contents from the relay queue.
5. Restart the scan about every 8 minutes, because Android downgrades very long scans. Never start more than 5 scans in 30 seconds.
6. Check `isLeCodedPhySupported()` and `isLeExtendedAdvertisingSupported()` before offering long-range mode. These checks come with [Android 8.0 and later](https://source.android.com/docs/core/connect/bluetooth/ble_advertising).

Confirm the scan timings on the real phones, because phone makers change them.

**Permissions:** `BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT`, `ACCESS_FINE_LOCATION`, `RECORD_AUDIO`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `WAKE_LOCK`.

The relay runs as a `connectedDevice` foreground service. It keeps the processor awake, because the repeat timers stop when it sleeps. The battery cost must be measured. Android requires [its own manifest permission and a granted Bluetooth permission](https://developer.android.com/develop/background-work/services/fgs/service-types) first. iQOO, Vivo, Xiaomi and similar phones may also need auto-start enabled by hand.

## Understanding the message

1. Rules always run first, on typed or spoken text. They match English, Hinglish and Devanagari keywords, number words and negation such as "koi fasa nahi".
2. If the model is ready, it returns fixed-format JSON within 8 seconds (raised from 5 on 18 December: on the emulator answers took 4.1 to 5.0 seconds). Anything late or invalid is dropped. The SOS form is usable throughout, and suggestions appear when ready.
3. The model may add chips, marked "suggested". The person must tap one to add it. It may not remove or change what the rules found, and it may never suggest "reports safe".
4. The survivor edits and confirms. Only confirmed values are sent.

```json
{"needs":["rescue","medical"],"affected":3,"injured":1,"flags":[],"floor":3,"place":null}
```

## Urgency rules

The first matching row wins. Have a medical or rescue professional review this table before any real use.

| Urgency | Condition |
| --- | --- |
| Critical | Severe bleeding, oxygen need, breathing trouble or unconscious, or Rescue with anyone injured |
| High | Any other Rescue, insulin need, pregnancy, or anyone injured |
| Moderate | Any other Medical, Water, an infant, elderly or mobility flag, or no need chosen |
| Low | Only Food, Shelter or Other, in any mix, or only "reports safe" |

A message that reports safe but also asks for help gets the urgency of that help. "Reports safe" alone is Low, is shown as "Reports safe", and stays visible. The test set calls this "Safe".

Receiving phones recalculate urgency from the contents and ignore a mismatched value. Within a level, older requests come first, so nobody waits forever.

## Possible duplicates

Two reports are grouped when all three are true:

- They were created within 60 minutes of each other.
- They share at least one need.
- Their positions are within 150 m, or their place descriptions share a distinctive word. Two positions clearly further apart never match.

The group shows how many different sender tags reported it. That count is a hint, not proof, because tags can be faked.

## Stored data

| Table | Main fields |
| --- | --- |
| `frame` | key, bytes, own or received, time received, time first heard repeated |
| `ack` | incident id, responder key id, sequence, status, verified, time |
| `responder_key` | key id, public key, name, team, enrolled time |
| `duplicate_group` | group id, incident ids, split by user |

Incidents, places and replies are worked out from the `frame` rows, so there is no second copy to fall out of step. Rows are never deleted. After a restart, the relay queue is rebuilt from them, and each message keeps its age. Age uses this phone's clock, which must stay roughly right across a restart.

## Trust

1. The organisation makes one root key on its computer with `:tools`. The private half stays in a file there and is never committed. The public half is built into the app, so a forged list is rejected.
2. The computer gives the coordinator's phone a key and a pass signed by the root, as a QR code shown once on screen.
3. Each responder phone creates its own key pair. The private key never leaves the phone.
4. Before the event, the coordinator scans each responder's QR code.
5. The coordinator's phone signs the list of responder public keys, valid for 7 days. Every phone loads that list by QR code.
6. An acknowledgement from a key outside the list is shown as unverified.

Private keys on phones are encrypted with an AES key kept in the Android Keystore. The exact card bytes and checks are in `03-message-protocol.md`, under "Trust cards".

## Known limits

| Limit | Effect | Handling |
| --- | --- | --- |
| SOS messages are unsigned | Anyone can send or alter a false report | Shown as unverified claims; limits per sender tag and radio address |
| A reply covers the incident ID and revision, not the SOS contents | Someone can copy an SOS ID with false details, and the real sender may see "Acknowledged" for a report the responder saw differently | Both versions are kept and marked as conflicting; stated openly. A fix needs a new message format |
| Relay phones hide an SOS but do not encrypt it | Its owner sees no details, but someone with technical skill could still read them | Never claim that nobody can read it |
| Messages are not encrypted | Nearby phones can read location and health flags | Clear notice; encryption planned |
| A stolen responder phone stays trusted | It can send valid replies until lists are updated | Short-lived lists; stated openly |
| Replies can be checked only on phones that scanned the list beforehand | A survivor whose phone never loaded the list sees every reply as unverified, so their status never reaches "Acknowledged" | Load the list during preparedness drills; stated openly. Sending the list over Bluetooth would need a new message type |
| Lists rely on phone clocks | A phone with a clock set far ahead treats a valid list as expired | Expiry only removes trust, never adds it |
| The coordinator's private key is shown once as a QR code | Anyone who photographs that screen could sign lists until the pass expires | Show it privately; passes last 30 days by default |
| Losing the root key file | No new coordinator passes can be made | Keep a backup; otherwise make a new root and rebuild the app |
| Radio flooding | An attacker can jam a small area | Cannot be prevented in an app |
| Battery use | Constant scanning drains the phone | Measured in testing; slower repeats below 15% |
