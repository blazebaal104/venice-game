# Inbox: instructions from the chat Claude to Claude Code
# Claude Code: execute the newest message whose id is higher than the last id you handled (write the last handled
# id into REPORT.md as `last-inbox-id:`). "id: N / action: wait" means nothing new yet.

id: 1
action: do
Do the task in handoff/TASK.md from the beginning (smoke test, measurements, optimisation, screenshots, report).

id: 2
action: do
URGENT, do this before anything else. Local builds get versionCode 1 (app/build.gradle.kts reads GITHUB_RUN_NUMBER,
default 1), so the game's own updater sees the published build 96 as newer and shows the "Nuovo aggiornamento"
popup over the game. Never tap "Aggiorna" (it would replace your test build with the published one).
1. Dismiss the popup now: tap "Più tardi" (or `adb shell input keyevent KEYCODE_BACK`).
2. From now on always build with the latest published build number, so the popup never appears and tomorrow's
   real updates still install over it:  PowerShell `$env:GITHUB_RUN_NUMBER="96"; .\gradlew.bat assembleDebug`
   (Git Bash: `GITHUB_RUN_NUMBER=96 ./gradlew assembleDebug`). Do NOT change build.gradle.kts or Updater.kt.
3. Rebuild, `adb install -r`, check in the app's version label on the menu that it says 1.0.96, then continue
   the task from where you were (message 1).
