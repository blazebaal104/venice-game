# Content and polish pass: plan

The pass is very large, so it ships in stages. Each stage is merged into `main` and released through Build APK before
the next one starts. The render pipeline, shaders, resolution, frame pacing and the benchmark/telemetry belong to the
performance agent: they are touched only where unavoidable, and minimally.

## Order of work

| Stage | What | Shared pieces it builds |
|---|---|---|
| 0 | This plan | – |
| 1 | NPCs walking on air (taxi passengers on pontoons, piers and gangways); heads through the taxi cabin roof; realistic mooring | `core/Ground` (walkable height: quay, ACTV pontoon deck, gangway ramp, piers); `core/Mooring` (approach check: angle, speed, side, berth length; sloppy bump; push-off), used by the taxi and every later job |
| 2 | Job framework, then the jobs one by one, each released when it works: fisherman first (the most detailed), then traghetto, cargo, ambulance, police | `jobs/JobDefs` (every job's upgrade tracks, pay and costs in `assets/jobs/jobs.txt`); the Jobs page listing all jobs with level, stats and START; one wallet (`Jobs.cents`); the same fuel, damage, mooring, HUD, sounds and markers |
| 3 | The Rialto market and fish-selling dock as a hand-built landmark (LOD0–2 plus far mesh) | the landmark pipeline already used by the workshops and the fuel stations (Blender, `landmarks/*.mesh` + `_lod`, distance streaming, zfight fixer) |
| 4 | Damage zones, visible wear, fair wreck, tow and insurance | existing `Damage`/`Wreck`/workshop repair, generalised per job |
| 5 | Sound: per-class engines, water, ambience by district and hour, sirens, radio, reel; mixer sliders | `audio/Audio` (the synthesised and banked clips, the event queue) |
| 6 | First-time guided start and contextual hints | the HUD's `Events` |
| 7 | Traffic and people: right of way, patrols, fishermen, deliveries; people on bridges and fondamente | `NpcBoats`, `Characters` with LOD |
| 8 | Profile, records, achievements; tests | the save (`SharedPreferences "venice"`), `baker/LogicTests` |
| 9 | LOD pass and documentation | `tools/blender/zfight.py` style exporters, the landmark `_lod` meshes |

## Rules kept throughout

- **One wallet:** `Jobs.cents`. Everything is saved in the same `"venice"` preferences, and old saves load with
  defaults.
- **Numbers in config:** every price and pay lives in a config file in `assets/` (fuel is already in
  `assets/fuel/fuel.txt`; the jobs go in `assets/jobs/jobs.txt`), with a balance table in `docs/balance.md`.
- **Locations:** real places come from web sources, listed next to their data, like the fuel stations'
  `tools/blender/fuel/SOURCES.md`.
- **Tests:** every new piece of logic gets tests in `baker/LogicTests`, and the suite must stay green.

## Risks

- **Scope.** Ten stages, five jobs, a landmark rebuild and an audio pass are more than one night. The stages are
  ordered by impact, and every release leaves the game whole. Anything still open at the end is listed honestly in
  the final report.
- **Performance:**
  - New people and props reuse the existing LOD tiers and the shared character models.
  - Landmarks stream by distance.
  - Instrument panels repaint at about 12 Hz.
  - Fish models load only on the catch card.
- **Concurrency:** the performance agent edits `GameRenderer` too. Changes there stay small, in their own functions,
  and every PR is rebased on `main` and retested before merging.
- **No device:** nothing can be checked on a phone from here. Every report lists what to check.
