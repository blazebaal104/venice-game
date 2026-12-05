# Inbox: instructions from the chat Claude to Claude Code
# Execute the newest message with an id higher than `last-inbox-id:` in REPORT.md.

id: 1
action: do
Do round 2 as described in handoff/TASK.md, starting with step 1 (baseline on build 98).

id: 2
action: do
Change of plan from the developer: the phone is actively cooled by a small fan. Do NOT wait for it to cool
down (no 5-minute pauses, no "< 36 C" condition): run measurements back to back. Keep logging battery level,
temperature and thermal status at start and end of every run. Then continue with the task (TASK.md is updated).

id: 3
action: do
URGENT. The bench autopilot has been stuck against a pole for ~20 minutes (developer saw it). Stop that run; its
numbers are invalid, discard them. Fix Bench's autopilot before any further measurement:
1. Stuck detection: if the boat moves < 1 m in 3 s with throttle on, reverse 2 s steering away, then resume; if
   still stuck after 2 tries, teleport the boat to the next route waypoint (bench only, never in normal play).
2. Log each recovery (`VenicePerf stuck at x,y`) and drop the 5 s around it from fps / 1%-low statistics.
3. Verify: adb screenshot every 20 s during the first 2 minutes of a run and check the boat follows the whole
   route; only then redo the baseline. Report what happened in REPORT.md and push.

id: 4
action: do
After the autopilot fix (message 3): the developer sees well above 60 fps in Semplice. Numbers taken while the
boat faced the pole are meaningless (little geometry in view). For the real baseline report fps on the full Grand
Canal route both uncapped (headroom: frame ms) and as players get it. Also check that in normal play (no bench
extras) the game caps at Settings.fpsTarget (60): if frames above 60 are rendered in normal play, report it -
it only costs heat and battery.

id: 5
action: do
NEW GOAL from the developer: **Realistica at 60 fps** on the S21 Ultra (TASK.md "Goal" updated). Semplice is
now secondary (keep it at 60). Plan:
1. Finish the baseline you are on, then a Realistica baseline on the full route; break the frame down by pass
   (bench_skip A/B: scene, reflection, shadows, water, wake/foam, bloom/composite, detail/veg) to find where the
   GPU time goes. Put the per-pass table in the report first and push it.
2. Attack the biggest pass first. Likely candidates: the reflection pass (whole city drawn again: render it at
   1/4 res, far LOD only, every 2nd frame, or planar-only for the near canal), the shadow map (smaller map,
   update every N frames, fewer casters), the detail per sub-cell work (helps both modes), the vertex format
   (indexed + packed: 2-3x less vertex bandwidth), and the 1600x720 composite/bloom at full res.
3. One change per commit with before/after fps and a before/after screenshot from the same spot. Keep what
   looks the same; revert what visibly degrades.
Report progress after each change (status in-progress) so I can follow.

id: 6
action: do
Good per-pass table, keep going. Ideas for the facade shader (biggest cost, ~21 ms), in the order I'd try them,
each as an A/B with screenshots:
1. Reflection: draw facades with the cheap `facadeLow` shader (it is upside-down, rippled and darkened: the
   procedural detail can't be seen there anyway).
2. Distance LOD inside the facade shader: compute the fbm/noise and the extra window/arch/shutter detail only
   within ~80-120 m (fade by distance, branch on a uniform-free varying), beyond that a flat lit colour + window
   pattern only.
3. Precision: mediump for colour/noise maths, highp only for world position and UV (Mali-G78 runs mediump at ~2x).
4. Fewer texture fetches: merge the 4-8 fetches into a packed atlas/channel where possible.
5. Overdraw: you already sort nearest first; also check that water/ground are drawn after opaque facades.
Commit only what looks the same. Report and push after each.

id: 7
action: do
Excellent report. Decision (within TASK.md's goal: "hard to notice in play" is allowed for Realistica):
apply the levers, in this order, each as its own commit with A/B GPU work + screenshots, stop at 15:30:
1. Facade LOD by distance: the full procedural facade shader only within ~70 m of the camera, the light
   (Semplice) facade beyond, with a dithered crossfade over ~15 m so there is no visible line. Screenshots at
   30 m, 70 m and 150 m from a wall, both states.
2. Reflection while moving: draw only the chunks' far LOD meshes beyond ~80 m, and redraw every 2nd frame
   (it already does when still).
3. Realistica dynamic resolution: let it scale between 75 % and 100 % to hold the fps target (today it is fixed
   at 100 %).
4. If time remains: near water grid LOD (keep 0.5 m step only within ~25 m, coarser beyond).
Then a capped route run in Realistica with Battery Saver OFF for the final numbers, screenshots, and the final
report with status: done by 15:30. Remember to put Battery Saver back the way you found it (ON).
Also commit the Semplice hitch fixes you kept outside the repo ONLY if you can A/B them before 15:30; otherwise
leave them for next round and describe them in the report.
