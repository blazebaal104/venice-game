# The Rialto market, hand-built (Stage 3)

**Script:** `tools/blender/rialto/market.py`, run as `python3 market.py OUTDIR`.

**Output:** `assets/landmarks/rialto_*.mesh` and `*_lod.mesh`, placed by `assets/landmarks/landmarks.txt`.
- Materials are the city's own texture layers (`assets/tex`, sampled triplanar in world space) plus flat colours.
- No imagery is embedded and no outside models are used.
- Coplanar faces are removed with `tools/blender/zfight.py`.

## Pieces

| Piece | What it is | Triangles (full / LOD) |
|---|---|---|
| `libreria_molo` | The water end of Sansovino's Libreria on the Molo, which the Piazza's model leaves blank | 12,618 / 329 |
| `rialto_pescheria` | The Pescheria (1907, Cesare Laurenti with Domenico Rupolo), with the fish job's selling dock in front | 12,190 / 1,052 |
| `rialto_erbaria` | A marker: the stalls are the town's kit now | 60 / 12 |
| `rialto_rivavin` | Riva del Vin's poles; tables and parasols are the town's kit | 472 / 12 |
| `rialto_rivaferro` | Riva del Ferro | 2,220 / 34 |

**Pescheria.** A neo-Gothic loggia on the Canal Grande:
- Pointed arches: brick walls, a moulded ring of Istrian stone round each arch, round columns with leafed capitals. The name is cut in the string course.
- A brick upper storey with paired Gothic windows and a cornice of little hanging arches.
- A hipped roof in coppi and stone pinnacles.
- Under the loggia: marble counters, ice, fish, crates and the red canvas of the arches (some half up, some gathered, some tied aside) are models of the town's kit (`tools/town/place.py`).
- In front: a timber selling dock on piles, with bollards, fenders, steps and mooring poles. This is where the fisherman sells (`fishing.txt`, the rialto market).
- Sources:
  - Ca' Pesaro / MUVE, "Cesare Laurenti. The Rialto Fish Market" — https://capesaro.visitmuve.it/?p=1336
  - Insula, "La Pescheria a Rialto" — https://www.insula.it/images/pdf/resource/quadernipdf/Q07-04.pdf
  - Images of Venice — https://imagesofvenice.com/?p=9980 (a neo-Gothic porticoed building with ogival arches and an upper loggia, 1907)

**Erbaria.** The fruit-and-vegetable stalls on the quay north of the Rialto bridge, with striped awnings, produce crates, handcarts and lamps.
- The stalls leave room for the small building that the map has in the middle of the quay.

**Riva del Vin.** Café tables and umbrellas, planters, lamps, and red-and-white gondola poles on the San Polo bank south of the bridge.

**Riva del Ferro.** The gondola station on the San Marco bank: blue-and-white paline with gilded tops, the gondolieri's kiosk, benches and lamps.

## Placement

Each piece's origin sits on the canal edge, read from the map's land mask. Local x runs along the edge and +y goes inland. The check is in `/home/claude/probe/C.kt`, run during development:
- Every piece is entirely on land behind the edge and over water in front of it.
- No piece overlaps a building footprint.

There are **no exclusion zones**: nothing of the city's is removed, so the phone's tile cache stays valid.

## Not done

**Fabbriche Nuove.** Sansovino's arcaded building is already in the city as a procedural building. Replacing it would mean an exclusion zone, which invalidates every phone's tile cache. Left for a mesher-version change.

**Laurenti's bronze Pescatore.** The statue on the canal corner is not modelled yet.

## Performance

- Landmarks stream in by distance (`GameRenderer.streamLandmarks`). The LOD meshes are used far away and nothing is drawn beyond the landmark range.
- At full detail the four pieces total about 19,000 triangles, which is less than one of the city's tiles.
