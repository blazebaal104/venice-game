# Life on land: people, shops, cafés and markets seen from the boat

The city is seen from the water, nobody gets off to walk about. Done so far: the Grand Canal, Rialto and San Marco (`ours()` in `tools/town/place.py` and `TownGround.ours` in `baker/TownMake`).

## How it is made
| Step | Tool | Result |
|---|---|---|
| The ground one can walk on, 25 cm, from the game's own triangles (quays, bridges with their steps, arcades) | `baker/TownDump`, `tools/town/ground.c` | floor, room, houses (not in the repo) |
| What of it a boat can see | `tools/town/seen.c` | nobody comes or goes in there |
| Pictures of the things (surfaces, goods from above, signs, street names, posters), in layers | `tools/town/kit/heaps.py`, `sheet.py` (surfaces: Poly Haven, CC0) | `assets/town/kit.etc`, first 37 layers |
| The things themselves: 76 models (fronts, awnings, chairs, tables, stalls, crates, lamps, news-stand, souvenir cart...), three levels each | `tools/town/kit/kit.py` | `kit.bin` |
| Fourteen rooms behind the panes, with who minds the shop, rendered from modelled goods in two sheets | `tools/town/kit/rooms.py`, `roomsheet.py` | `kit.etc` (layers 37 on), `goods.etc` |
| Where everything stands | `tools/town/place.py` (`art.py` holds the list of signs) | `things.bin`: 6700 things, 28 bytes each |
| Bodies, clothes, movements (Mixamo, converted) | `tools/town/clips.py`, `moves.py`, `crowd.py` | `people.bin`, `people.etc` |
| Everybody's ten minutes: ways, halts, tables, waiters, trolleys; no two in one place | `baker.TownMake DIR ASSETS` (about 10 minutes) | `plan.bin` |
| From the vaporetto stops to the streets | `baker.TownMake DIR ASSETS stops` | `stops.bin` |
| Sounds | `tools/audio/town_bank.py` | `town.bank` |

`tools/town/look_town.py` draws the quays with the game's own shaders and files on any computer, `look_crowd.py` the people, `kit/look.py` one model, `check_shaders.py` compiles the shaders.

In the game: `core/TownPlan` (where somebody is at a moment, a pure function of the clock, so the same on every phone), `core/TownLife` (who is about by hour and weather, clothes, what they do), `core/TownStops` (waiting, getting off and on, following the real boats), `core/TownBirds`, `render/Town` (people), `render/TownKit` (things: near by instances of the models in two levels, further off the third level gathered by squares on the worker thread) and `TownShaders`, `audio/TownSound`.

## The people
Sixteen bodies from the game's MetaHumans (`tools/town/folk.py`: 8 women, 8 men), dressed there in shirts, puffer jackets and coats that were modelled for them, three levels each and a small figure beyond 70 m. What they carry is `carry.py`; movements `moves.py`, from Mixamo (`docs/ANIMATION_CREDITS.md`).

The lamps, wells, benches, bins, fountains and small booths of the map are models of the kit too inside x -1492..632, y -512..1072: `TownKeeps` in `core/CityMesher` leaves them out of the city's mesh there, `place.py` puts them back.

## Checks
`baker/TownTests`: nobody in a house, over water or in the air; no two in one place; nobody comes or goes in sight; the feet stand still; busy at noon, quiet at dawn, tables empty in the rain; stops; pigeons; files whole. In the self-test: `[jobs:citta]` (Semplice) and `[jobs:cittar]` (Realistica).

## To take it to the rest of the city
1. Widen the area in `place.py: ours()` and `TownGround.ours`, and in `ground.c`/`seen.c` the box (now x -1500..640, y -520..1080). Cannaregio and the Zattere come next: long straight quays, few steps.
2. Run the steps above in order. Memory while playing does not grow with the city: squares of 64 m come and go with the boat, and only who is near is worked out. The files grow: about 1 MB for every 60 squares with shops, 0.5 MB for every thousand people of the plan.
3. The plan's coordinates have 16 bits at 1/24 m: 2.7 km from `X0`, `Y0`. For the islands make a second plan with its own origin, loaded by distance.
4. Give the busy places their number in `zones` (people per square metre at noon) and run the tests.
