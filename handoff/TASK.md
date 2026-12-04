# Handoff task for Claude Code: test and optimise GTACTV on the Galaxy S21 Ultra

Written by the Claude chat session that works on this repo from the cloud (it cannot build Android, run the
game or reach a phone). You run on the developer's Windows PC with the phone connected over USB. When you are done
you push this branch; the chat session sees the push, reads `handoff/REPORT.md`, merges the work into `main`
and carries on. Work only on this branch (`cc/s21-perf`). Never push to `main`, never edit the update system
(`Updater.kt`, `.github/workflows/build.yml`): pushing to main publishes an update to the players.

## Goal

Make the game run at a **steady 60 fps on "Semplice" graphics on an older phone**, so that even weaker phones hit
60 in reduced graphics and new phones handle it easily. Test device: **Samsung Galaxy S21 Ultra** (Exynos 2100,
Mali-G78 GPU, 2021). The S21 Ultra is much stronger than the weakest phones we care about (e.g. Galaxy A15,
Mali-G57), so leave headroom: Semplice must hold 60 fps with **at least 30% spare frame time** (GPU+CPU frame
under ~11.5 ms), measured over **10 minutes** so heat throttling is included.
"Realistica" must not lose quality; just measure it and report.

## Setup

1. JDK 17, Android SDK (platform 35, build-tools 35) and platform-tools (adb) on the PC; if anything is missing run
   `powershell -ExecutionPolicy Bypass -File handoff/setup.ps1`. Build with `gradlew.bat assembleDebug` (the repo's keystore signs it:
   same key as the published builds, so it installs over the player's copy).
2. Phone: developer options + USB debugging. `adb devices` must list it.
3. Install: `adb install -r app/build/outputs/apk/debug/*.apk`. Logs: `adb logcat -s Venice:* AndroidRuntime:* libEGL:* *:E`.
4. Screenshots: `adb exec-out screencap -p > shot.png`. Touch input: `adb shell input tap/swipe` (look at
   `ui/HudView.kt` / `ui/Controls.kt` for where the throttle and steering are).

## Working unattended (this runs overnight)

The developer starts you and goes to sleep. Nobody will answer questions until morning, so:
- Never stop to ask. Decide, write down what you decided in the report, and carry on.
- Keep the phone usable: at the start run `adb shell svc power stayon usb` and
  `adb shell settings put system screen_off_timeout 1800000`; before every scripted run wake it with
  `adb shell input keyevent KEYCODE_WAKEUP` and `adb shell wm dismiss-keyguard`. Restore the timeout
  (`settings put system screen_off_timeout 30000`) and `svc power stayon false` when you finish.
- If the phone disappears from `adb devices`, run `adb kill-server && adb start-server`, wait, retry a few times;
  if it is really gone, finish what you can without it and say so in the report.
- Push progress: after each milestone (smoke test done, measurements done, each optimisation) update
  `handoff/REPORT.md` with `status: in-progress` and push, so the work is never lost. Set `status: done`
  (or `blocked`) only at the very end.
- Hard stop at **04:00** (PC clock, Italy) even if the inbox says nothing: restore the phone settings, push the
  report with `status: done` and what is left, and end. The chat Claude normally sends `action: stop` around 03:40.
- Let the phone cool down for 5 minutes (screen off) between the two 10-minute runs, so the second mode is not
  measured on a hot phone.

## Steps

1. **Smoke test.** Fresh install, launch, wait through loading ("Compilo luce ed effetti…"), reach the menu,
   start the game. Any crash, shader compile/link error or GL error goes in the report with the full log lines.
   Do it for Semplice and for Realistica.
2. **Measure.** Add a debug-only frame-time logger if there is none good enough (the in-game FPS counter is
   `Settings.showFps`): log average fps, 1% low and the GPU/CPU split (GL timer queries if the driver supports
   them) once per second with tag `VenicePerf`. Scripted run per mode: menu, start, drive 60 s along the Grand
   Canal near vaporetti (Rialto area), then the 10-minute steady run. Note battery temperature
   (`adb shell dumpsys battery`) at start and end.
3. **Optimise Semplice** until the goal is met. Rule of thumb: find the biggest cost first (draw calls, overdraw,
   shader cost, vertex count, CPU per frame), fix it, measure again. Ideas, not orders: fewer draw calls for the
   city tiles, cheaper water/fog in Semplice, lower render distance only as a last resort, the simple boat models
   (`assets/live/*_lod.mesh`) are already used in Semplice. Note: `Settings` puts phones detected as low-end on a
   30 fps target - check whether the S21 Ultra is classified correctly and whether the 60 fps target is reachable.
   Each optimisation is its own commit with a clear message and the before/after numbers.
4. **Screenshots** (both modes): a vaporetto close up, a motoscafo, the water, a bridge, the city at night. Put them
   in `handoff/shots/` (PNG, scaled to max 1280 px wide).
5. **Report**: write `handoff/REPORT.md` (format below), commit, and `git push origin cc/s21-perf`.

## Rules

- Commits only to `cc/s21-perf`. No new libraries (the app uses none). Keep "Realistica" looking the same.
- Every shader must still compile and link (on the phone: check logcat at load).
- If something blocks you (phone not detected, build fails for an environment reason), write it in the report
  and push anyway - a report that says what went wrong is still useful.

## REPORT.md format

```
# Report
status: in-progress | waiting | blocked | done
last-inbox-id: N
tested commit: <sha>   device: <model, Android version, GPU from logcat/GL_RENDERER>
## Crashes and errors
## Performance            (table: mode | scene | avg fps | 1% low | frame ms GPU/CPU | temp start->end)
## Changes made           (commit sha - what - before -> after)
## Screenshots            (list of files in handoff/shots)
## Open problems / ideas for the next round
```
