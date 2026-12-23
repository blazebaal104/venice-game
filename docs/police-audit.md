# Police: the patrol simulator, requirement by requirement (22 Dec 2026)
DONE WELL = tested by the logic suite or seen drawn; nobody has judged it on a phone yet. WEAK = there, not as asked. MISSING = not there.

| § | Requirement | State |
|---|---|---|
| 1 | No call on boarding; free patrol; calls optional, never during a stop; radio off | DONE (core/PatrolRadio, jobs/PoliceRun) |
| 1 | Other patrols take what you don't, and really sail there | DONE (simple hull and driver) |
| 1 | Boats living their own lives, offences spotted by yourself | WEAK: traffic lives, but can't be stopped yet |
| 2 | Real base at Tronchetto 10, second at Castello 5056: outside, interior, seized berth, shift start | MISSING |
| 3 | Cockpit display; speed gun; limits | DONE on the launch: helm moved into the rebuilt cabin (tools/blender/jobs/police_cabin.py), marine speed scanner folding from the ceiling (core/Telelaser, render/TelelaserArt), register, photographs, archive. Not on other boats; no roof ladder. Not tried on a phone yet |
| 4 | Police computer | MISSING |
| 5 | Fixed hidden identity, 40/30/16/9/4/1 | Generator DONE (core/Citizens, 20,000 tested), not yet on the boats |
| 6 | Pulling over, varied reactions | WEAK: stops or flees |
| 7 | Boarding, walking, falling in | MISSING |
| 8 | Conversation, documents, breathalyser | WEAK: one papers card, readings shown on it |
| 9 | Motor inspection | MISSING |
| 10 | Decisions with evidence, towing, arrest, escort | WEAK: three verdicts; towing broken-down boats DONE; no handcuff animation, no escort |
| 11 | Real chases, blocking, engine damage | DONE; helicopter, shooting and backup: see "Helicopter, voices, armed chase"; MISSING: on foot, ramming damage on both hulls |
| 12 | Pay | DONE for calls and patrol wage; standing (stars) DONE |
| 12 | Contextual HUD, first person | WEAK |
| 13 | Scenario menu | MISSING |

## People and big calls (22 Dec, evening)
| Requirement | State |
|---|---|
| Body language in a stop | 22 gestures (core/Demeanour), tested for reach and drawn; it hints, never proves. Not seen on a phone |
| Faces and clothes by age, job, season | core/Casting, 12,000 different looks tested; no real garments on "Semplice" graphics |
| Talk | 558 lines; tone (gentle, plain, hard), insisting on what doesn't add up, eight things people come out with (bribe, lawyer, hurry, throwing goods overboard, filming, child, "I know your boss", somebody ill); they remember how the last stop ended; tourists in their own language. Voiced since 23 Dec (recorded, see below) |
| Boats that talk to you, ease off when they see you | DONE |
| Special missions | Eight (core/PoliceMission): fire, robbery, organ run, lost at night, wartime bomb, escort, stakeout, night race. Won by a test driver on the real map, lost by one who does nothing. Not seen on a phone |
| Simplified | the burning boat doesn't sink; those boats don't collide with you beyond the traffic's own rules; missions are not shared in multiplayer |

## Helicopter, voices, armed chase (night of 22-23 Dec 2026)
| Requirement | State |
|---|---|
| Siren reworked | DONE: made from the tones measured on a real recording (466/622 Hz, 0.70 s, 1.35 s pause), clean loop, distance, Doppler, echo and cabin at run time. Heard by nobody yet, only measured |
| The lamp's switch lights the water and walls, cuts the fog | DONE, seen at night in the emulator |
| Helicopter: model, blades, lights, searchlight | DONE (tools/blender/jobs/helicopter.py), seen flying in the emulator by day, at night, in fog |
| It moves like one | Physics (core/Heli): thrust, tilt, drag, gusts, a pilot who asks and waits. Tested over the real map: 16 m clear of the roofs, round the bell towers, 83-89 % of the time on the boat, loses it under bridges |
| Called by the room, takes time, heard before seen, leaves; stays down in storms | DONE |
| Loudspeaker placed in the world | DONE (a voice from where it is, echo from the houses) |
| Rotor wind on the water | DONE, simple rings |
| Voices recorded, radio clicks, one at a time, by importance, old lines dropped, engine ducked | DONE. Chosen by numbers (a recogniser, pitch), not by ear |
| Four dispatchers with names, manners, memory of the last shift | DONE; the memory is how the last shift ended and how many you did together |
| Separate volumes: radio and voices, siren, engine, effects | DONE; the helicopter is under Effects |
| Pistol in one hand, aim by dragging, gentle help on the engine, reload, cases, flash, recoil | DONE (core/Sidearm, render/ArmedScene) |
| Only once they are armed and shoot | DONE |
| Engine in several hits: smoke, coughing, power gone, explosion, drift | DONE |
| Holes where the round struck, on both boats, kept until a boatyard | DONE; glass cracks, it doesn't fall out |
| Backup from real patrols, surrounding, surrender | DONE; two boats |
| You can fail, short retry, nothing lost | DONE |
| Not near civilians | DONE: shots through other boats are warned about, cost pay, four end it |
| Music that follows the steps | MISSING: the game has no music |
| Chase kept if the app is closed in the middle | MISSING: calls and app switches are survived, a killed app forgets the chase |
| Test menu with FPS | DONE: Impostazioni, under "Mostra FPS", on duty |
| Settings for shake and flashes | DONE |

# Sources
- Command address, Isola Nuova del Tronchetto 10: letterhead of the Comando generale (live.comune.venezia.it). Building, cells, changing rooms, control room: press on the project (insula.it 12974, 12972).
- Second base, Castello 5056: Prefettura's list of police premises.
- Regolamento per il coordinamento della navigazione locale nella laguna veneta (provincia.venezia.it, 28/07/2016): art. 32 LV plates, 35 alcohol 0.5 g/l and refusal, 38-40 speed, 46 lights, 49 engine off when moored, 61 emergency boats.
# Simplified, on purpose
- Which stretch has which limit is on signs, not published as data: the game goes by the width of the water, within the values of art. 39.
- Fines and decisions are the game's, not the law's amounts.

## Stepping onto the other boat (22 December 2026)
Source: made here, key poses and foot IK (core/Boarding, core/BodyPose `Act.hold`); no Mixamo or ActorCore clip was at hand. Seen from the front, the side, three quarters and the officer's eyes with `tools/actor/BoardDump.kt`, on nine hulls: planted feet 0.00 m/s, on the deck to 2 mm. Key poses: lean back 0.0 s, front foot leaves 0.30 and stands on the near rail 0.86, rear foot leaves 1.10 and stands on the far rail 1.86, front foot on the deck 2.68, the other beside it 3.22.
Weak: no hand goes to the rail or the cabin for balance; on 9 of 70 hulls there is no flat place for two and the officer stays on the launch; not filmed reference, timings from known mechanics of a step over.
