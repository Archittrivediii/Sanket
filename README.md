# Sanket

Sanket (संकेत, "signal") is a native Android app that carries an SOS from phone to phone over Bluetooth, with no SIM signal, Wi-Fi, internet or satellite link. Every phone running it passes messages on, so an SOS can reach a rescuer several phones away, and a signed reply can come back. It is an entry for Round 2 of the iQOO Builders Cup.

## What it does

- **Send an SOS in seconds.** Hold the button for 2 seconds, or speak or type it in Hindi, Hinglish or English. Fixed rules on the phone turn the words into needs, number of people, injuries and floor, with no internet.
- **24 bytes, any Android phone.** Each SOS fits in an ordinary Bluetooth broadcast, which any Android 12+ phone can send and hear, even while locked.
- **Relay without reading.** Phones in between pass the SOS on automatically. They show only "Carrying 1 SOS for others", with no needs, names or places on their screen.
- **Verified replies.** Rescuers are enrolled with QR codes and a signed list. The survivor's phone shows "Acknowledged" or "Help on the way" only for a reply with a valid signature from an enrolled responder. A fake reply is shown as unverified and changes nothing.
- **Position.** The last known GPS position goes with the SOS, with its age and accuracy. The SOS never waits for GPS, and if location is refused no position is sent.
- **On-device AI, suggestions only.** Gemma 3 1B, through LiteRT-LM, may suggest what the rules missed. The person taps to accept. It never removes anything, never sets urgency and never marks a report safe.
- **Ready check and Hindi.** One screen shows what to allow before a disaster. The whole app is also in Hindi.

## Results on real phones (19 December 2026)

Phones: Motorola G85 (Android 16), OnePlus 10R (Android 15), and a second OnePlus.

| Test | Result |
| --- | --- |
| Range | 30 to 40 m per hop |
| Two hops (A to B to C, about 50 m) | SOS arrived in 45 to 50 s |
| Verified reply | "Acknowledged" on the survivor's phone 25 s after Accept |
| Fake reply | Shown as unverified; status unchanged |
| Locked relay phone | Still relaying after 30 minutes |
| First-time user, no help | Sent an SOS in 10 to 15 s |
| Offline voice, airplane mode | Hindi/Hinglish and English both correct |
| On-device AI | 7.7 s per suggestion on the graphics chip, 1860 MB app memory |
| Every permission refused | No crash; the SOS is saved and sends once allowed |
| Automatic tests | 172 passing |

Text rules on the 30 sentences in [the language test set](docs/06-language-test-set.md): 0 missed Medical or Rescue, needs and numbers right in 30 of 30. The rules were written with these sentences in view, so this overstates real accuracy; see [language results](docs/results/language.md).

**Not tested yet:** the longer fault tests and battery use over hours, three or more hops on real phones (simulated only), and phones other than the three above.

## Limits

- It needs other phones nearby, about 30 to 40 m apart. Delivery is never guaranteed, and the app never says help is coming without a verified reply.
- Messages are signed, but not yet encrypted.
- Android only.

## Modules

| Module | Contains |
| --- | --- |
| `:core` | Message format, relay rules, urgency, text rules, AI checks and signatures. Pure Kotlin, no Android. |
| `:mesh` | Bluetooth sending and scanning |
| `:app` | The Sanket app, `org.sanket.app` |
| `:rangetest` | Range-test app, `org.sanket.rangetest` |
| `:tools` | The organisation's root key tool. Never in the app; see [tools/README.md](tools/README.md) |

## Build

You need:

- A JDK, version 17 or later (checked with 26)
- The Android SDK with `platforms;android-37.2` and `build-tools;37.0.0`

Set `ANDROID_HOME`, or create `local.properties` with `sdk.dir=/path/to/Android/sdk`. Then run:

```
./gradlew test assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`. The app needs Android 12 or later.

**The AI model is not in this repository.** To build an APK with AI suggestions, accept the Gemma licence at huggingface.co/litert-community/Gemma3-1B-IT, download `gemma3-1b-it-int4.litertlm` and put it in a `models/` folder at the top of the project. The APK is then about 700 MB, and each phone needs about 1.8 GB free. Without the file the app builds and works the same, without AI suggestions.

Debug builds include demo tools: a neighbour filter that forces hops indoors, a hop display and a fake-reply button. Release builds contain none of them and no test keys.

## Setting up rescuers

1. On the organisation's computer, make the root key once and set up a coordinator ([tools/README.md](tools/README.md)).
2. On the coordinator's phone: **Setup**, then **Set up as coordinator**, and scan the code.
3. Each rescuer shows their responder code; the coordinator adds them and shows the signed list.
4. Every phone scans the signed list in **Setup**.

## Documents

Start with the [overview](docs/00-overview.md). The [message protocol](docs/03-message-protocol.md) gives the exact bytes. Progress and test results are in the [build plan](docs/04-build-plan.md). Credits and licences are in [THIRD_PARTY.md](THIRD_PARTY.md), including the Gemma Terms of Use notice.
