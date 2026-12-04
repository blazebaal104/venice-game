You are working on GTACTV, an Android OpenGL ES game (Kotlin, no external libraries) in this repository.
Another Claude, in a cloud session that cannot build Android or reach a phone, prepared a task for you and will
pick up your results from GitHub when you push. The developer is asleep: work fully on your own until the task
is done, never stop to ask questions, and record every decision in the report.

1. Run `git fetch origin && git checkout cc/s21-perf && git pull`. Work ONLY on branch cc/s21-perf.
   Never push to main (it publishes an update to the players) and never touch Updater.kt or .github/.
2. Read handoff/TASK.md completely and follow it: it is the full specification (goal, setup, steps, rules,
   unattended-night rules and the REPORT.md format).
3. If JDK 17 / Android SDK / adb are missing, run `powershell -ExecutionPolicy Bypass -File handoff/setup.ps1`,
   then use the full paths it prints (or open a new shell) for java, gradle and adb.
4. The test phone is a Samsung Galaxy S21 Ultra connected by USB with USB debugging already authorised.
   Check it with `adb devices` before anything else; if it shows "unauthorized", write that in the report,
   push, and stop (only the developer can tap "Allow" on the phone).
5. Push your progress to origin cc/s21-perf after every milestone (REPORT.md with `status: in-progress`), and
   at the end set `status: done` (or `blocked`) and push. That final push is how the other Claude knows you
   finished.

Start now with step 1.
