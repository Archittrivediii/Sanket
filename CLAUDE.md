# Sanket: instructions for Claude Code

Sanket is a native Android app that carries an SOS from phone to phone over Bluetooth, with no SIM signal, Wi-Fi, internet or satellite link. It is an entry for Round 2 of the iQOO Builders Cup, due 20 December 2026.

## Read first

| File | Read it for |
| --- | --- |
| `docs/04-build-plan.md` | The task list. Work through it in order. |
| `docs/03-message-protocol.md` | Exact bytes. This file wins any conflict about message format. |
| `docs/02-technical-design.md` | Modules, Bluetooth, trust, urgency and duplicate rules |
| `docs/01-requirements.md` | Features, screens and wording |
| `docs/05-test-and-demo.md` | Range test, fault tests and demo |
| `docs/06-language-test-set.md` | 30 labelled sentences for the text rules |
| `docs/07-judging-and-submission.md` | Scores, business case, deck and video |

## How to work

1. Do one task from the build plan at a time. Stop at its check and report the result.
2. In `:core`, write the tests before the code. Start with the protocol test vectors.
3. Run `./gradlew test` and `./gradlew assembleDebug` before saying a task is done.
4. Never claim Bluetooth, background or battery behaviour works until the team confirms it on real phones. Give them exact steps and ask for the result.
5. Commit after each passing task, with a plain message. All code must be written during the event.
6. Tick the task in `docs/04-build-plan.md` when its check passes.
7. If a document is wrong or unclear, say so and propose a fix. Do not quietly work around it.
8. Record every library, model and licence in `THIRD_PARTY.md`.

## Stack

- Kotlin, Jetpack Compose, coroutines, Room. Minimum SDK 31; target the latest stable SDK installed.
- Use current stable, mutually compatible versions. Check them; do not guess.
- Modules: `:core` (pure Kotlin, no Android imports), `:mesh`, `:app`, `:rangetest`, `:tools` (the organisation's root key tool; never in the app).
- Application IDs: `org.sanket.app` and `org.sanket.rangetest`. Code packages: `org.sanket.*`.
- Ed25519 through Bouncy Castle in `:core`.
- On-device AI through LiteRT-LM. Do not use the MediaPipe LLM Inference API; it is in maintenance-only mode.
- No analytics, ads, accounts, server or internet calls. The only network use allowed is fetching speech packs during setup.

## Rules that must never break

- An SOS is never blocked by missing location, speech, AI or detail.
- The status is never "Acknowledged" without a valid signature from an enrolled responder.
- The app never says "delivered" or promises that help is coming without a verified reply.
- Fixed rules set urgency. AI never does.
- AI may suggest additions. It never removes what the rules found or the person entered.
- Reports are never deleted or hidden as fake, duplicate or safe.
- The release build contains no demo neighbour filter, no fake-reply button and no test keys.
- Never commit private keys, signing keys or the AI model file.
