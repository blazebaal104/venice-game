# Life on land: people, shops, cafés and markets seen from the boat

The city is seen from the water, nobody gets off to walk about. Done: the whole centre (Grand Canal, Rialto, San Marco, Cannaregio, the Zattere, the Fondamente Nove), the Giudecca, Murano and the Lido, each an area of `core/TownAreas.kt` with its own plan. Burano is not on the game's map.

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
| Everybody's ten minutes: ways, halts, tables, waiters, trolleys; no two in one place | `baker.TownMake DIR ASSETS` with `-Darea=NAME` (the centre 35 minutes, 3.5 GB) | `plan_NAME.bin` |
| Those who just stand there, on quays nobody can reach unseen | `baker.TownMake DIR ASSETS stand` (a minute) | the same file |
| Customers at the market | `baker.TownBuy DIR ASSETS 0.55` (seconds) | the same file |
| More life where the city's heart is: buyers, people at the windows, passers-by, groups | `baker.TownMake DIR ASSETS more 1.35` (20 minutes) | the same file |
| From the vaporetto stops to the streets | `baker.TownMake DIR ASSETS stops` | `stops_NAME.bin` |
| Sounds | `tools/audio/town_bank.py` | `town.bank` |

`tools/town/look_town.py` draws the quays with the game's own shaders and files on any computer, `look_crowd.py` the people, `kit/look.py` one model, `check_shaders.py` compiles the shaders.

In the game: `core/TownPlan` (where somebody is at a moment, a pure function of the clock, so the same on every phone), `core/TownLife` (who is about by hour and weather, clothes, what they do), `core/TownStops` (waiting, getting off and on, following the real boats), `core/TownBirds`, `render/Town` (people), `render/TownKit` (things: near by instances of the models in two levels, further off the third level gathered by squares on the worker thread) and `TownShaders`, `audio/TownSound`.

## The people
Sixteen bodies from the game's MetaHumans (`tools/town/folk.py`: 8 women, 8 men), dressed there in shirts, puffer jackets and coats that were modelled for them, three levels each and a small figure beyond 70 m. What they carry is `carry.py`; movements `moves.py`, from Mixamo (`docs/ANIMATION_CREDITS.md`).

The lamps, wells, benches, bins, fountains and small booths of the map are models of the kit too inside x -1492..632, y -512..1072: `TownKeeps` in `core/CityMesher` leaves them out of the city's mesh there, `place.py` puts them back.

## Checks
`baker/TownTests`: nobody in a house, over water or in the air; no two in one place; nobody comes or goes in sight; the feet stand still; busy at noon, quiet at dawn, tables empty in the rain; stops; pigeons; files whole. In the self-test: `[jobs:citta]` (Semplice) and `[jobs:cittar]` (Realistica).

## An area more

1. A line in `core/TownAreas.kt` (corner, size) and what is ours in it.
2. `ground.c` and `seen.c` compiled with the area's corner and size, `baker.TownDump`, `ground`, `seen`, `place.py DIR ASSETS NAME` (it merges the areas' parts into `things.bin` through `merge.py`), then the three steps of the plan and `stops`.
3. `baker.LogicTestsKt ASSETS "town"` tests every area there is a plan for.

## Looking without a phone

`baker.WallDump ASSETS DIR x0 y0 x1 y1`, then `look_town.py DIR ASSETS OUT.jpg "x y z tx ty tz fov walls"` draws houses, paving, the Rialto market and the town's models with the game's own shaders on the CPU (`fast`: the light walls of Semplice and of the distance; `night`). `baker.WhoDump` counts who is where.

## Trees, bare walls

`core/Trees` grows every tree of the city as in December (bare planes and limes, umbrella pines, holm oaks, laurels), 250-570 triangles, half the leaves in groves (`thick`). `tools/procedural/arcades_inside.py` gives the Libreria's and the Prigioni's arcades and the Lido's fuel station the doors, windows and ribs their models lacked; run it again if one of those three is ever rebuilt.
