# The bridges

490 canal bridges in 260 shapes, from the real ones (29 Dec 2026). Before: 12 generic models stretched to fit, and a sectioned wooden one where they were too short.

## Where a bridge's shape comes from
| What | Source |
|---|---|
| Where it stands, its angle, both ends, its width | OpenStreetMap: the outline (`man_made=bridge`) and the ways over it, with their stairs |
| Span, width, height, material | Wikidata, for 349 of them (265 with a width, 269 with a height) |
| The banks | the game's own land mask: the arch springs from them, the ends run along them (skew) |
| The look of the ones listed below | photographs on Wikimedia Commons, for looking at only: no picture is in the game or in this repository |
| Everything else (railing, facing) | chosen by a number of its own from what is usual for that span, width and material. **Not checked against the real one** |

Made after photographs: Ponte del Vin, de la Pietà, del Sepolcro, de la Ca' di Dio, San Biasio de le Catene, de la Veneta Marina (Riva degli Schiavoni); dei Lavraneri, Longo (Giudecca), Papadopoli, dei Tre Ponti (pier and four arms), de Quintavale, San Pietro, Longo (Murano). Ponte Donà (line 815): from its measures only, no photograph found. The Ponte della Paglia is part of the Doge's Palace model (`tools/blender/build_ducale.py`).

## How they are made
`tools/bridges/run.sh WORK` (WORK holds `osm/*.osm`, `wd.csv` from Wikidata, `dump/` from `baker.CanalDumpKt`, and `bridges_old.txt`, the list to start from):
1. `survey.py`: every line of the list against OpenStreetMap, Wikidata and the land.
2. `cards.py`: the bridges told by hand (`EXACT` by line, `NEW` ones, `GONE` ones with the reason).
3. `place.py`: a card for each of the others, shapes shared where they are the same within a hand's breadth (never stretched more than 9 %), the list written.
4. `kit.py`: the shapes: stone and brick arches, iron and steel arches, girders, wooden bridges, trusses, with their steps, landings, parapets, railings and coping.

`sheet.py` paints the one picture they all use (Blender, no photographs); `tools/textures/etc2.py bridge_k_atlas.jpg bridge_k_atlas.etc --soft` packs it (soft: the brick courses of the smaller levels melt together instead of beating with the screen). `look.py` renders cards to look at.

Never put back a bridge made of sections: `tools/place_bridges.py` writes `bridge_todo` for a long footbridge, one line for the whole of it, and the tests refuse a name without a model.

## The list (`assets/bridges/bridges.txt`)
`mesh x y rotDeg sx sy sz [lift] [skew]`. **Line numbers never change**: the map editor knows a bridge by its line. A bridge that goes becomes a comment, a new one is added at the end. `skew`: metres along the bridge for each metre across it.

## Distances
Near, from 60, 160 and 420 m (`bridge_k_NNN.mesh`, `_lod`, `_lod2`, `_lod3`; in Semplice at seven tenths of that, on small phones at half): 2,216, 1,063, 294 and 62 triangles on average. Only the two farthest are always in memory; the others come and go with the boat (`GameRenderer.streamKit`, the nearest first), each shape once however many bridges have it. `_hull` is what boats run into (`core/BridgeBlocks`).

## Not as in reality
- The ground is 1.1 m above the water everywhere, so both quays of a bridge are always level.
- Real bridges left out because the game has no water there: lines 245 (built again as Ponte del Prestin), 375, 445, 449, 826, 827, 848, 874.
- Zattere, mouth of the Rio de San Basegio: the quay north of it isn't in the map, so its bridge isn't either.
