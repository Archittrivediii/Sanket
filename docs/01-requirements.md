# Product requirements

The first version succeeds when a typed Hinglish SOS crosses two Bluetooth hops in airplane mode, from victim to relay to rescuer, and a verified reply comes back.

## Who uses it

| User | Situation | Needs |
| --- | --- | --- |
| Survivor | Frightened, perhaps injured, one hand free, low battery | Send help details in seconds and know if anyone has seen them |
| Relay | Anyone nearby with the app | Nothing to do; the phone relays in the background and shows only "Carrying 1 SOS for others" |
| Responder | In the field, choosing where to go | See the most urgent requests for their team and accept one |
| Coordinator | Matching teams to incidents | See all incidents, spot duplicates and enrol responders beforehand |

## First version

| ID | Requirement | Done when | Priority |
| --- | --- | --- | --- |
| R1 | Send an SOS from typed text | Text becomes editable chips, and one tap sends | Must |
| R2 | Send without details | Holding SOS for 2 seconds sends a Rescue request with no typing | Must |
| R3 | Relay in the background | A locked phone still relays after 30 minutes | Must |
| R4 | Store and carry | An SOS reaches a phone that arrives 10 minutes later | Must |
| R5 | Signed acknowledgement | Status changes only after a valid responder signature | Must |
| R6 | Reject fake replies | An unknown key shows “Unverified reply” and never changes the status | Must |
| R7 | Location without live GPS | A place description and last known position both arrive | Must |
| R8 | Role-filtered list | A medical responder sees medical requests, most urgent first | Must |
| R9 | Group possible duplicates | Matching reports are grouped, can be split, and are never deleted | Should |
| R10 | Readiness check | One screen shows whether the phone is ready to work offline | Must |
| R11 | Voice input | Hindi and English speech works in airplane mode | Must |
| R13 | Private relay | Relay phones store and pass on an SOS but show only how many they carry. Only enrolled responders and coordinators see the details | Must |
| R12 | On-device AI | The model suggests additions; rules still work without it | Must |

**Left for later:** signal finder, offline maps, photos and voice notes, encryption, resource matching, more languages and iPhone.

## Screens

**1. Survivor home**

```
+------------------------------+
|  Bluetooth on    3 phones    |
|                              |
|          [   SOS   ]         |
|     Hold 2 seconds to send   |
|                              |
|  [ Speak ]      [ Type ]     |
|  If you have signal, call 112|
+------------------------------+
```

The home screen also lists this phone’s own SOS messages and shows “Carrying N SOS for others”. Phones are counted only while they are passing a message on, and for five minutes after. With none heard, it shows no number, because silence does not mean that nobody is near.

Holding SOS again while one is open adds Rescue to it. If it already asks for Rescue, the app opens its status and sends nothing new, so repeated holding does not flood the mesh.

**2. Confirm before sending**

```
+------------------------------+
| Is this right?               |
| [Rescue x] [Medical x] [+]   |
| People  - 3 +   Injured - 1 +|
| Floor   - 3 +                |
| Place: Near Shiv Mandir      |
| Last position: 2 hours old   |
| [ Read aloud ]  [ SEND SOS ] |
+------------------------------+
```

Every need is shown as a chip to turn on or off, which is quicker than adding one through a [+] menu. Health flags are chips too. The screen says that only these choices are sent, not the typed sentence.

**3. Survivor status**

| Status | Exact meaning |
| --- | --- |
| Sending | This phone is broadcasting; nobody is known to have heard it |
| Relayed | Another phone was heard repeating this SOS |
| Acknowledged | A verified responder has seen it |
| Help on the way | A verified responder accepted and set out |

“Not sending now” is shown when Bluetooth is off or not allowed, and “Stopped sending” after 24 hours.

Buttons: **Update**, **I am safe**. The screen also says: “Keep Bluetooth on. Stay where you are if it is safe.”

**4. Responder list**, only on phones in the signed responder list

```
+------------------------------+
| Medical team      12 open    |
| CRITICAL  Rescue + Medical   |
| 3 people, 1 injured, floor 3 |
| Near Shiv Mandir             |
| 4 min ago, 2 hops, 2 reports |
| [ Accept ]      [ Reject ]   |
+------------------------------+
```

Reject means “my team cannot take this”. The request stays open for everyone else.

The responder picks their team on the phone (All, Rescue, Medical, Water, Food or Shelter). It only filters the view and says how many requests it is hiding. Medical includes anyone injured and the health flags. After Accept come **On the way** and **Resolved**. Resolved requests move to the end but stay listed. A request whose ID was used by different contents is marked as conflicting, and the first version heard is shown.

**5. Coordinator board**, only on the coordinator's phone**:** all incidents by urgency, possible-duplicate groups with Split, and Enrol responder.

**6. Readiness check:** Bluetooth, permissions, battery exemption, speech packs, responder keys, saved position and AI model. Each shows Ready or Fix.

## Rules the app must never break

- Never say “delivered” or “help is coming” without a verified reply.
- Never block an SOS because location, speech, AI or a detail is missing.
- Never let AI choose urgency, or remove something the survivor entered.
- Never hide or delete a report as fake or duplicate. Mark it and keep it visible.
- Treat “I am safe” as a report. Keep the incident visible, because the message could be forged.
- Before the first send, say that nearby phones can read the location and health details.
