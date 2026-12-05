# Report
status: done
last-inbox-id: 3
tested commit: 1bc6cd5 (+ bench commits 5af61bf, 5d1b6f4)   device: Samsung Galaxy S21 Ultra SM-G998B (Exynos 2100), Android 15, GL_RENDERER "Mali-G78" (14 cores, driver r38p0), OpenGL ES 3.2, display at 60 Hz

Finished at 01:12 per inbox 3 (hard stop 01:40; phone settings restored, everything pushed). The 10-minute runs were NOT done (no time after the new stop):
every number below is from 150 s scripted runs (60 s + 60 s phases) on a phone that was already hot.

## Setup notes (decisions made unattended)
- The repo was in `C:\WINDOWS\system32\venice-game`, which a non-admin shell cannot write (`.git/FETCH_HEAD: Permission denied`). I cloned `cc/s21-perf` into `C:\Users\lynch\venice-game` and worked there.
- No JDK 17 / Android SDK. Instead of `setup.ps1` (its winget JDK install wants a UAC click) I unpacked Temurin 17 into `C:\Users\lynch\jdk` and the command-line tools into `%LOCALAPPDATA%\Android\Sdk` (platform-tools, android-35, build-tools 35.0.0). `local.properties` needs forward slashes (`sdk.dir=C:/Users/...`); backslashes broke Gradle.
- Inbox 2: every build uses `GITHUB_RUN_NUMBER=96`; menu shows "versione 1.0.96", no update popup.
- The phone had `persist.log.tag=Settings`: that silences ALL app logs (leading "S" = suppress). Set to `I` for the night, put back to `Settings` at the end. If you want logcat from the game later: `adb shell setprop persist.log.tag I`.
- Do NOT `adb kill-server` on this PC: the phone came back as `unauthorized` for ~30 s (the authorisation is apparently not saved with "always allow").
- Touches kept arriving on the screen during the night (map opened by itself, pins dropped in the lagoon, `getevent` showed real touch-downs at changing positions): either someone was using the phone or ghost touches from charging on the PC's USB. Bench runs now set `FLAG_NOT_TOUCHABLE` on the game window (bench only).
- Battery was 12-16% all night (the PC's USB barely charges it under load) and the phone ran hot: battery 37 -> 44 C, thermal status 2-3 ("moderate"/"severe"), GPU clock held around 340-400 MHz of 858. All numbers are throttled numbers.
- Phone restored: screen_off_timeout 30000, `svc power stayon false`, brightness back to auto, log tag back. The game was force-stopped; its saved mode is now Realistica (what auto-tune picks for this phone anyway), damage setting unchanged.

## Crashes and errors
- Game: no crash, no shader compile/link error, no GL error in either mode (boot, menu, game; logcat checked every run).
- Log noise (pre-existing, harmless): every start logs `E Venice: mesh landmarks/z_*.mesh FileNotFoundException` for each `z_*` line in `landmarks/landmarks.txt` (z_ducale, z_prigioni, z_basilica, z_procv, z_procn, z_ala, z_lib, z_zecca, z_orolog, z_ferrovia, z_ferrovia_steps): those lines are exclusion zones with no mesh, `loadLandmarks` tries to load one anyway. Skip `loadMeshData` for `z_` names.
- Harness only (not the game): reading EXT_disjoint_timer_query results crashes the Mali-G78 r38p0 driver (SIGSEGV, null deref in `libGLES_mali.so gles_fb_flush_compute_nx` <- `glGetQueryObjectuiv`), first when the window surface was resized by the Semplice switch, then again after I had fixed that. Timer queries are now opt-in (`--ez bench_gpuq true`); GPU load is read from `/sys/kernel/gpu/gpu_busy` + `gpu_clock` (readable over adb) instead. Also: per-pass timer queries on this tiler overlap and are meaningless; only whole-frame values are.

## Performance
Scripted run: `handoff/bench/run.sh <name> simple|real 150 60,60` - force-stops, starts the game with bench extras, skips the menu, autopilot drives Rialto <-> Accademia on the Grand Canal (vaporetti, Rialto stop), logs once a second.
"CPU" = GL-thread work per frame (simulation + draw submission, without the wait for a window buffer). "GPU" = gpu_busy x clock / 858 MHz, i.e. the frame's GPU work expressed at full clock (the real frame time on the GPU is longer because the clock was thermally held at ~400 MHz).

| mode | scene | avg fps | 1% low | frame ms GPU (@858MHz) / CPU | temp start->end (battery) |
|---|---|---|---|---|---|
| Semplice, before | Grand Canal, first 60 s | 58.3 | 33.9 | 6.5 / 5.5 | 37.0 -> 40.5 C |
| Semplice, before | next 60 s | 59.4 | 46.5 | 6.5 / 5.2 | |
| Realistica, before | Grand Canal, first 60 s | 12.7 | 10.0 | 7.8 (GPU 100% busy at 402 MHz) / 17.3 | 40.5 -> 41.3 C |
| Realistica, before | next 60 s | 15.2 | 10.0 | same / 15.6 | |
| Semplice, after 1bc6cd5 | Grand Canal, first 60 s | 59.2 | 41.2 | 5.5 / 7.3 | 42.4 -> 42.4 C |
| Semplice, after 1bc6cd5 | next 60 s | 59.6 | 46.0 | 5.5 / 7.6 | |

Other facts from the logs:
- Semplice renders 1120x504 (0.7 of the 1600x720 surface), ~65-75 draw calls, but **2.9 M vertices a frame** (non-indexed, 48-byte vertices). Per category (kverts/frame, Rialto area): detail (balconies, shutters, sills, antennas) 1266, facade 550, generic 290, player boat 206, landmarks 125, mirror-image pass 89, veg 37, LOD facades 37, moored 14. Draw calls are not the problem; vertex count is.
- Realistica: ~180 draw calls, 7 M vertices/frame, GPU saturated: 12-16 fps on this hot phone. The title-screen flyover is also heavy (700+ draws, ~40 ms GPU, ~20-30 fps) in both modes.
- CPU: simulation ("sim": boat, fleet, gulls, navigation, streaming) is the largest CPU share, 4-6 ms in Semplice and ~11 ms in Realistica. The CPU column in the "after" row is higher, but the phone was hotter (thermal 3) and the GL thread does the same work; I would not read it as a regression without a cool-phone rerun.
- The 1% lows (21-30 ms frames) are hitches, not steady load: frame interval otherwise sits at 16.7 ms. Likely chunk uploads from the streamer and render-target re-creation when the dynamic resolution steps (both happen on the GL thread).
- S21 Ultra classification: `Settings.lowEnd("Mali-G78", 11 GB)` is false -> not low-end, fpsTarget 60, Realistica by default. Correct. Display mode is 60 Hz here (the device's 120 Hz mode was not selected because fpsTarget is 60).
- Goal status: Semplice holds ~59.5 fps average, but the GPU budget at full clock is 5.5 ms only in theory; with the clock thermally held at ~400 MHz the GPU is 84% busy, so there is NOT 30% headroom on a hot phone yet, and the 1% low is still 41-46 fps.

## Changes made
- 1bc6cd5 - Detail and vegetation drawn only for chunks whose square is within their fade distance (+24 m), instead of "centre within distance + half diagonal". Those props are fully dithered out past the distance anyway, so nothing visible changes in either mode. Semplice, same route, 150 s: vertices/frame 2.92 M -> 2.38 M (-19%), GPU load at full clock 6.5 -> 5.5 ms, avg fps 58.3/59.4 -> 59.2/59.6, 1% low 33.9/46.5 -> 41.2/46.0.
- 0010973, f7fe008, 5af61bf, 5d1b6f4 - bench harness: `Bench.kt` (inert unless launched with `bench_*` intent extras from adb: forces mode, skips menu, autopilot, VenicePerf log with fps / 1% low / CPU per pass / draws / vertices per category / temperature / thermal status, `bench_skip=` pass switches for A/B, `bench_hour=`), tiny hooks in GameRenderer/Gl/Controls/MainActivity, updater skipped in bench runs, `handoff/bench/run.sh` + `summ.py` (adds GPU busy/clock from sysfs), `shots.sh` not committed (trivial: start with bench extras, `screencap` at given seconds).
- Nothing half-done was left in: the vertex-shader cull I considered (collapse detail vertices past the fade distance) was dropped because long triangles crossing the cutoff could stretch into visible artefacts.

## Screenshots
`handoff/shots/` (1280 px, from the scripted drive near Rialto; hour forced with bench_hour - the HUD clock still shows the real time):
- semplice_day_35s .. 75s (5 files): Rialto bridge, vaporetto at the Rialto stop close up, water, facades.
- realistica_day_40s .. 80s (5 files): same route in Realistica (reflections, moored boats, palina, the Rialto).
- semplice_night_40s, semplice_night_55s; realistica_night_45s, realistica_night_60s: the city at night (lit windows).
- Missing: a dedicated motoscafo close-up (depends on traffic; none came close during the short runs).

## Open problems / ideas for the next round
1. Biggest remaining cost in Semplice: the detail mesh of the chunk(s) around the camera (~0.8-1.1 M vertices a frame) is drawn whole although only what is within 120 m survives the dither. Bake detail (and generic) per 64 m sub-cell (or sort into sub-ranges and use `drawRange`) so only cells within the fade distance are drawn. Expected: detail down to ~0.2-0.3 M vertices.
2. Vertex format: non-indexed triangles with 48-byte vertices (pos, normal, uv, attr as floats). Indexed meshes + half floats / packed normals would cut vertex bandwidth by ~2-3x for every mode. The baker already quantises positions in the .gtc files, the GPU just gets floats.
3. Player boat: 206 k vertices every frame in both modes; a lighter hull for Semplice (or merge small parts) would help weak phones.
4. 1% lows: spread chunk uploads over frames (one buffer per frame, glBufferSubData in slices) and avoid re-creating render targets on every dynamic-resolution step (allocate at max scale once and render to a viewport).
5. Semplice composite pass runs highp at the full 1600x720 surface with NaN repair taps, which an 8-bit scene does not need: a mediump Semplice composite without the NaN guards and bloom read is a cheap win for weak GPUs.
6. Title screen flyover: 700+ draws and ~40 ms GPU in the menu on this phone; it heats the phone before play starts. Use the far LOD only / fewer chunks there.
7. Realistica: GPU-bound at 12-16 fps on a hot S21 Ultra; worth a separate profiling round (it was only measured, as asked).
8. Do the planned 10-minute steady runs (60 s + 600 s, `run.sh name simple 700 60,600`) with the phone on a proper charger and cooled down, to get the thermal-steady numbers for both modes. `run.sh` and the harness are ready for it.
9. Remove the `z_*` mesh load noise (see Crashes and errors).
