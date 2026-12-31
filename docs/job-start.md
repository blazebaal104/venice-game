# Starting a job, and every other place where the game has to load

**Rule: a black picture never lasts more than half a second.** If something is still missing the loading screen is there (`ui/LoadingView`, over everything), with what it is waiting for (`core/StartLoad`).

What was wrong (31 Dec 2026; friends waited some 20 s in the dark, went back and tapped again):
- the first job of the day waited for the list of the city's 494 berths, worked out by reading the ground of all 927 tiles on the navigator's thread, the slowest there is. It comes ready in the APK now (`core/BerthBake`, `jobs/berths.bin`, `baker/PackAssets`); `jobs/JobPoints` reads it in a millisecond.
- waits were counted in game time, which is cut at 0.05 s a frame: "4 seconds" were sixteen at 5 fps. `StartLoad` uses the clock.
- behind the black the whole city was still drawn, while the new one got 1.5 ms a frame, was looked over three times a second, and one monument at a time was read.
- a tap while a job was on its way was kept, and began it again when it had started.

How a start goes (`GameRenderer.jobShiftTick`, `arriving`):
1. The card in the middle of the Lavori page is the one you look at: its pontoon is read already (`GameState.jobPeek`, `peekTick`), and kept for 20 s after the page is shut.
2. Tapped: the boat **stays where it is** while the city round the pontoon is read (`TileStreamer.hold`, `rush`, `firstView`: in full within 200 m, something of all within 330). ANNULLA here only puts the picture back.
3. Then the job begins and the boat is moved, behind the screen; monuments near by are waited for at most 1.5 s; three pictures are drawn unseen; it opens. ANNULLA here ends the job and takes you back.
4. Nothing new for 12 s, or a minute in all: "Il caricamento si e fermato", RIPROVA, and a report ("start hangs"). Slower than 10 s: a report ("slow start"). The last 14 starts go out with the performance test (`StartLog`, field `starts`).

A new wait: `load.begin(...)` with its parts, `load.set(part, 0..1)`, `load.settled()`, `load.open()`. Any black nobody announces is caught by `GameRenderer.watchBlack` after 0.12 s.

Tests: "starts: ..." and "limits: what a job's first view has to read" in `baker/StartTests.kt`; `[jobs:avvii]` times every job in the emulator, near and far, with impatient taps, a cancel, a teleport and a station.
