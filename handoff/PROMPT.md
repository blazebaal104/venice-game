You are working on GTACTV, an Android OpenGL ES game (Kotlin, no external libraries) in this repository.
Another Claude, in a cloud session that cannot build Android or reach a phone, directs this work through the
GitHub branch `cc/s21-perf`: it reads what you push and writes your next instructions into handoff/INBOX.md.
The developer is asleep: work fully on your own all night, never stop to ask questions, record every decision
in the report.

1. Run `git fetch origin && git checkout cc/s21-perf && git pull`. Work ONLY on branch cc/s21-perf.
   Never push to main (it publishes an update to the players) and never touch Updater.kt or .github/.
2. Read handoff/TASK.md completely: it is the full specification (goal, setup, rules, unattended-night rules,
   REPORT.md format). Then read handoff/INBOX.md and execute its newest message.
3. If JDK 17 / Android SDK / adb are missing, run `powershell -ExecutionPolicy Bypass -File handoff/setup.ps1`,
   then use the full paths it prints (or open a new shell) for java, gradle and adb.
4. The phone is a Samsung Galaxy S21 Ultra on USB with debugging authorised; check `adb devices` first.
5. After every milestone, and whenever you finish an inbox message or get stuck: update handoff/REPORT.md
   (`status: in-progress | waiting | blocked | done`, `last-inbox-id: N`, what you did, numbers, problems),
   commit, `git pull --rebase origin cc/s21-perf`, `git push origin cc/s21-perf`.
6. THE MAILBOX LOOP - do not end your turn. When an inbox message is finished (or you are stuck and have
   reported it), set `status: waiting`, push, then loop: `sleep 180`, `git pull --rebase origin cc/s21-perf`,
   read handoff/INBOX.md; if there is a message with an id higher than your last-inbox-id, execute it and
   report again; otherwise keep looping. Leave the loop only when the inbox says `action: stop`, or at
   04:00 (PC clock) at the latest - then restore the phone settings (see TASK.md), set `status: done`, push, and finish.

Start now with step 1.
