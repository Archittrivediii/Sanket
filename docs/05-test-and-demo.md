# Test and demo plan

Measure the real range before building the app. The working distance is the furthest one where at least 95% of messages arrive within 60 seconds.

## Setup for every test

1. Turn on airplane mode, then Bluetooth. Keep Wi-Fi off.
2. Turn Location on, because some phones will not scan without it.
3. Charge phones above 50% and remove metal or thick cases.
4. Write down the phone models, the weather and who is holding each phone.

## Range-test app

This is a throwaway tool with one screen:

- Support check: broadcasting, extended broadcasting and long-range mode
- Receive: automatic while the app is open. Shows messages received, time to first copy, copies heard and signal strength
- Send: one button sends 20 numbered test messages, one at a time, each repeated for 60 seconds
- Export: a CSV file

A run takes 20 minutes. Both phones send at about the same time, so one run measures both directions.

### Order of runs

| Run | Condition | Distance |
| --- | --- | --- |
| 1 | Open ground, both phones held up | 50 m |
| 2 | Open ground, both phones held up | 100 m |
| 3 | Open ground, both phones in pockets | 50 m |
| 4 | Open ground, both phones in pockets | 100 m |

Then, if there is time:

- 50 m failed: test 25 m.
- 50 m passed but 100 m failed: test 75 m.
- Wall and long-range mode come last.

For each run, choose the same condition and distance on both phones, tap **Send 20 messages** on both, and wait for both to finish. Save the CSV on both phones after the last run, or sooner. Do not count a run that was stopped early.

## Phones

Support results as reported by the team on 17 December 2026. In a short desk trial in normal mode, each phone received the other. Range is not measured yet.

| Phone | Android | Broadcasting | Long-range mode |
| --- | --- | --- | --- |
| Motorola G85 | 16 | Yes | Yes |
| OnePlus 10R | 15 | Yes | Yes |

## Range results

Each cell records messages received out of 20, as A to B / B to A, because phones differ. Leave a cell blank if it was not tested.

| Condition | 25 m | 50 m | 75 m | 100 m |
| --- | --- | --- | --- | --- |
| Open ground, phones held up |  |  |  |  |
| Open ground, both phones in pockets |  |  |  |  |
| Through one building or wall |  |  |  |  |
| Open ground, long-range mode |  |  |  |  |

| Result | Action |
| --- | --- |
| 19 or 20 at 100 m | Space the phones 100 m apart |
| 19 or 20 at 50 m but not 100 m | Space them 50 m apart and claim 50 m |
| Under 19 at 50 m | Use 25 m, add relay phones, or rely on long-range mode if it passed |

**Measured by the team, 19 December 2026:** the working distance was **30 to 40 m per hop**, both A to B and B to C, in every condition tried. Two hops therefore cover about 60 to 80 m. Phones: A = Motorola G85 (Android 16), B = OnePlus 10R (Android 15), C = a second OnePlus. Over two hops, A to C about 50 m, the SOS arrived in about 45 to 50 seconds, inside the 60-second limit used to define the working distance. Per-run counts were not recorded. (An earlier informal trial on 18 December reached 50 to 60 m with phones held up; the lower figure is the one to claim.)

Claim only distances you measured, with the phone models named.

## App tests

| Test | Steps | Pass |
| --- | --- | --- |
| Two hops outdoors | Three phones in a line at the working distance, 10 SOS messages | At least 9 reach C, and their replies reach A within 5 minutes |
| Locked relay | Lock the middle phone for 30 minutes, then send | The SOS still passes |
| Store and carry | Send with no phone nearby; bring one into range after 10 minutes | The SOS arrives |
| Broken chain | Switch off B, send, then switch B on | The SOS continues |
| Restart | Restart a relay phone, then open the app | Saved messages resume |
| Fake reply | Reply with a key that is not enrolled | Marked unverified; status unchanged |
| Altered reply | Change one byte of a valid reply | Rejected |
| Old reply | Replay an earlier sequence number | Ignored |
| No location | Turn Location off after setup and send | Sent if the phone allows; otherwise the app says what to switch on |
| Flood | Send 200 messages from one tag | Other SOS messages still pass |
| Battery | Relay for 2 hours with the screen off | Drain recorded |

In a straight line, each phone may also hear the one after next. Record the hop count; use the neighbour filter only when hops must be forced.

## Demo script: about 4 minutes

| Phone | Role |
| --- | --- |
| A | Survivor 1, Hinglish |
| B | Relay, and survivor 2 in English |
| C | Enrolled responder and coordinator |

Before filming: on the Mac, run the `coordinator` command in `tools/README.md` and scan it on C. On C, add this phone as a responder, then show the signed list and scan it on A and B. Each phone's Setup screen must show the list as valid.

1. Show all three phones in airplane mode with no SIM signal.
2. Say that the neighbour filter is on because the phones share one room. Show the hop count.
3. On A, enter: “building gir gayi, teesri manzil pe 3 log fase hain, ek ko chot lagi hai”.
4. Correct one chip, add the place “Near Shiv Mandir” and send.
5. On B, report the same building in English, with the same place.
6. On C, show one possible-duplicate group with two reports, marked Critical.
7. On B, tap the debug button that sends a fake reply. A shows “Unverified reply” and its status does not change.
8. On C, accept A’s request. A changes to “Acknowledged”.
9. Show the outdoor range results, then state the limits: nearby phones are needed, and delivery is not guaranteed.

The team has three phones, so this shows two hops. If a fourth can be borrowed, film three hops as an extra. Until then, say that longer lines were tested only in the simulator.

**Backups:** typed text if voice fails, the simulated mesh if Bluetooth is jammed, and the recorded video last. Say clearly when a backup is being shown.
