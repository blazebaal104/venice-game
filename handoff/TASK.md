# Handoff task, round 2: GTACTV on the Galaxy S21 Ultra - remove the vertex load and the hitches in "Semplice"

Written by the chat Claude that directs this work through GitHub (it cannot build Android or reach a phone).
Round 1 is in `handoff/REPORT_round1.md` (read it: findings, numbers, tools, quirks of this PC and phone).
Work only on branch `cc/s21-perf-2`. Never push to `main` (it publishes an update to the players), never edit
`Updater.kt` or `.github/`. The chat Claude reviews your pushes, writes your next instructions in
`handoff/INBOX.md`, and merges your finished work into main itself.

## What is already set up on this PC (from round 1)
- Clone at `C:\Users\lynch\venice-game` (do NOT use the one under `C:\WINDOWS\system32`): `git fetch origin && git checkout cc/s21-perf-2`.
- JDK 17 in `C:\Users\lynch\jdk`, Android SDK in `%LOCALAPPDATA%\Android\Sdk`, `C:\Users\lynch\env.sh`.
  `local.properties` with forward slashes. Build: `GITHUB_RUN_NUMBER=98 ./gradlew assembleDebug`
  (98 = latest published build: no updater popup, real updates still install over it).
- Bench harness on main: `Bench.kt` + `tools/bench/run.sh|shots.sh|summ.py` (copy to `C:\Users\lynch\work` if
  your scripts expect them there). `adb shell setprop persist.log.tag I` before logging, back to `Settings` at the end.
- Don't `adb kill-server` (the phone comes back "unauthorized").

## This round: the phone is at 96%, on a charger, actively cooled by a small fan
No cool-down pauses: run the measurements back to back. Still log battery level, battery temperature and
thermal status at the start and end of every run, so the numbers can be read correctly.

## Goal (changed by the developer at 13:43)
**Realistica at 60 fps on the S21 Ultra** on the Grand Canal route (it was 12-16 fps in round 1, GPU-bound:
~180 draws, 7 M vertices/frame, reflection pass, shadows, post). Semplice must stay at 60 fps.
Keep Realistica looking as close as possible to now; allowed: lower internal resolutions or update rates of
expensive passes (reflection, shadow map, bloom), cheaper versions of shaders, fewer/smaller vertices, culling,
dynamic resolution, as long as the difference is hard to notice in play. Every change: before/after fps AND a
before/after screenshot from the same spot.

## Steps (each optimisation = its own commit with before/after numbers in the message)
1. Baseline on the current main (build 98): Semplice and Realistica, 60 s + 600 s each, cool phone.
2. Detail per sub-cell (round 1, idea 1): split each chunk's detail (and generic) mesh into ~64 m sub-cells at
   load time (sort the triangles by sub-cell, keep one VBO, draw only the sub-ranges within the fade distance
   with glDrawArrays(first, count)). No change to the baked asset files unless unavoidable. Target: detail
   vertices/frame from ~1 M to ~0.3 M.
3. Hitches (round 1, idea 4): spread chunk uploads over frames (budget per frame, glBufferSubData in slices),
   and stop re-creating render targets on each dynamic-resolution step (allocate once at max scale, render
   into a viewport). Target: 1% low >= 55 fps.
4. If time remains: the menu flyover (far LOD only / fewer chunks), then the `z_*` landmark log noise.
5. Screenshots after the changes (Semplice + Realistica, day + night, plus a motoscafo/vaporetto close up if
   one comes by) in `handoff/shots/` to prove nothing visible changed.
6. Report in `handoff/REPORT.md`, same format as round 1, plus a before/after table for every change.

## Rules
- Stop at **15:30** (PC clock) at the latest: restore the phone settings, push the report with `status: done`.
- Never stop to ask; decide, write the decision in the report, carry on. Revert anything unfinished.
- Every shader must compile/link (check logcat at load). No new libraries.
- After every milestone: REPORT.md with `status: in-progress`, `last-inbox-id: N`, commit, `git pull --rebase
  origin cc/s21-perf-2`, `git push origin cc/s21-perf-2`.
- Mailbox loop: when an inbox message is done, set `status: waiting`, push, then loop `sleep 180`,
  `git pull --rebase origin cc/s21-perf-2`, read `handoff/INBOX.md`; run any message with a higher id; leave
  only on `action: stop` or at 15:30.
