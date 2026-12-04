# Report
status: in-progress
last-inbox-id: 2
tested commit: 0010973   device: Samsung Galaxy S21 Ultra SM-G998B (Exynos 2100), Android 15, GL_RENDERER "Mali-G78" (14 cores, r38p0 driver), OpenGL ES 3.2, display at 60 Hz

## Setup notes (decisions made unattended)
- The repo given to me was in `C:\WINDOWS\system32\venice-game`, which a non-admin shell cannot write to (`.git/FETCH_HEAD: Permission denied`). I cloned branch `cc/s21-perf` into `C:\Users\lynch\venice-game` and work there.
- No JDK 17 / Android SDK were installed. Instead of `setup.ps1` (its winget JDK install needs an admin/UAC prompt nobody could click overnight) I unpacked Temurin 17 into `C:\Users\lynch\jdk` and the Android command-line tools into `%LOCALAPPDATA%\Android\Sdk` (platform-tools, platforms;android-35, build-tools;35.0.0). `local.properties` uses forward slashes (backslashes broke Gradle: "The filename, directory name, or volume label syntax is incorrect").
- Inbox 2 done: every build uses `GITHUB_RUN_NUMBER=96`; the menu shows "versione 1.0.96" and no update popup.
- The phone had `persist.log.tag=Settings`, which silences ALL app logs (the leading "S" means Suppress). Set to `I` for the night; it will be put back at the end.
- Battery was at 15% and still drains slowly on the PC's USB port while the game runs; screen brightness lowered (restored at the end).
- Git identity for commits: repo-local `Claude <noreply@anthropic.com>`, same as the branch's existing commits.

## Crashes and errors
- Smoke test of the unmodified build (Semplice + Realistica via menu): boots, menu, game. No shader compile/link errors, no GL errors, no Java crash.
- Log noise (harmless, pre-existing): every start logs `E Venice: mesh landmarks/z_*.mesh  FileNotFoundException` for each `z_*` line of `landmarks/landmarks.txt` (z_ducale, z_prigioni, z_basilica, z_procv, z_procn, z_ala, z_lib, z_zecca, z_orolog, z_ferrovia, z_ferrovia_steps). Those lines are exclusion zones without a mesh, the loader tries the mesh anyway. Suggest skipping the mesh load for `z_` names.
- My own harness crashed once (native SIGSEGV in `libGLES_mali.so gles_fb_flush_compute_nx` from `glGetQueryObjectuiv`) when the render targets were re-created while a timer query was pending. Fixed in the harness (queries drained before targets are deleted); the game itself does not use queries.

## Performance
(measuring - baseline runs in progress)

## Changes made
- 0010973 - bench harness (`Bench.kt`, inert unless launched with bench extras from adb; `handoff/bench/run.sh`, `summ.py`).

## Screenshots
(todo)

## Open problems / ideas for the next round
(todo)
