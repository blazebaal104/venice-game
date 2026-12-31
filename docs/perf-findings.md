# Performance findings (21 Dec 2026)

Source: the `venice-reports` D1 database (Cloudflare), `kind = 'bench'`, physical phones only. Of 69 bench rows, 63 come
from the Android emulator (SwiftShader) and are left out. What is left is **6 runs on 2 phones**. Five of them are
from build 406 (21 Dec, 14:33–14:39) and one from build 111 (11 Dec). One run per setting: run-to-run variance can't
be measured yet. Read every number below as one sample.

## The runs

| phone | build | run | target | display Hz (offered) | fps | 1% low | 0.1% low | p95 / p99 / max ms | >33 ms | <60 fps (s) | CPU ms | GPU ms | scale | thermal | battery |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| S26 (Xclipse 960, ANGLE on Vulkan) | 111 | old schema | 120 | ? | 65.9 | 47.6 | – | – | – | – | 5.21 | – | – | 2 | – |
| S26 | 406 | test at 120 | 120 | 120 (120/60) | **119.8** | 81.6 | 67.8 | 11.0 / 12.3 / 16.0 | 0 | 0 | 4.94 | **5.72** | 100 % | 0 | 48 %, not charging |
| S26 | 406 | player's settings | **60** | 60 (120/60) | 59.9 | 42.1 | 39.6 | 22.0 / 23.8 / 27.0 | 0 | 36.5 | 6.57 | 10.61 | 100 % | 0 | 47 % |
| S21 Ultra (Exynos 2100, Mali-G78) | 406 | test at 120 | 120 | 60 (**60 only**) | 57.2 | 24.5 | 16.8 | 25.0 / 40.8 / 74.4 | 70 | 35.0 | 12.48 | n/a | 50 % | 0 | **5 %**, not charging |
| S21 Ultra | 406 | player's settings | 120 | 60 (**60 only**) | 45.6 | 26.0 | 15.4 | 27.8 / 38.5 / 133.8 | 42 | 57.4 | 14.00 | n/a | 75 % | 2 | 7 %, charging |
| S21 Ultra | 406 | player's settings | 120 (90 by heat) | 60 (**60 only**) | 43.9 | 26.7 | 17.4 | 29.3 / 37.5 / 70.3 | 53 | 59.6 | 13.55 | n/a | 75 % | 2 | 7 %, charging |

GPU per pass on the S26 (timer queries; Mali has none: they crash the G78 driver):

| pass | at 120 Hz (ms) | at 60 Hz (ms) |
|---|---|---|
| facade near | 0.96 | 2.70 |
| facade far | 1.46 | 2.36 |
| boats | 1.12 | 1.45 |
| city (generic, landmarks) | 0.83 | 1.31 |
| water | 0.52 | 1.21 |
| reflection | 0.19 | 0.47 |
| ground | 0.20 | 0.38 |
| characters | 0.28 | 0.53 |
| shadows, fx, post, sky, grass | 0.45 | 0.96 |
| **whole frame** | **5.72** | **10.61** |

The same frame takes twice the GPU time at 60 Hz: the GPU clocks down when there is time to spare (DVFS). That is
expected, not a cost.

CPU per pass on the S21 Ultra (build 406, median of 3): sim 3.0, characters + helm + dash 2.3, physics 1.5–3.3,
driver pose 1.2, composite 0.9, city 0.85, boats 0.7, fx 0.7: **12.5–14 ms** a frame. The S26 does the same work in 4.9 ms.

## What it says

**S26: limited by its frame-rate setting, not by the GPU.** At 120 the frame takes 5.7 ms of GPU and 4.9 ms of CPU:
it holds 120 fps (p99 12.3 ms, nothing over 33 ms, 0 °C of thermal status). In normal play the saved setting was
60: the game asked the display for 60 Hz and got it. The build 111 result (66 fps at 120, CPU 5.2 ms) was the
pacing bug fixed in December (`0f82722e`, `db4cc69c`). The old defaults wrote 60 for every phone above the low tier.

**S21 Ultra: the phone offered only 60 Hz in all three runs** (`modes: 60`), at 5–7 % battery. That is Samsung's
Power saving (or *Motion smoothness: Standard*). On this phone Power saving also caps the Mali GPU at 403 of 858 MHz
(measured over adb on 5 Dec, `docs` history `handoff/REPORT.md`). Under that cap it runs 44–57 fps with frames
mostly 20–30 ms. The game still aimed at 120, so the dynamic resolution sank to its floor (75 %, and 50 % in the
first run) chasing frames the screen couldn't show. Run 2 and 3 were also charging at thermal status 2. **These
three runs can't say how fast an S21 Ultra is**; they say how it runs in Power saving.

Bound: S26 is neither CPU- nor GPU-bound at 120 (both under the 8.3 ms budget); its limit was the cap. On the S21
Ultra the CPU alone (12.5–14 ms) would allow 70–80 fps; the frame intervals (p50 17–22 ms) point to the GPU at its
power-saving clock. With no GPU timers on Mali, the next reports measure it with the ablation (below).

## What the earlier passes did

| change | when | what it did | evidence |
|---|---|---|---|
| `918f17f2` GPU pass (Claude) | 19 Dec | baked noise texture instead of per-pixel fbm, cheaper facade/ground/sky/wake shaders, light shaders in the reflection, GPU timers, device tiers | the S21 Ultra pass-cost cycle of 5 Dec: facades were ~21 of 45 ms of GPU; the S26 now spends 2.4 ms on them at 120 Hz |
| `db4cc69c` frame pacing, `0f82722e` cap (Claude) | 20 Dec | the display mode that matches the rate, vsync pacing, the setting as the target | S26: 66 fps at 120 (build 111) → 119.8 (build 406) |
| `34db5bf5` phone pass (Claude) | 19 Dec | streamed landmarks, detail meshes near the camera, sliced uploads, OOM/ANR fixes | memory 1.3–1.6 GB, no exits since build 243 |
| build 406 (#86, ChatGPT) | 21 Dec | culling, streaming, upload slicing, concurrency | no before/after on a phone: the reports start at 406. Spikes over 33 ms: 0 on the S26 |

## What this build changes (presentation first)

1. **The target follows the display.** The frame rate asked for is never above the fastest mode the display offers
   right now (`Thermal.maxHz`, read every 3 s). With Power saving on, an S21 Ultra gets a 60 target, so the dynamic
   resolution stays up instead of sinking to 75 %.
2. **High-end phones play at up to 120 by default.** S20–S23 class (tier HIGH) and flagships default to 120. A phone
   of those tiers still on a saved 60 from the old defaults goes to 120 once. This is the S26's 60 → 120.
3. **Power saving is detected**, told to the player once per session, and recorded in the report (`powerSave`,
   `maxHz`, `headroom`).
4. **Physics steps by time** (about 9 ms each) instead of always 3 a frame. At 120 fps that is one third of the
   physics; the S21 Ultra spent 1.5–3.3 ms on it.
5. **Ablation in the player's test.** After the 70 s route the boat stops; vsync and the cap are lifted and the
   resolution held; facade, water, reflection, shadows, boat shadow, bloom, post, boats, moored boats, landmarks,
   props, detail, vegetation, ground, sky, effects, grass, gulls and the dashboard are each switched off for 3 s,
   with the full picture measured again every 5 steps. The report gets `ablation.costMs` (ms each part costs on that
   phone) and the result screen shows the top five. This works on Mali too, where GPU timers don't.
6. **Regression check**: `tools/reports/regress.py` compares the newest build with the one before per phone, mode
   and target, leaves out emulators, Power saving and 60 Hz-only runs, and fails on fps −5 %, 1 % low −10 %,
   p99 +15 % or more spikes.

## Targets: where they stand (no new phone run yet)

| target | status |
|---|---|
| S26 ~120 | **met in the test at 120 (119.8, 1 % low 81.6)**; normal play was capped at 60 by the setting: fixed in this build, to be confirmed |
| S20–S23 90 | unknown: the only S21 Ultra runs are in Power saving (60 Hz, GPU capped). Needs a run with Power saving off |
| A15–A17 60 floor | no bench report from an A-series phone exists (only 4 memory exits, builds 208–243) |

## Next run (what to test)

On each phone, Power saving **off**, battery above 30 %, not charging, *Motion smoothness: Adaptive*:
Impostazioni → Archivio → Prova prestazioni, once at the normal setting and once at 120. Then the reports say,
per phone, the real refresh rate, whether the target holds, and (ablation) what each part of the picture costs.

## Pass for old phones (22 Dec 2026)

Everything here was measured on the Android emulator (CI) or a desktop JVM. **No phone has run it yet**: there are no
bench reports from builds after 415 and none at all from A-series phones.

| change | measured | where |
|---|---|---|
| The released APK is a release build. Every one up to 433 was a debuggable debug build: ART runs those mostly unoptimised and checks every GL call | GL thread CPU per frame, Semplice: 12.7 → 6.3 ms (same code, debug against release). Build 433's debug APK: 17.4 ms on another run | emulator, 40 s means |
| Equal vertices stored once, index buffers, 10-bit normals (`core/MeshIndex`, `render/Gl.kt Mesh`) | vertices stored: starter 187,509 → 41,037; taxi hull 119,649 → 29,500; facades about half; props 2/3; balconies and shutters 3/4 | exact counts, bit-for-bit test |
| the same, frame time | **no difference** on the emulator's software GPU (Semplice 113 ms with and without, `tools/bench/still.sh`). Phone GPUs reuse shared vertices, so it should help there, but that is not measured | emulator |
| Moored and traffic boats are read, merged and welded on a worker; dealer and workshop upload over several frames | the work is off the GL thread; the stall it caused on a phone was never measured | code |
| The boat's look was rebuilt whenever the engine wear moved (every few seconds at full throttle) | no longer keyed on wear (test) | logic test |
| Map tile lookup without lock or boxed keys | lookups 44 → 31 µs per 1000, traffic step 78 → 54 µs, both noisy | desktop |

Known limits: the emulator stalls for seconds while the first boats upload (with and without the vertex change), and a
frame there is dominated by the software GPU, so its fps says nothing about phones.

Tools: `[profile]`, `[weld]` and `[selftest]` in a `perf/**` commit message run the CPU profile, the on/off comparison and
the scripted self-test with pictures on the release build.

## Full 1080p at 60 on a Galaxy A16 (23 Dec 2026)

**The starting point, measured on the phone** (SM-A165F, Mali-G57 MC2, build 581, three runs, Semplice, *Risoluzione* fixed at
100 % = 1080 lines): 25.1 - 25.6 fps, 1 % low 12.1 - 15.1, p95 48 - 60 ms, CPU 8 - 9.5 ms, 940 - 1085 MB. The CPU fits in a 60 fps frame
(16.6 ms); the GPU needed about 38 ms.

**Two faults of the old test:** the autopilot got stuck 3 - 6 times a minute and was put back on the canal ("recoveries"): those jumps
were among the worst frames. And each part of the picture was measured once, one after the other, while the clocks wandered: some costs came
out negative. The new test (schema 3, `core/BenchPlan`, `Bench.kt`) runs the boat on rails through six places, measures every part three times
beside the whole picture and says how far the three lie apart, tries four resolutions (what the pixels cost and what they don't), names the
cause of every late frame, counts garbage collections, allocations, triangles by kind and every texture on the GPU.

**Counted, not guessed:** `.github/workflows/mali.yml` (`[mali]` in a commit on `jobs/**`) compiles every shader with Mesa's open-source Mali
driver for a Mali-G57 and prints cycles per pixel. At 1080p on the A16's two cores one cycle a pixel is about 1.3 ms, so 60 fps leaves some 12
cycles for everything. It is a static count (branches not taken are counted too), not a frame time.

| what "Semplice" draws with | cycles a pixel before | now | threads before -> now |
|---|---|---|---|
| walls, near | 21.4 | 3.4 | 1 -> 2 |
| walls, far | 21.4 | 3.7 | 1 -> 2 |
| walls, after dark | 21.4 | 5.3 | 1 |
| water, by day | 9.7 | 3.4 | 1 -> 2 |
| objects, bridges, landmarks, by day | 7.0 | 1.5 | 1 -> 2 |
| ground, by day | 6.9 | 3.9 | 2 |
| sky | 3.8 | 1.3 | 2 |
| final picture (the whole screen) | 3.4 | 1.3 | 2 |
| "Realistica": full walls, east of -1400 | 226 | 165 | 1 (still spills) |

How: what is constant over a wall (colour, light, plan of the bay) is worked out at its corners - checked on 1.17 million triangles by a test -
instead of at every pixel; by day the shaders are compiled without the night in them; no `discard` in what can't dissolve (a Mali
then writes depth early and drops what is hidden); the backs of walls are not drawn; the final pass and the sky in half precision.

**The same picture:** `[jobs:confronto]` + `tools/bench/same.py` photographs six places in both looks with the savings on, off and on again. Buildings are
identical by day and night; the clouds of Semplice have another shape (same noise, baked), waves and boats move by themselves. On the emulator's
software renderer (says nothing of phones) a frame got 15 - 33 % shorter.

**Not yet known:** what the A16 makes of it. The next "Prova prestazioni" on the phone says it, and `x_walls`, `x_opaque`, `x_cull`, `x_pixels` in its report say what
each of these saves there.

**If a driver refuses them** the old programs are used (`GameRenderer.fastPrograms`; also after two starts in a row that died within 200 frames; `fastPrograms` in the report).

Memory: eleven model sheets are now ETC2 on the GPU (22 MB -> 2.8 MB each), and at low texture quality the big sheets start at their second level.

## 26 Dec: memory on a small phone (emulator with 3.6 GB, "Semplice")

Total memory (PSS, MB) at each stop of `[jobs:memoria]`, a 45 minute tour with both stations, the workshop, the dealer and six jobs. Graphics memory is NOT in these
numbers (the emulator does not report it).

| stop | build 667, before the boats (#176) | build 672, after them | now |
|---|---|---|---|
| start | 382 | 435 | 370 |
| Rialto | 555 | 581 | 475 |
| Burano | 414 | 403 | 249 |
| control room, police HQ | 656 | 667 | 611 |
| after the shops | 610 | 624 | 482 |
| taxi | 595 | 643 | 459 |
| fishing | 514 | 545 | 391 |
| ferry | 654 | 686 | 529 |
| police | 734 | 758 | 570 |
| **peak** | **734** | **758** | **611** |

Meshes on the GPU at their peak 239 / 248 / 274 MB; textures about 95 MB in the city, 160 - 205 MB in a station. The boats of #176 cost some 7 MB of meshes and 4.6 MB of APK.
Frame time: no conclusion from an emulator (software GPU, a different machine each run); the game's own CPU work is under a fifth of the drawing thread's time.
Real phones, all before the shader pass of 23 Dec: A15 build 585 in Realistica 10 fps (1% low 3.2, 940 MB of graphics); A16 build 581 in Semplice 25 fps (1% low 12 - 15, 787 MB of
graphics, limited by the GPU). Nothing was measured on a phone since.

**A page closed by Android and opened again** (`[jobs:vita]`, `[jobs:pagine]`): the game grew by 80 - 130 MB each time (1494 MB after nine returns; 1624 before the first fixes). Two causes: `object`s
that kept the old page (`GameRenderer.unhook`), and meshes and textures the destroyed OpenGL context did not give back (`render/CleanContext` empties it first). Now 332 MB after the same nine
returns. Whether a real phone's driver also kept them is not known; emptying costs nothing.

## 31 Dec: speed, size and stability after the canals, the city's life, Santa Lucia and the HUD (#203)

**Nothing here was measured on a phone.** The emulator draws in software: its counts (triangles, draws, memory, the order of the loading times) are true, its fps are not. The last bench of a real
A16 is still build 581 (25 fps, Semplice). What a phone gains has to come from the two-minute test (Impostazioni, Archivio, Prova prestazioni, Veloce).

**The freeze of build 767 (Nothing A001T).** Loading ran whole steps on the drawing thread: "I ponti" was 9.4 s in one go on the emulator (3.4 - 3.6 s before 29 Dec), and some thirty shaders followed in one step.
Android asks the page to answer within 5 s, so leaving the game while it loaded froze it. Now every step gives the screen back (`stage { yield }`), models are read ahead on the other cores (`render/Ahead`), the boxes of the
bridges come ready in the APK (`core/BridgeBake`), and a freeze report carries the drawing thread's stack and the loading times (`render/BootLog`). Longest piece now about 1 s on the emulator (a machine many times slower than a phone at shaders).

**Thousands of triangles in view, Semplice, by day** (`[jobs:luoghi]`, standing still; people and boats move, so two runs of one build differ by 5 - 10 %):

| place | before 29 Dec | build 767 | now |
|---|---|---|---|
| Santa Lucia | 324 | 475 | 303 - 310 |
| San Marco | 301 | 437 | 294 - 299 |
| Rialto | 415 | 412 | 394 - 414 |
| Grand Canal | 422 | 448 | 374 - 415 |
| Ponte della Liberta | 153 | 164 | 162 - 170 |

(Build 767 was measured before the tour waited for a place to be loaded; the other two after.) So Semplice is back to what it drew before the station, with the station in it.
Realistica, build 769 -> now: Santa Lucia 369 -> 303, Rialto 891 -> 827, San Marco 844 -> 845; textures 107 - 137 -> 79 - 117 MB.
**Textures, MB, Semplice**: city 100 - 107 -> 73 - 95, control rooms 192 - 202 -> 172 - 173. On a phone the materials take some 18 MB less than that: the emulator refuses compressed arrays and unpacks them.
("tex A in B" in older logs is A megabytes in B textures, whatever the "MB" after B said.) Meshes did not shrink on the GPU (Santa Lucia 189 -> 212 MB with the new station).

What was wrong: the big monuments of the west side were drawn whole when a corner was in view (70 - 85 % of their triangles were outside it): `core/MeshRuns` cuts them in runs of 512 and draws the ones in view.
Trains behind the station were drawn through it (`SantaLucia.hides`).

**Shaders, static cycles on a Mali-G57** (`[mali]`; the A16's GPU; fewer is faster): walls near 5.69 -> 4.56, far 6.0 -> 4.69, mirrored 5.3 -> 4.25, night 7.75 -> 6.94, far at night 8.2 -> 7.06. The near and the mirrored one also fit
twice as many threads. Realistica's nearest walls (70 m, 205 - 268 cycles) are as they were: every way to make them cheaper could be seen.

**Memory on the GPU**: the photo materials 47 -> 12 MB (ETC2, `c_/n_*.etc`), the monuments' sheets by distance (`render/LmAtlas`: 512 px always, the whole within about 550 m), the stations' rooms and objects compressed.
The rooms' light is not: ETC2 has steps of 8 and the shader squares the light, so dark corners showed coloured patches. Its brightness stays at eight bits (`_lamp`, `_day`), only the tint is compressed (`_tint.etc`).

**The APK** (490.4 MB in build 769): tiles 101.7 -> 76.9, models 133.4 -> 56.4 (`core/MeshPack`), people 46 -> 20 (`core/ChrPack`), materials 13.7 -> 4.9, hidden clothes and pictures with a compressed twin left out.
`baker/PackAssets` does it while building; the files in the repository stay as the tools write them.

**It stays that way**: `tools/limits/limits.txt` holds every limit. The build fails when the APK or one kind of file passes its own (`tools/limits/apk.py`), the tests when a heavy place draws too much ("limits: ..."),
`tools/bench/limits.py` checks a `[jobs:luoghi,luoghir]` log.
