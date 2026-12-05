# Report (round 2)
status: in-progress
last-inbox-id: 5
tested commit: (baseline) 8478c4f = main ef5c0e7 + bench commits   device: Samsung Galaxy S21 Ultra SM-G998B, Android 15, Mali-G78 r38p0, display 60 Hz, on a charger with a fan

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

## Performance
(route runs at the end)

## Changes made
(filled in as they are committed)

## Open problems / ideas for the next round
(at the end)
