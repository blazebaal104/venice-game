# Report (round 2)
status: done
last-inbox-id: 7
tested commit: f6735b8 (+ bench commits); baseline = main ef5c0e7 with the same bench (changes switched off)   device: Samsung Galaxy S21 Ultra SM-G998B, Android 15, Mali-G78 r38p0, display 60 Hz, on a charger with a fan

## Summary (15:05)
- **Realistica on the Grand Canal route, capped as players get it (Battery Saver off): 23.7 / 26.4 fps**, from
  14.4 / 17.3 fps on main today (and 12.7-15.2 in round 1). Not 60. See the table and "the two things".
- Committed, each A/B'd in one run with screenshots: detail/generic sub-cells (696bf60), nearest chunks first
  (d5a3476), water grid drawn only in view (f1cd21d), Realistica facade LOD 70 m with a dithered crossfade
  (32e3bef, inbox 7), Realistica dynamic resolution down to 75 % (f6735b8, inbox 7).
- Not reached because: this phone's GPU is thermally capped (403-730 MHz under load even with the fan; Battery
  Saver, which was ON, caps it at 403 MHz). 60 fps needs ~8-12 ms of GPU work per frame at 858 MHz; Realistica
  now needs ~25-33 ms (was ~48 on the route).
- Semplice: 58.5 / 57.4 fps capped, 1% low 30-48 (hitches; fixes written, not measured - next round).
- Phone restored at 15:02: timeout 30 s, stay-on off, auto brightness, log tag `Settings`, **Battery Saver ON
  again** (as found), game stopped.

## Inbox 3: the stuck autopilot (what happened)
- 13:10 start. The phone was "unauthorized" in adb for ~2 min (USB debugging prompt), then fine; no adb restart.
- 13:15 first Semplice baseline started on build 98. After ~2 min I saw from the log (`x=-286 y=373 kmh=0`,
  "stuck, backing off" / "stuck, respawn" every few seconds) and a screenshot that the boat was stuck against a
  pier next to the Rialto start point: the old recovery ("respawn" = find water at the same spot) put it back
  on the same pier each time. I stopped that run at 13:17 (it never got to a SUMMARY). Its numbers are discarded.
- 13:18-13:26 two more attempts with intermediate fixes (jump to the aim point; leg turn-round) still got stuck
  (at the Accademia end, the reversing reset the stuck counter); I stopped both after 1-2 min. All their numbers
  are discarded too: nothing from before 13:34 is used anywhere in this report.
- 13:27 inbox 3 arrived; implemented it as specified (commit 8478c4f, bench only):
  - stuck = the boat moved < 1 m in 3 s with the throttle on (not while reversing);
  - recovery: reverse 2 s steering away (the other way on the second try); still stuck after 2 tries -> teleport
    to the next route waypoint (the first route point >= 40 m on from the route point nearest the boat, heading
    along the route; the route planner only routes over water); stuck within 120 m of the end of a leg -> next leg;
  - the leg now turns round 80 m before its end instead of 45 m (the stops' pontoons are in the last metres);
  - every recovery is logged `VenicePerf stuck at x,y: ...`; frames from 2.5 s before to 2.5 s after it are left
    out of fps / 1% low / hitch statistics (frames wait 3 s in a delay line before they count); each SUMMARY
    line says `stuck-recoveries=N dropped-frames=M`; avgfps is now counted frames / counted time.
- Verification (13:31, 150 s, screenshot every 20 s): Rialto start -> Accademia (t=60 s) -> back past Rialto
  (t=120 s), 69-98 km/h on the Grand Canal in the screenshots; 4 recoveries, all at the two turn-rounds (the
  boat turns round in a narrow spot); none on the straight canal. Then the baseline was restarted (13:34).

## Setup notes
- Same PC setup as round 1 (clone `C:\Users\lynch\venice-game`, JDK/SDK in the user profile). Builds:
  `GITHUB_RUN_NUMBER=98 ./gradlew assembleDebug`.
- Phone for the session: screen timeout 30 min, `svc power stayon true`, brightness fixed (manual, 40),
  `persist.log.tag I`. Restored at the end.
- `tools/bench/run.sh` now logs battery level, battery temperature, thermal status and GPU clock at the start and
  end of every run (the `battery temp start: ... | end: ...` line in each table row below).
- Measuring plan (decided for time): baselines and the final state as 60 s + 600 s runs; each single change is
  measured from ONE build with A/B switches (`bench_skip=cells|pacing|spread` turns a change off), so the
  before/after of a change differs in nothing else.

## New goal (inbox 5 / developer, 13:43): Realistica at 60 fps
The Semplice baseline that was running when the new instructions came was stopped and discarded (13:46).

### Where Realistica's frame goes (pass-cost cycle, 13:47)
Method: boat held still at the Rialto start, facing the bridge (busiest view of the route: bridge, palazzi both
sides, vaporetto stop, a vaporetto), internal scale locked at 0.85 (Realistica's floor, where it sits when slow),
no frame cap. Every 6 s one pass is switched off (bench_skip), the last 4 s of each step are averaged; two rounds,
round 1 below (round 0 was warm-up). Phone: battery 28-30 C, thermal status 0. View: `handoff/shots/r2/cycle_view.png`.

| switched off | frame ms | fps | saving vs all on (45.1 ms) |
|---|---|---|---|
| nothing (all on) | 45.1 | 22.2 | - |
| **facade** (building walls, main + reflection) | **24.0** | 41.7 | **~21 ms** |
| sub-cells (round-2 change, off = old drawing) | 51.5 | 19.4 | -6.4 ms (i.e. the change saves 6.4 ms) |
| water | 40.1 | 24.9 | ~5 ms |
| landmarks (Rialto etc.) | 40.4 | 24.7 | ~4.7 ms |
| generic (bollards, quays props...) | 41.5 | 24.1 | ~3.6 ms |
| reflection (*) | 41.6 | 24.0 | ~3.5 ms |
| bloom | 41.7 | 24.0 | ~3.5 ms |
| post (composite) | 41.6 | 24.0 | ~3.5 ms |
| detail (balconies, shutters...) | 42.1 | 23.8 | ~3 ms |
| boat shadow map | 42.9 | 23.3 | ~2 ms |
| moored / boats / gulls / grass / sky / ground / fx / veg | 43.1-44.1 | 22.7-23.3 | 1-2 ms each (noise level ~1.5 ms) |
| city shadow map (*) | 44.6 | 22.4 | ~0.5 ms |

(*) Underestimated by a held camera: the reflection is re-rendered only every 2nd frame when the camera is still
(every frame when it moves), and the city shadow map is cached and only re-rendered when the camera crosses a
64 m grid line or a chunk arrives. Both cost more while driving.

Conclusion: the frame is GPU-bound and the facade fragment shader dominates (procedural windows, arches,
shutters, 4-8 texture fetches, 3-4 fbm noise calls and the shadow lookups per pixel, all highp, over most of the
screen and again in the reflection). CPU (GL thread) is 11-12 ms, not the limit yet.
Frame times vary a lot between runs (38-68 ms for the same view) with the phone's temperature/clock, so every
change below is measured as an A/B inside ONE run (`tools/bench/ab.sh`: the cycle alternates the change on/off
every 6 s at the held view; 3 rounds averaged) with screenshots of both states taken in that run.

## The two things that limit Realistica on this phone (read this first)
1. **Battery Saver was ON** (`settings global low_power=1`, found at 14:10). On this Samsung it caps the GPU at
   403 MHz of 858 (`/sys/kernel/gpu/gpu_max_clock`). Every Realistica/Semplice number of round 1 and of this
   round before 14:10 was measured with it on (round 1's "GPU clock held around 340-400 MHz" was this, not heat).
   I switched it off for the rest of the session (decision: same as screen timeout/brightness - a phone setting
   changed for the measurements and restored at the end; it is back ON now). Players with Battery Saver on get
   the 403 MHz numbers.
2. **Thermal cap even without Battery Saver**: with the fan, under Realistica the GPU heats to 85-89 C and the
   driver lowers `gpu_max_clock` again (403-676 MHz seen; average 640-670 MHz over a 150 s run, falling as it
   heats). At idle it reads 858.
   => **budget**: 60 fps at a sustained ~400-650 MHz means at most ~8-12 ms of GPU work per frame measured at
   858 MHz. Realistica on the route needs **~24-35 ms** (Semplice ~6). Realistica at 60 fps therefore needs a
   **3-4x cheaper frame**, which the invisible changes below don't get near (they gave ~25%).

## Performance (route = autopilot Rialto <-> Accademia on the Grand Canal, 60 s + 60 s, stuck recoveries dropped)
"GPU" = GPU work per frame expressed at the full 858 MHz (gpu_busy x clock / 858 / fps). Battery Saver OFF unless
said. Battery level / battery temperature / thermal status at start -> end of each run.

| run | avg fps (phase 1 / 2) | 1% low | vertices/frame | GPU clock avg | CPU (GL thread) | phone start -> end |
|---|---|---|---|---|---|---|
| Realistica, uncapped, Battery Saver ON, after changes (14:07) | 13.8 / 15.7 | 10.0 | 4.2 M | 398 MHz (99% busy) | 22.7 / 14.9 ms | 82% 34.1 C th1 -> 82% 31.7 C th1 |
| Realistica, uncapped, Battery Saver just switched OFF, GPU still thermally capped at 403 MHz (14:13) | 14.4 / 16.2 | 10.0 | 4.2 M | 401 MHz (99%) | 20.5 / 13.9 ms | 80% 32.5 C th1 -> 80% 31.9 C th1 |
| Realistica, uncapped, **before** (cells+sort off), 14:20 | 14.4 / 17.3 | 10.0 / 11.1 | 5.9 M | 666 MHz (99%) | 23.4 / 15.2 ms | 79% 33.2 C th1 -> 77% 34.6 C th2 |
| Realistica, uncapped, **after** (d5a3476), 14:22 | **19.4 / 20.4** | 10.3 / 14.6 | 4.0 M | 642 MHz (99%) | 19.2 / 14.3 ms | 77% 34.6 C th2 -> 76% 35.0 C th2 |
| **Realistica, capped as players get it, final (f6735b8: + facade LOD + dynamic res, ran at 0.75), 14:57** | **23.7 / 26.4** | 10.0 | 4.2 M | 728 MHz (98%) | 16.7 / 14.3 ms | 68% 31.8 C th0 -> 67% 34.7 C th2 |
| Realistica, uncapped, f1cd21d (+ water culling), 14:46 | 15.2 / 18.6 | 10.0 | 4.4 M | 472 MHz (99%) | 18.9 / 13.0 ms | 71% 32.7 C th1 -> 71% 31.8 C th0 |

The route fps swing with the GPU clock the phone allows at that moment (472-666 MHz averages here), so compare
the clock-independent **GPU work per frame at 858 MHz** (busy x clock / 858 / fps) for the same route:
**before 48 ms -> sub-cells + sort 37 ms -> + water culling 32.5 ms (-32%)**. 60 fps needs ~8-12 ms.
| Semplice, capped as players get it (limiter + vsync), d5a3476, 14:27 | 58.5 / 57.4 | 40.8 / 29.6 | 1.5 M | 326 MHz (81%) - 5.2 ms@858 | 7.0 / 6.5 ms | 76% 32.5 C th1 -> 76% 30.7 C th0 |
| Semplice, bench_uncap, d5a3476, 14:30 | 59.4 / 59.7 | 44.4 / 48.2 | 1.6 M | 351 MHz (84%) - 5.8 ms@858 | 6.1 / 5.3 ms | 76% 30.7 C th0 -> 75% 30.6 C th0 |

Notes: `bench_uncap` (swap interval 0 + no limiter sleep) does NOT lift the 60 fps on this phone: the driver /
compositor ignores swap interval 0, so even "uncapped" Semplice shows <= 60 fps. Its headroom is the GPU work:
~5.5 ms per frame at full clock (the GPU idles down to ~330-350 MHz because that is enough) and 5-7 ms of CPU,
i.e. ~65% of a 16.7 ms frame free at full clock. The Semplice 1% low (30-48 fps) still has the hitches described
under inbox 4. Semplice runs had many stuck recoveries (5-6 a minute at the turn-rounds; their frames are
dropped, the rest counts).

Realistica renders at internal scale 1.00 on this phone: the saved setting "Risoluzione" is a fixed 100 %, so its
dynamic resolution never engages (HUD: "100%").

## Changes made (each A/B'd in one run at the held Rialto view, same build, change switched on/off every 6 s)
- **696bf60 - detail and generic meshes split into 64 m sub-cells** at load (triangles sorted by cell on the
  builder threads, one VBO, exact per-cell bounds); only cells in view, and for detail within the fade distance,
  are drawn; neighbouring cells merged into one draw. Same picture. Realistica held view: 67.9 -> 64.1 ms
  (cooler phone: 51.5 -> 45.1 ms); route (with the sort): 5.9 M -> 4.0 M vertices/frame.
  Shots: `handoff/shots/r2/real_cells_before.png` / `_after.png`.
- **d5a3476 - opaque chunks drawn nearest first** (the hash map order drew far chunks first about half the
  time; the expensive facade shader then ran for walls that nearer walls later covered). Same picture.
  Held view: 42.3 -> 38.5 ms (-9%). Shots: `real_sort_before.png` / `_after.png`.
- **f1cd21d - water grids drawn block by block (8x8), only the blocks in view.** The near/mid wave grids follow
  the camera all round it and every vertex runs the wave sum and 5 wake texture reads; the blocks behind and
  beside the camera were shaded for nothing. Bounds +-4 m (waves, wake) and 1 m sideways (chop): same picture
  (`real_wcull_before/after.png`). Held view: water+sky+gulls vertices 657 k -> 368 k a frame; timing within
  that (hot) run's noise (frame 72.4 -> 68.7 ms, GPU work 30.1 -> 31.2 ms@858). Kept because it is exactly
  the same picture with 290 k fewer vertices (helps vertex-bound views and weaker GPUs).
- Together on the route (Realistica, uncapped): **14.4 / 17.3 -> 19.4 / 20.4 fps** with sub-cells + sort at
  a similar GPU clock; GPU work per frame 48 -> 37 -> 32.5 ms@858 with the water culling.
- **32e3bef - Realistica facade LOD (inbox 7 #1)**: the full procedural facade shader within ~70 m, the light
  (Semplice) facade shader beyond, crossfaded with a per-pixel dither over 15 m: both shaders compute the same
  dithered threshold and discard on opposite sides, so every pixel is drawn by exactly one (no line, no gap).
  Chunks entirely past the band skip the full pass. Reflection unchanged. Held view: GPU work 29.4 -> 26.9 ms@858
  (-8.5 %), frame 62.9 -> 57.9 ms. Shots `real_faclod_before/after.png` (walls 20-300 m in view): the far
  palazzi are a little flatter; no visible band. Screenshots at fixed 30/70/150 m from one wall were not taken
  (time); the held view has walls at all those distances.
- **f6735b8 - Realistica dynamic resolution 75-100 % (inbox 7 #3)**: a fixed "Risoluzione" pinned min = max;
  now Realistica may go down to 75 % of it (High/Balanced floor 0.85/0.8 -> 0.75). Held view 100 % vs 75 %:
  GPU work 38.5 -> 31.1 ms@858 (-19 %), frame 49.1 -> 36.2 ms. On the route it sat at 0.75 all the time
  (still below 60). Shots `real_res_100.png` / `real_res_75.png`. The settings page still calls it a fixed
  resolution - the label may want "max".
- Inbox 7 #2 (reflection: far LOD past 80 m + redraw every 2nd frame while moving): written and A/B'd at the
  held view: 27.6 -> 28.8 ms (no gain there; the half-rate part only acts while moving, which the held A/B
  cannot show and there was no time for a route A/B). Reverted per "measure before keeping"; next round: route A/B.
- Inbox 7 #4 (near water grid LOD) and the Semplice hitch fixes: not done (time); described above / below.
- Bench only (inert in normal play): pass switches, pass-cost cycle, uncap, scale lock, GPU-work A/B script
  (`tools/bench/ab.sh <name> <mode> <switch> [scale]`), autopilot fix (inbox 3), hitch attribution log.

## Tried and reverted (measured, no gain or not the same picture)
| idea (inbox 6 #) | result | decision |
|---|---|---|
| facade depth prepass (depth-only facades, then the full shader with LEQUAL, invariant position) | neutral within noise (+-1-2 ms); Mali's forward pixel kill already removes most overdraw once chunks are sorted | reverted |
| facade shader, same output, less work: constant palette array, Istrian-stone fetch only where stone is (textureGrad), salt/tide noise only below 2.7/1.9 m | GPU work 32.1 -> 34.0 ms@858 (slower: the compiler already skipped that work, the branches cost) | reverted |
| #1 reflection with the light facade/generic shaders | GPU work 24.56 -> 24.51 ms: the reflection target is 0.42 scale and its cost is mostly vertices, not facade pixels | reverted |
| #1b reflection: chunks past 90 m mirrored with their far version (lod prisms) | GPU work 40.1 -> 39.5 ms (-1.4%) at the held view (reflection redrawn every 2nd frame there) | reverted (small, and a visible change in the mirror image) |
| facade meshes split into sub-cells too (only cells in view) | facade vertices 1088 k -> 754 k a frame, GPU work 26.9 -> 27.0 ms: the frame is pixel-bound at this view | reverted (no gain measured) |
| #2 distance LOD of the wall noise (streaks + mottling replaced by their average past 90-130 m) | 29.91 -> 29.60 ms@858 (-1%) at the held view; risk of a visible change for 1% | reverted |
| #3 mediump in the facade shader | not tried: the shader's hashes/noise and window patterns run on metre-scale world/UV coordinates (fract(fz/0.07) at 30 m etc.) and need highp; the remaining colour maths is a small share | - |
| #4 merged texture fetches | not tried (atlas/baker change, too big for the time) | next round |
| #5 water/ground after opaque | already so: ground first (cheap), facades, props, then sky only where nothing covers it, then water | - |
| Semplice: frame-limiter sleep skipped when the display already runs at the target rate (the sleep sat before the swap and pushed the GPU work late; most Semplice hitches came after 5-8 ms CPU frames); chunk uploads spread over frames (4 MB/frame) | written and building, but not measured after the goal changed to Realistica: taken out of the branch (kept outside the repo) | next round, A/B on Semplice |

## What 60 fps in Realistica would cost (levers measured, NOT applied - the developer's call)
Held Rialto view, scale 1.00 (the player's setting), one cycle run, GPU work per frame @858 MHz:
| switched | GPU work | vs all on (35 ms) |
|---|---|---|
| all on | 35.2 ms | - |
| light facade shader (Semplice's) everywhere | 19.4 ms | -45% |
| 70 % internal resolution | 27.5 ms | -22% |
| no water pass | 27.0 ms | -23% |
| no reflection | 29.4 ms | -16% |
(1-2 steps each: +-10%.) Even the light facades leave ~19 ms@858 = ~30-48 ms at the clocks this phone sustains.
To reach ~8-12 ms@858 Realistica would need roughly: light facades beyond ~60-80 m (a facade LOD that switches
shader by distance, with the full procedural one only near the boat) + ~75 % resolution with dynamic scaling
+ the reflection at lower rate/LOD + a cheaper near water grid (0.5 m step = 300 k vertices with the wave
vertex shader). Each of those changes the look somewhat; I did not commit them (rule: Realistica must look the
same).

## Inbox 4: frame cap in normal play
- The phone's display setting is "Standard" (`refresh_rate_mode=0`, `mActiveRenderFrameRate=60`): the panel runs
  at 60 Hz, so with the normal swap (interval 1) no frame above 60 fps can be shown, and the game's own limiter
  (GameRenderer, sleep to 1/fpsTarget) also holds 60. Normal play cannot render above 60 here.
- With "Adaptive" (120 Hz) the game asks the surface for 60 (`setFrameRate(fpsTarget)`) and the same limiter holds
  60 even if the compositor stays at 120 - not measured (I did not change the phone's display mode).
- The capped Semplice route run below (bench extras but no `bench_uncap`: limiter and vsync as in normal play)
  shows the cap: avg fps never above 60. "Uncapped" numbers come only from `bench_uncap` (swap interval 0 + no
  limiter sleep), which exists only in bench runs.
- Side finding (Semplice, for a next round): the limiter's sleep sits BEFORE GLSurfaceView's swap, i.e. before
  the frame goes to the GPU; on a 60 Hz panel (where vsync already holds 60) it delays the GPU work by up to
  ~10 ms, and most Semplice hitches (22-27 ms frames after only 5-8 ms of CPU work, 85 of 94 in a minute) look
  like exactly that. Fix written (skip the sleep when the display rate <= target, glFlush before sleeping
  otherwise) but not measured after the goal changed; see "Tried".

## Screenshots
`handoff/shots/r2/` (1280 px):
- `route_final_real_a/b.png`: final state on the route (Realistica at 0.75 scale, facade LOD): a vaporetto
  close up (the requested close-up) and the Grand Canal.
- `real_faclod_before/after.png`, `real_res_100/75.png`, `real_wcull_before/after.png`: the later changes.
- `cycle_view.png`: the held view used for every A/B (Rialto stop, facing the bridge).
- `real_cells_before/after.png`, `real_sort_before/after.png`: each committed change off/on, same spot, same run
  (taken 3 s into each A/B step) - no visible difference.
- `route_real_h13_a/b.png`, `route_real_h22_a/b.png`: Realistica on the route after the changes, day and night
  (lit windows, vaporetti, reflections). `route_simple_h13_a/b.png`, `route_simple_h22_a/b.png`: Semplice.
  (hour forced with bench_hour; the HUD clock shows the real time.)

## Open problems / ideas for the next round
0. Still short of 60 after inbox 7 (23.7 / 26.4 fps capped). Next levers by measured size: the light facades
   from nearer (e.g. 40 m: the "faclow everywhere" lever was -45 %), the reflection at half rate while moving
   (route A/B), the near water grid LOD, and the vertex format.
1. (done in part via inbox 7) Decide what Realistica may change to reach 60 on this phone (see "What 60 fps in Realistica would cost"):
   the only big levers are the facade shader by distance (full procedural walls only near the boat, the light
   one beyond ~60-80 m: ~-45% GPU if it were everywhere) and resolution (fixed 100 % today; Realistica's dynamic
   floor 0.85 is never used with that setting). Next round: a facade LOD by distance with A/B screenshots at
   several distances, then 75-85 % dynamic resolution.
2. The water: ~0.45 M vertices (near grid 0.5 m step, 300 k vertices with the wave vertex shader) and ~5 ms in
   the pass table; a radial/LOD grid would keep the near waves and cut the vertices.
3. The reflection: while moving it is redrawn every frame with the whole city out to 260 m (~0.7 M vertices);
   the light shaders there did not help (vertex-bound), but drawing only the chunks' far LOD (lod meshes) beyond
   ~80 m in the reflection, or redrawing it every 2nd frame while moving, would.
4. Vertex format (round 1 idea 2): non-indexed, 48 bytes a vertex, 4 M vertices a frame in Realistica =
   ~190 MB of vertex reads per frame. Indexed + packed (half positions, int8 normals) would cut that ~3x.
5. Semplice hitches: the limiter-before-swap fix and the chunk upload spreading are written (kept outside the
   repo, ready to re-apply); A/B them on Semplice with the route harness (hitch attribution log is in Bench).
6. Battery Saver caps this phone's GPU at 403 MHz: worth a hint in the game (Realistica at ~14 fps with it on).
7. Autopilot: 2-6 stuck recoveries a minute at the two turn-rounds (Rialto and Accademia stops). The frames
   are dropped correctly, but a U-turn manoeuvre (or legs that end in open water) would waste less run time.
8. `bench_uncap` cannot exceed 60 here (swap interval 0 ignored); headroom must be read from GPU work / CPU ms.

## Phone settings
Changed for the session: screen timeout 30 min, `svc power stayon true`, brightness manual 40,
`persist.log.tag I`, Battery Saver OFF (it was ON). All restored at the end (see the end of this file).
