# Build plan

Four days, 17 to 20 December 2026. The exact cut-off time on the 20th is not published, so the app and video should be ready to submit by the night of the 19th.

Tasks marked **Claude Code** are coding work. Tasks marked **Team** need people and phones.

## Thursday 17: messages and radio

- [x] **T1 (Claude Code): project setup.** Create the four modules, `.gitignore`, `THIRD_PARTY.md` and a basic `README.md`.
  - Check: `./gradlew test assembleDebug` succeeds.
- [x] **T2 (Claude Code): range-test app.** Build `:rangetest` as described in `05-test-and-demo.md`, with the support check, send, receive and CSV export.
  - Check: the app installs and shows the support results.
- [x] **T3 (Team): range test.** Do the four runs at 50 m and 100 m in `05-test-and-demo.md`, then 25 or 75 m if needed, and fill in the results table. Film it, since this is proof for the video.
  - Check: the working distance is written down, with phone models.
  - Result (team, 19 December): 30 to 40 m per hop, Motorola G85 to OnePlus 10R to a second OnePlus; two hops covered about 50 m in 45 to 50 seconds. Recorded in `05-test-and-demo.md`. Per-run counts were not recorded.
- [x] **T4 (Claude Code): message format.** In `:core`, write the encoder, decoder, splitting, rejoining, signing and checking.
  - Check: every test vector in `03-message-protocol.md` matches byte for byte. Malformed input is rejected without a crash.
- [x] **T5 (Claude Code): urgency rules.** One test per row of the table, and one per flag.
  - Check: all tests pass.
- [x] **T6 (Claude Code): Bluetooth transport.** Implement `MeshTransport` with broadcast and filtered scanning.
  - Check (Team): phone B shows an SOS from phone A, both in airplane mode with Bluetooth on.

## Friday 18: relay and the full loop

- [x] **T7 (Claude Code): relay engine.** In `:core`, write the queue, repeat schedule, hop limit, duplicate check and expiry, plus `SimTransport`. Use an injected clock and random source so tests are repeatable.
  - Check: in a simulated line of 5 phones with 50% message loss, the SOS reaches the end and the reply returns. A phone that arrives 10 minutes late still gets the SOS.
- [x] **T8 (Claude Code): background relay.** Add the foreground service and Room storage, and reload the queue after a restart.
  - Check (Team): a locked phone still relays after 30 minutes.
  - Result, 17 December: the team reported a pass. Phone model and battery use are not recorded yet.
- [x] **T9 (Claude Code): demo tools.** In debug builds only, add the neighbour filter, hop display and fake-reply button.
  - Check (Team): an SOS travels A to B to C to D, with the hop count shown.
  - Result, 17 December: the team reported a pass with three phones in total, so the longest line was A to B to C (two hops). Three hops is tested only in the simulator.
- [x] **T10 (Claude Code): survivor screens.** Home, confirm and status, following `01-requirements.md`. Include the 2-second hold to send. Show only this phone's own SOS, and "Carrying N SOS for others" with no details (R13). Speak and Read aloud come with T14, the last known position with T16, and Hindi labels with T18.
  - Check: a typed SOS can be sent in under 20 seconds, and the 2-second hold works with nothing typed.
  - Result (team, 19 December): all survivor-screen tests passed. The typed SOS took 25 seconds, almost all of it typing; the team accepted this.
- [x] **T11 (Claude Code): trust.** Add responder key creation, QR enrolment, the signed responder list and reply checking. A phone counts as a responder only if its own key is in the signed list (R13).
  - Check: enrolled, unknown, altered and replayed replies each behave as `05-test-and-demo.md` describes.
  - Phone result (team, 19 December): coordinator set up from the Mac tool, phone C enrolled itself, and A and B each scanned the signed list showing 1 responder. The terminal code first failed to scan; it is now drawn with coloured cells.
- [x] **T12 (Claude Code): responder list.** Role filter, urgency order, Accept and Reject. Only responders and coordinators can open it (R13).
  - Check (Team): with three phones, a typed SOS gets a verified "Acknowledged" over two hops. The relay phone never shows its details, on screen or in a notification.
  - Result (team, 19 December; A Motorola G85, B OnePlus 10R, C a second OnePlus; demo line A-B-C): the typed SOS reached C as CRITICAL over 2 hops, and A showed "Acknowledged" 25 seconds after Accept, then "Help on the way". B showed only "Carrying 1 SOS for others". A fake reply showed as unverified and did not change the status. The AI was on throughout.

**This is the first working prototype: the full loop from survivor to responder and back. No tag or video is needed yet; the videos are made in T19 and T23.**

## Saturday 19: voice, AI and polish

- [x] **T13 (Claude Code): text rules.** Cover English, Hinglish and Devanagari, with number words and negation.
  - Check: scored on all 30 sentences, with results saved to `docs/results/language.md`. No missed Medical or Rescue.
- [x] **T14 (Claude Code): voice.** On-device recogniser for `hi-IN` and `en-IN`. The Hindi recogniser may return Hinglish speech in Devanagari, including English words such as "बिल्डिंग", so the rules must accept those too.
  - Check (Team): both languages work in airplane mode.
  - Result (team, 19 December): on a Motorola G85 (Android 16), both offline packs were available, and Hindi/Hinglish and English speech both filled in the form correctly in airplane mode. Read aloud and the fallback to typing work. Vosk is not needed.
- [x] **T15 (Claude Code): on-device AI.** LiteRT-LM with Gemma 3 1B, packed inside the APK so every phone that installs the app has it (team decision, 18 December), with an 8-second limit (raised from 5 by team decision, 18 December) and strict JSON checking. The model file goes in `models/`, which is never committed.
  - Check (Team): suggestions appear as marked chips, and turning the model off changes nothing else. Record time and memory.
  - Result (team, 19 December, Motorola G85, Android 16): suggestions appear as marked chips; turning the model off changes nothing else. 7.7 seconds on the graphics chip and 1860 MB of app memory, just inside the 8-second limit, so some answers may still arrive late. The first phone run found a bug that lost suggestions whenever the model gave no place; fixed in sanket-T18b.
- [x] **T16 (Claude Code): place and last position.** Send place text and the last known position with its age.
  - Check: both reach the responder; an SOS still sends with neither.
  - Result (team, 19 December, A Motorola G85, C a second OnePlus, outdoors): the place and position reached C with age, accuracy, distance and direction, and Open in map worked. With location refused the SOS still sent, with no position (after a fix: the saved position had still been sent). With Location switched off, the last saved position went with its age.
- [ ] **T17 (Claude Code): coordinator screen.** One simple list with possible-duplicate groups and Split.
  - Check: two reports of one building form one group, and can be split.
- [x] **T18 (Claude Code): readiness check and polish.** Readiness screen, clear permission prompts, large touch targets, dark theme, Hindi and English labels, and no crash when a permission is denied.
  - Check (Team): someone outside the team sends an SOS without help.
  - Result (team, 19 December, Motorola G85): an outsider sent an SOS without help in 10 to 15 seconds. The ready check, Hindi screens (checked by a Hindi speaker) and refusing every permission all passed. The phone had no Hindi voice, so Read aloud now falls back to English and says so.
- [ ] **T19 (Team): outdoor filming.** Run the hop test at the measured distance and film it.
  - Check: one clean take of the full loop.

## Sunday 20: prove and submit

- [ ] **T20 (Team): fault and battery tests.** Work through the table in `05-test-and-demo.md` and write down the results.
  - Not done: the team decided on 19 December there is no time before the deadline. Claim no fault-test, locked-relay-over-time or battery results beyond the T8 check; list them as next steps.
- [ ] **T21 (Claude Code): fix only faults that break a Must requirement.** No new features.
- [ ] **T22 (Claude Code): release.** Signed release APK, README with measured results, limits, setup steps and credits.
  - Check: a fresh clone builds by following the README alone.
- [ ] **T23 (Team): deck and video.** Follow `07-judging-and-submission.md`.
- [ ] **T24 (Team): submit several hours early.** Open every link in a private browser window first.

## Splitting the work

Teams have at most three people.

| Person | Covers |
| --- | --- |
| 1 | Radio and background: T2, T3, T6, T8, T9 |
| 2 | Core and trust: T1, T4, T5, T7, T11, T13 |
| 3 | Screens, voice and submission: T10, T12, T14 to T19, T23 |

Use separate Git branches, and merge at least twice a day. Working alone, follow the task order.

## If time runs short

Cut in this order: long-range mode, coordinator screen, duplicate grouping, Hindi labels. If the AI model fails on your phones by Saturday evening, submit with the rules, and report honestly that the model was tested and dropped.

Never cut the signature check, store and carry, the honest status wording or the range test.

## Biggest risks

| Risk | Early sign | Response |
| --- | --- | --- |
| Range is below 50 m | T3 | Use the measured distance, test long-range mode, add phones |
| A phone stops relaying when locked | T8 | Unrestricted battery use, auto-start, or another model |
| A phone cannot broadcast | T2 | Use it as a receiver only, or replace it |
| No offline Hindi speech pack | T14 | Vosk, or typed input |
| AI is slow or runs out of memory | T15 | Rules only |
| Late submission | Saturday night without a working prototype on phones | Stop building, film what works and submit |
