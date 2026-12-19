# Judging and submission

Round 2 is worth 100 points. The organisers publish the weights but do not define the criteria, so the "evidence" column is our reading.

| Criterion | Points | Evidence to show |
| --- | --- | --- |
| Technical merit and feasibility | 35 | Two real hops in airplane mode, a verified reply, the measured range table, passing tests and a clean repository |
| Innovation | 20 | Hinglish speech turned into a 24-byte SOS on the phone; a fake reply rejected live |
| Business viability | 20 | Who pays, why, and the first customer to approach |
| Phone readiness | 15 | Works while locked, offline voice and AI, readiness screen, and measured battery, speed and memory |
| Presentation, on the team video | 10 | A clear story, with real phones far apart outdoors |

Ties go to the higher technical score.

## Submission checklist

The organisers ask for five things (confirmed by the team on 19 December 2026, replacing the list of 18 December):

- [ ] Prototype: the working app (release APK)
- [ ] GitHub repository, open to the judges
- [ ] Demo video
- [ ] Team video
- [ ] Pitch deck

Also:

- [ ] Ask the mentor for the exact deadline, each video's length and the deck format
- [ ] `THIRD_PARTY.md`, crediting open-source libraries and models

Rules: teams of up to 3; any Android phone for this round; original work made during the event; public AI tools allowed.

Sources: [official site](https://iqoobuilderscup.reskilll.com/) and [iQOO Community post](https://community.iqoo.com/in/thread/186684), both read on 17 December 2026.

## Business case

These are proposals to test, not facts. Never present a customer, price or partner that does not exist.

| Who | What they get | How it earns |
| --- | --- | --- |
| Survivors and the public | The full SOS app | Free, always |
| Disaster agencies and relief organisations | Responder enrolment, coordinator tools and training | Yearly licence |
| Factories, mines, campuses and large events | Emergency messaging where signal is weak or overloaded | Yearly fee per site |
| Phone makers such as iQOO | A built-in emergency feature that sets their phones apart | Licence per model or per year |

### Built into iQOO phones, an app everywhere else (team proposal, 19 December 2026)

A proposal to pitch, not an agreement. iQOO has not been approached, and none of the built-in features below are built.

The mesh works only where enough phones carry Sanket, and few people install an app before a disaster. Built into iQOO phones, every iQOO owner becomes a relay without doing anything. Every other Android phone gets the same app.

Both use the same message format in `03-message-protocol.md`, so they form **one network, not two**: an iQOO phone and a phone with the app relay for each other.

| | App (any Android phone) | Built into iQOO phones |
| --- | --- | --- |
| Who has it | Only people who installed it | Every iQOO phone, out of the box |
| Background relaying | Battery savers can stop it | Never stopped, because the phone maker controls the system |
| Battery | Scanning runs on the main processor | Can use the Bluetooth chip's own low-power scanning |
| Starting an SOS | Open the app | Can be linked to the phone's emergency button |
| Setup | Permissions and the ready check | Ready from day one |

What to say: "We built the app. Here is how it could ship inside iQOO phones." Show it on slide 7 as one picture: iQOO phones built in, plus other phones with the app, make one shared network.

**Where to start:** one campus or factory. Everyone can install the app in advance, so there are enough phones nearby, which is the hardest condition to meet in public.

**Before recording the video:** speak to two or three people who run safety at a campus, factory or relief group. Ask what they do today when the network fails. Quote them only with permission.

## Pitch deck: 8 slides

1. The problem: phones work, towers do not
2. The live result: one SOS, two hops, one verified reply
3. How it works: the message-flow diagram
4. What is new, compared with Bitchat, Bridgefy, Briar and Meshtastic. Check each claim before using it.
5. Proof: range, language, battery and fault-test results
6. Why the phone: microphone, on-device AI, Bluetooth, location
7. Business: first customer, who pays, and the iQOO plan (built into iQOO phones, an app everywhere else, one shared network)
8. Limits and next steps: nearby phones needed, no encryption yet, iPhone later

## Team video

Plan for about 3 minutes until the organisers confirm a length.

| Time | Show |
| --- | --- |
| 0:00 to 0:20 | No signal. A person says the Hinglish SOS into the phone. |
| 0:20 to 0:50 | The chips appear, one is corrected, the SOS is sent |
| 0:50 to 1:30 | Outdoor shot: three phones apart, airplane mode visible, hops counted on screen |
| 1:30 to 1:50 | The responder accepts; the survivor's phone shows "Acknowledged" |
| 1:50 to 2:10 | A fake reply is marked unverified |
| 2:10 to 2:30 | Measured results table |
| 2:30 to 2:50 | Who pays and where it starts |
| 2:50 to 3:00 | Limits stated plainly, then the team |

Film real phones, not a simulation. If the neighbour filter or simulator appears, label it on screen.
