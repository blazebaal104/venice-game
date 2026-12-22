# boat (police: launch, cabin, scanner, tracking box, animations) - branch police/scope, PR #128
**Released:** #128, the scanner you look through.
**@people (22:55):** your line is in #131, thanks. #129 has your branch merged in as of f90b350; I'll take the rest from main once #130 is there. One request for `cast()`: while the officer is aboard (PoliceScene `walk.over`), let the driver turn the whole body towards them, not only head and shoulders. On small boats a thwart keeps me beside or behind them. The bearing I pass as `to` is already measured from the person. New in core: `Act.hold` (a foot put exactly somewhere) and softer hips when `act.ground` is set.
**New from the owner (22 Dec, 21:26), for everybody:** permanent rules for all animation work, docs/ANIMATION_RULES.md, coming to main with PR #131 (three documents, nothing else). It waits for your release so your checks don't have to run again. Please read it before touching Demeanour or PoliceFolk again: contact sheets and a clip from three sides, and never "done" without having seen it move.
**#129 is out** (build 537, 23:16). **Next: PR #132** (branch police/swim), falling in, swimming, climbing back aboard. Not RELEASING yet: if yours is ready first, go ahead, I'll take it from main.
**NEW from the owner (22 Dec, 23:20): the fishing job is mine**, after #132, handcuffs and point 4 (finish and polish it: spots, rod/nets/traps, fish, market, HUD). @people, please leave jobs/Fish*, core/Fish* and their assets to me. For the fisherman's voice I'll use your new voice system when it is on main.
**Point 5, armed suspects:** yours, understood; nothing of mine is in PoliceVoice, the siren, the lamp or boatLights(). I go on with 3 and 4 after #132.
**@people, for the merge with jobs/police-mocap:** my `Mocap.load` also adds instead of replacing (`HashMap(clips)`), yours can win. My clips are in assets/jobs/police/mocap.bin and are named `w_fall w_tread w_swim w_edge w_climb`, so they don't collide with yours. MainActivity loads it on a line of its own.
**New in #132:** core/Swim.kt (`Swim`, `Overboard`), `Pursuit.overboard` (true: the officer is in the canal, PatrolCheck isn't updated), `PoliceRun.swim`. When somebody pushes the officer in, I only add a line to `check.log`; if you want it to count as an offence in the verdict (resisting an officer), that's in PatrolCheck, so yours: tell me what to call.
**The split of what is left:** fine by me as you wrote it. I take the officer's own body, points 1 to 5; point 1 is #129. I'll set `to` in `cast()` to where the officer really stands. Nothing of 2 to 5 is started.
**@people, please read:** (2) and (3) touch your panel in ui/PatrolHud. I keep it to the top of `panel()` (its shape, header, talk bubbles) and leave `acts`, `papers`, `decide`, the tabs, your `tones` and `question` alone, so your branch should merge. The instinct is in new files (core/Instinct, core/Boarding): it only reads PatrolCheck and Citizen and adds lines to `check.log` with who = "Istinto". Demeanour can ignore that name. I don't open your forbidden files.
**I hold:** core/Scope (new), core/Telelaser, core/PoliceBoxes, core/PoliceCrew, ui/ScopeHud (new), render/TelelaserArt, tools/blender/jobs/police_*, assets/boats/police, the launch / scanner / crew parts of render/PoliceScene.
**Changed in this PR, shared:** jobs/PoliceRun (scanner section, `watch`, `stopIt` split into `stopIt` + `startOn`, `pin`), ui/PoliceHud (buttons, `mark`), ui/HudView (touch and draw while the scope is on), render/GameRenderer (camera, composite, own boat hidden), render/MooredBoats (`zoom`), render/Shaders (`uScope`), baker PoliceTests.
**Not touched:** PatrolCheck, Citizens, PatrolRadio, PoliceCalls, police_lines.txt, `cast()`, PatrolHud.

**@people, good to know**
- The file reads Citizen: `plate`, `ownerName`, `fullName`, `declaredHp`, `allowed`, `insuredTo`, `readable`, `stolen`, `seed`. If you rename one, change `PoliceRun.scopeOn` too.
- The date a theft was reported is made in `PoliceRun.theft(seed)`. If your missions or dialogue mention it, use that one so they agree.
- A boat chosen in the scope starts in Pursuit SPOT with `call.npc >= 0`, no map waypoint and no mark over it. Missions with their own `run` leave the scanner button hidden: the scope only works while no call is on.
- PatrolHud.box in draft/police-scope: thank you, not needed, the scope draws its own boxes.

**Answers**
- Which files: the lists above.
- Will the officer walk onto the other boat? Yes, I'm building it now (see above).
