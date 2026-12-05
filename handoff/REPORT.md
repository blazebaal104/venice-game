# Report (round 2)
status: in-progress
last-inbox-id: 3
tested commit: (baseline) 87f890f = main ef5c0e7 + bench commits   device: Samsung Galaxy S21 Ultra SM-G998B, Android 15, Mali-G78 r38p0, display 60 Hz, on a charger with a fan

## Inbox 3: the stuck autopilot (what happened)
- 13:10 start. The phone was "unauthorized" in adb for ~2 min (USB debugging prompt), then fine; no adb restart.
- 13:15 first Semplice baseline started on build 98. After ~2 min I saw from the log (`x=-286 y=373 kmh=0`,
  "stuck, backing off" / "stuck, respawn" every few seconds) and a screenshot that the boat was stuck against a
  pier next to the Rialto start point: the old recovery ("respawn" = find water at the same spot) put it back
  on the same pier each time. I stopped that run at 13:17 (it never got to a SUMMARY). Its numbers are discarded.
- 13:18-13:26 two more attempts with intermediate fixes (jump to the aim point; leg turn-round) still got stuck
  (at the Accademia end, the reversing reset the stuck counter); I stopped both after 1-2 min. All their numbers
  are discarded too: nothing from before 13:34 is used anywhere in this report.
- 13:27 inbox 3 arrived; implemented it as specified (commit 87f890f, bench only):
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

## Performance
(filled in as runs finish)

## Changes made
(filled in as they are committed)

## Open problems / ideas for the next round
(at the end)
