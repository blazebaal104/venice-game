# 7. Rendering and speed

**The question:** what is worth drawing, and what will nobody miss?

A beautiful frame that arrives late looks worse than a plain one that arrives on time.

## The time you have

| Target | Time per frame |
|---|---|
| 120 fps | 8.3 ms |
| 90 fps | 11.1 ms |
| 60 fps | 16.7 ms |
| 30 fps | 33.3 ms |

Leave about 20 per cent free. Phones heat up and slow down.

## Where time goes on your S26

These were measured by the project at 120 Hz, build 406 (21 December). Whole frame: 5.72 ms.

| Part | Time |
|---|---|
| Far façades | 1.46 ms |
| Boats | 1.12 ms |
| Near façades | 0.96 ms |
| Landmarks and general city | 0.83 ms |
| Water | 0.52 ms |
| Shadows, effects, final image, sky and grass | 0.45 ms |
| Characters | 0.28 ms |
| Ground | 0.20 ms |
| Reflection | 0.19 ms |

**What this tells you:** walls are the biggest cost, not water. The water improvements in this guide are affordable on this phone. Extra work on façades is not cheap.

## Weak phones are another world

On a Galaxy A16, the project's notes count about **12 cycles per pixel** for the whole picture at 1080p and 60 fps. Full Realistica walls take about **165 cycles** by themselves.

So on those phones Realistica is out of reach. Semplice needs its own cheap versions, not reduced copies.

---

### 7.1 Measure first · KEEP
**Look:** numbers before opinions.
**Game now:** a very good test under Impostazioni → Archivio → Prova prestazioni. It turns off each part of the picture and works out what each one costs.
**Change:** use it for every entry marked medium or high.
**Rules for a fair test:** power saving off, battery above 30 per cent, not charging, phone cool, same place and hour, three runs.
**Avoid:** quoting speed from an emulator.
**Ask:** "Tell me exactly which test to run on my phone before and after this change, and which number to look at."

### 7.2 Set a budget per effect · GAP
**Look:** each new effect has a limit agreed in advance.
**Change:** suggested limits for the S26 at 120 fps:

| Effect | Limit |
|---|---|
| Any single effect in this guide | 0.3 ms |
| All new effects together | 1.0 ms |
| Anything in Semplice | half a cycle per pixel |

**Avoid:** "it's only a little". Ten small effects make one big problem.
**Ask:** "Your limit for this effect is 0.3 ms on the S26. If you go over it, make it simpler or put it in Ultra only."

### 7.3 Work done once · KEEP
**Look:** the same picture, for less.
**Game now:** the project does this well. Values that are the same over a whole wall are worked out at its corners, and shared settings are worked out by the processor.
**Change:** for every new effect, ask where the value changes:
- never: bake it when building the city
- once per frame: calculate it on the processor
- slowly across a surface: calculate it per corner
- quickly: only then per pixel

**Ask:** "For each new value, tell me whether it is baked, per frame, per corner or per pixel, and why."

### 7.4 Texture reads · TUNE
**Look:** no visible difference.
**Game now:** noise is read from a prepared texture and not calculated each time. That was a big saving.
**Change:** reuse a read you already have. The noise texture carries four different patterns, so one read can feed four effects.
**Avoid:** adding a separate noise read for every effect.
**Ask:** "List the texture reads this shader does today and after your change. Reuse existing ones where you can."

### 7.5 See-through layers · TUNE
**Look:** mist, spray, smoke and sunbeams that do not slow the game.
**Why it matters:** each layer redraws the same pixels. Ten layers of mist in front of the camera cost ten times.
**Game now:** mist and smoke fade out close to the lens.
**Change:** cap how much of the screen they may cover, about 1.5 full screens in total. Thin them out first when the frame is late.
**Check:** drive into your own spray and watch the frame time.
**Ask:** "Measure the worst case for see-through layers: bow spray filling the camera in rain. Cap it so the frame stays on time."

### 7.6 Detail by distance · TUNE
**Look:** you never notice the change.
**Game now:** full and light versions of walls, landmarks, boats and people. Walls blend across 15 m using a dot pattern.
**Change:** switch by size on screen, not only distance. A zoomed camera needs detail farther away.
**Check:** drive slowly towards one palace and film it. Look for a moment when something appears.
**Avoid:** longer distances for everything.
**Ask:** "Film a slow approach to three palaces. List each visible pop with its distance, and fix the worst one first."

### 7.7 Skip what is hidden · KEEP
**Look:** nothing missing at the edges when you turn fast.
**Game now:** objects off screen are skipped, near walls are drawn first, and an experimental step skips what walls hide.
**Change:** Venice suits this well, because narrow canals hide nearly everything. Finish and test the experimental step before adding new effects.
**Check:** spin the camera quickly in a side canal and under bridges.
**Avoid:** skipping things that still cast shadows or appear in the water.
**Ask:** "Check the state of the experimental occlusion step. Test it in side canals with fast turns, and report how much it saves and anything that goes missing."

### 7.8 Changing resolution · KEEP
**Look:** a slightly softer picture instead of a stutter.
**Game now:** resolution falls when frames are late and rises slowly again. In Realistica it stops at 75 per cent, or 65 in Prestazioni.
**Change:** none. If the picture is soft all the time, something costs too much.
**Check:** turn on "Mostra FPS" and watch the resolution during a drive.
**Avoid:** hiding a slow effect behind lower resolution.
**Ask:** "After this change, does the resolution drop more often on the same route? Compare before and after."

### 7.9 Stutters · TUNE
**Look:** no hiccups when a new part of the city loads.
**Game now:** loading is spread over frames, with a soft limit of 1.5 ms per frame.
**Change:** judge smoothness by the slowest 1 per cent of frames, not the average. A good goal is 1 per cent lows above two thirds of the average.
**Check:** cross the city at full speed.
**Avoid:** reporting only average fps.
**Ask:** "Report the average, the 1 per cent low and the longest frame for a full-speed run across the city."

### 7.10 Heat · KEEP
**Look:** the same speed after 15 minutes.
**Game now:** a system lowers the frame rate in steps before the phone overheats.
**Change:** test big changes for 15 minutes, not 30 seconds.
**Avoid:** judging on a cold phone.
**Ask:** "Give me a 15 minute test for this change and tell me what to compare between minute 1 and minute 15."

### 7.11 Semplice first aid · TUNE
**Look:** plain but alive.
**Change:** effects that cost almost nothing and suit it best:
- 1.2 sky openness, baked
- 1.6 lamp light, baked
- 2.5 corner shade, baked
- 5.2 haze by direction, per corner
- 6.9 step 2, blurred reflections in rain

**Avoid:** copying Realistica effects with a lower number.
**Ask:** "Make a Semplice version of this effect that uses only baked or per-corner values. Count the shader cost before and after with the project's Mali tool."

## Two complete prompts

**Find the waste**
> Do not change anything yet. Read docs/perf-findings.md and docs/realistica-performance.md, then list the five most promising ways to save time on the S26 and on the A16. For each: expected saving, risk, how to measure it, and what could look worse. I will choose.

**Add an effect safely**
> Do entry [number]. Limit: 0.3 ms on the S26. Use baked or per-corner values where possible. Keep the old version behind a switch so the phone test can compare on and off. If it goes over the limit, simplify it before you show me.
