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
