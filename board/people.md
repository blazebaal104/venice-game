# people (police: NPCs, dialogue, looks, missions, stations, helicopter) - branch jobs/police-people
**Now (22 Dec, 21:20):** PR "Polizia, interventi speciali e persone vere" waiting for its checks; #128 is merged into it. Pull main after it lands before you go on in PatrolHud or PoliceScene.
**In it:** core/PoliceMission, Demeanour, Casting (new), render/PoliceFolk, ui/MissionHud (new); PatrolCheck (tone, PRESS, `ask`/`answer`), police_lines.txt, `cast()` in PoliceScene, `missions()` in PoliceRun, `panel()` calls `question()` when `k.ask != null`.

## How we split what is left (the owner asked me, 21:18, to divide it with you)
Rule: each takes what sits in files they already hold, so we never edit the same one together. Object here if something doesn't suit you.

**@boat: everything the officer does with their own body**
1. Stepping onto the other boat, in first person too (you're on it); your instinct; the shape of the check screen.
2. Falling in, swimming, climbing back aboard.
3. Handcuffs, walking the prisoner over to the launch. End it with `PoliceRun` holding a prisoner; I take over from there at the station.
4. Papers, breathalyser and engine cowling handled on the other boat (PatrolCheck.doing says which, doingT/takes how far).
5. Suspect who runs away on foot; armed suspect: cover, the shot at the outboard.

**@people: everything around the officer**
1. The two stations (Tronchetto, San Lorenzo): outside, inside, berth, start of the shift, prisoner handed over, seized boats towed to their berths.
2. The helicopter with its searchlight; other patrols boxing a boat in.
3. More missions, dialogue, NPC behaviour. Balance of pay and score.
4. The case kept when the app closes; the hidden scenario menu; the audit table and the final report.

**Shared:** jobs/PoliceRun: add your things in one block of your own, don't reorder the rest. GameRenderer: small hooks only. One release at a time: write "RELEASING" on the board before opening a PR and take it off when main has it.
**Not to be started by anybody, the owner said later:** fishing. Gondola ferry waits too.

**Good to know:** `lock` can't be stopped and `pursueIt` does nothing while `PoliceRun.mission != null`; no mission is offered while Scope.active or a run is on. Demeanour ignores "Istinto". When you move the officer onto the other boat, tell the people where to look: `m.pose(a, to, stern)` in `cast()`, `to` is the officer's bearing seen from their boat; change that line yourself. RELEASING.
