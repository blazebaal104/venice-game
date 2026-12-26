# Life on land: people, shops, cafés and markets seen from the boat

The city is seen from the water, nobody gets off to walk about. Done so far: the Grand Canal, Rialto and San Marco (`ours()` in `tools/town/place.py` and `TownGround.ours` in `baker/TownMake`).

## How it is made
| Step | Tool | Result |
|---|---|---|
| The ground one can walk on, 25 cm, from the game's own triangles (quays, bridges with their steps, arcades) | `baker/TownDump`, `tools/town/ground.c` | floor, room, houses (not in the repo) |
| What of it a boat can see | `tools/town/seen.c` | nobody comes or goes in there |
| Shops, tables, stalls, posters, washing | `tools/town/art.py`, `place.py` | `assets/town/town.etc`, `things.bin` |
| Bodies, clothes, movements (Mixamo, converted) | `tools/town/clips.py`, `moves.py`, `crowd.py` | `people.bin`, `people.etc` |
| Everybody's ten minutes: ways, halts, tables, waiters, trolleys; no two in one place | `baker.TownMake DIR ASSETS` (about 10 minutes) | `plan.bin` |
| From the vaporetto stops to the streets | `baker.TownMake DIR ASSETS stops` | `stops.bin` |
| Sounds | `tools/audio/town_bank.py` | `town.bank` |

In the game: `core/TownPlan` (where somebody is at a moment, a pure function of the clock, so the same on every phone), `core/TownLife` (who is about by hour and weather, clothes, what they do), `core/TownStops` (waiting, getting off and on, following the real boats), `core/TownBirds`, `render/Town` and `TownShaders`, `audio/TownSound`.

## Checks
`baker/TownTests`: nobody in a house, over water or in the air; no two in one place; nobody comes or goes in sight; the feet stand still; busy at noon, quiet at dawn, tables empty in the rain; stops; pigeons; files whole. In the self-test: `[jobs:citta]` (Semplice) and `[jobs:cittar]` (Realistica).

## To take it to the rest of the city
1. Widen the area in `place.py: ours()` and `TownGround.ours`, and in `ground.c`/`seen.c` the box (now x -1500..640, y -520..1080). Cannaregio and the Zattere come next: long straight quays, few steps.
2. Run the steps above in order. Memory while playing does not grow with the city: squares of 64 m come and go with the boat, and only who is near is worked out. The files grow: about 1 MB for every 60 squares with shops, 0.5 MB for every thousand people of the plan.
3. The plan's coordinates have 16 bits at 1/24 m: 2.7 km from `X0`, `Y0`. For the islands make a second plan with its own origin, loaded by distance.
4. Give the busy places their number in `zones` (people per square metre at noon) and run the tests.
