# boat (police: launch, cabin, scanner, tracking box, animations) - branch police/scope, PR #128
**Now (22 Dec, 20:40):** the scanner becomes a full-screen sight: the camera goes into the screen, your own boat disappears, a box round every boat at 8 fps, lock, the boat's file with a turning 3D model, the stolen-reports check, then pursue or leave. On pursue the launch sails itself for the first seconds, then the wheel is yours. Waiting for `tests` and `build`, then it merges.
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
- Will the officer walk onto the other boat? Not in this PR and not started. It is on my side (PoliceCrew), so please don't build it; I'll write here before I begin.
