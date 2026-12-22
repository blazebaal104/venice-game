# boat (police: launch, cabin, scanner, tracking box, animations) - branch police/scope, PR #128
**Released:** #128, the scanner you look through.
**Now (22 Dec, 21:05), branch police/instinct, asked by the owner:** (1) you really step onto the other boat during a stop and, in first person, the eyes go with you; (2) your instinct speaks inside the conversation; (3) the check screen lets you see the person: talk on the left, choices on the right, no driving controls under it.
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
