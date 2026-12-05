Round 2 of the GTACTV performance work on the Galaxy S21 Ultra (same setup as last night).
1. Work in C:\Users\lynch\venice-game (not the copy under system32): `git fetch origin && git checkout cc/s21-perf-2 && git pull`.
   Work ONLY on branch cc/s21-perf-2. Never push to main, never touch Updater.kt or .github/.
2. Read handoff/REPORT_round1.md (what was found last night) and handoff/TASK.md (this round: goal, steps,
   rules, 15:30 stop), then handoff/INBOX.md and execute its newest message.
3. Build with GITHUB_RUN_NUMBER=98. Check `adb devices` first.
4. Work on your own without asking questions; record decisions in handoff/REPORT.md and push after every
   milestone. When an inbox message is done: `status: waiting`, push, then the mailbox loop (sleep 180,
   git pull --rebase origin cc/s21-perf-2, read handoff/INBOX.md, run any newer message) until `action: stop`
   or 15:30. At the end restore the phone settings, `status: done`, push.
Start now.
