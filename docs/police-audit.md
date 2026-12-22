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
| 11 | Real chases, blocking, engine damage | DONE; MISSING: on foot, shooting, backup, helicopter, ramming damage on both hulls |
| 12 | Pay | DONE for calls and patrol wage; standing (stars) DONE |
| 12 | Contextual HUD, first person | WEAK |
| 13 | Scenario menu | MISSING |

# Sources
- Command address, Isola Nuova del Tronchetto 10: letterhead of the Comando generale (live.comune.venezia.it). Building, cells, changing rooms, control room: press on the project (insula.it 12974, 12972).
- Second base, Castello 5056: Prefettura's list of police premises.
- Regolamento per il coordinamento della navigazione locale nella laguna veneta (provincia.venezia.it, 28/07/2016): art. 32 LV plates, 35 alcohol 0.5 g/l and refusal, 38-40 speed, 46 lights, 49 engine off when moored, 61 emergency boats.
# Simplified, on purpose
- Which stretch has which limit is on signs, not published as data: the game goes by the width of the water, within the values of art. 39.
- Fines and decisions are the game's, not the law's amounts.
