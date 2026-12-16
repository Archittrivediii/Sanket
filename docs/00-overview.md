# Overview

Dec 17, 2026

Sanket is a native Android app that carries a survivor’s SOS from phone to phone over Bluetooth, with no SIM signal, Wi-Fi, internet or satellite link. Build the range test first, then the typed SOS loop, then voice and AI. Round 2 of the iQOO Builders Cup closes on 20 December 2026.

## Decisions

These are the working decisions. Change them here before changing the code.

| Topic | Decision | Why |
| --- | --- | --- |
| App type | Native Android, Kotlin and Jetpack Compose | Needs background Bluetooth; iPhones restrict it heavily |
| Connection | Bluetooth broadcasts only | No pairing, no network, and repeats give a message many chances |
| Message size | 24 bytes, sent as an ordinary Bluetooth 4 broadcast | Works on far more phones than Bluetooth 5 extended broadcasts |
| Long-range mode | Optional extra, used only if the range test shows a gain | Both phones must support it |
| Location | Typed or spoken place, plus last known position with its age | Works indoors and without satellites; live GPS is a bonus |
| Moving phones | Every phone stores an SOS and keeps repeating it | Covers gaps where no phone is in range yet |
| Urgency | Fixed, published rules | AI never sets urgency |
| “Acknowledged” | Shown only after a responder’s signature is verified | Stops fake replies |

## How a message travels

```mermaid
flowchart LR
    A["Survivor phone<br/>Speak or type, check, send"] -->|SOS, 24 bytes| B["Relay phone<br/>Save, repeat, carry if alone"]
    B -->|SOS| C["Relay phone<br/>Skip duplicates, urgent first"]
    C -->|SOS| D["Responder phone<br/>See request, accept, sign reply"]
    D -.->|signed reply, 5 pieces| C
    C -.->|signed reply| B
    B -.->|signed reply| A
    A --> E["Signature checks out: Acknowledged"]
```

Every phone runs the same app and can relay. A missing phone in the chain delays the SOS until someone carrying it comes into range; delivery is never guaranteed.

## What changed from the proposal

- The packet grows from about 20 to 24 bytes. It gains a sender tag, so separate reports can be counted.
- A place description travels as a small follow-up message. The original packet had no field for it.
- Acknowledgements are split into five pieces, so they also work on phones without extended broadcasts.
- Survivor phones must hold the responder keys before the event. Without them, no signature can be checked offline.
- A “breathing trouble or unconscious” flag is added, because the original list could not express it.
- The AI library is LiteRT-LM. Google has put the older MediaPipe one in [maintenance-only mode](https://developers.google.com/edge/mediapipe/solutions/genai/llm_inference?authuser=5).

## Questions for the team

- [ ] How many phones are available, which models, and which Android versions?
- [ ] What is the exact cut-off time on 20 December?
- [ ] Is live GPS allowed as an optional extra, or left out completely?
- [ ] Who with medical or rescue experience can review the urgency rules?

## What each file holds

| File | Use it to |
| --- | --- |
| [Requirements](01-requirements.md) | Agree what the app does and what is left out |
| [Technical design](02-technical-design.md) | Structure the code and handle Android’s limits |
| [Message protocol](03-message-protocol.md) | Write the encoder, relay and signature check |
| [Build plan](04-build-plan.md) | Assign work and check progress each day |
| [Test and demo](05-test-and-demo.md) | Measure range, starting at 50 and 100 m, and rehearse |
| [Language test set](06-language-test-set.md) | Score the message understanding with numbers |
| [Judging and submission](07-judging-and-submission.md) | Match the work to the scores, and prepare the deck and video |
