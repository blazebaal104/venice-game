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
