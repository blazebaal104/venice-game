# Canals a boat could not get into

Audit of 2026-12-22: the city on a 0.5 m grid, flooded from the lagoon with the middle of a 2.8 m wide boat; first with the land only, then adding the bridges' blocks, the piers, the poles and the moored boats. What each step cuts off is that step's fault. The land was then compared with OpenStreetMap's water (standard map tiles, (c) OpenStreetMap contributors, ODbL).

| Cause | Before | After |
|---|---|---|
| Passages closed by something | 57 | 7 (inside marinas and behind pontoons) |
| Canals sealed by land | 10 | 2 (the Arsenale's dry docks, really closed) |

- Land: `MapFixes.canals`, one centre line with its widths per canal. The lines run in the middle of the gap between the houses.
- Bridges: `BridgeBlocks`, no abutments in canals narrower than 7.5 m, at least 4.4 m of way elsewhere.
- Moored boats: `Moorings.shutsPassage`. Boats moored in the audited area: 4196 before, about 4110 after.

Three LogicTests keep it so ("canals: ...", "canals cut open: ..." and "Accademia bridge: ...").

## The canal bot (29 Dec 2026)

`baker/CanalBot` looks at every canal of the centre and the islands with the game's own collisions. `./gradlew :baker:canalBot` (every pull request: everything but the driving, 90 s), with `-Pfull` it drives them too (5 min). It writes `build/canals/problems.txt`, `problems.json` and `map.png` (numbered as in the list; red open, green as it is in reality) and fails on whatever isn't explained in `tools/canals/known.txt`.

| Check | What it finds |
|---|---|
| sealed, shut | water a boat can't get into, and what shuts it: land, bridge, pier, pole, pontoon, moored boat. Three boats: 1.8, 2.6 and 2.9 m wide |
| stuck | where a boat driven along the middle stops, both ways |
| no-way | places the traffic's planner refuses |
| misses-bank, along, over-nothing, overlap, in-house, stretched | bridges that stand wrong |
| low | less than 1.2 m of air in the middle at high tide. The game's water stands still: bridges are checked for -0.35 and +0.45 m |
| house-in-water, quay-in-water, bare-bank | houses or quays in the canals, banks with no wall |

Found and mended: 12 canals of the Lido, Le Vignole and Sant'Erasmo that ran dry under their own bridge (`MapFixes.canals`), and the bridges (docs/bridges.md). The pictures: `[jobs:canalia]` to `m` (every bridge and a place every 55 m of canal, Semplice), `[jobs:canalir]` (Realistica, one in thirty), `[jobs:canaliriva]` (the bridges made after photographs, day, sunset, night); the places come from `tools/canals/views.py`.
