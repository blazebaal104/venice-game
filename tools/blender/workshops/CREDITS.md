# Credits: the boat workshops ("officine")

## Textures (ws_atlas.jpg → assets/workshop/ws_atlas.etc, ws_atlas_lo.etc)

Every surface texture of the workshops comes from [Poly Haven](https://polyhaven.com), released under
[CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/) (public domain: free to use, change and ship, no
attribution required — credited here anyway). The 1K diffuse maps were downloaded from `dl.polyhaven.org`, resized to
480 px, wrapped with a 16 px border and packed 4 × 4 into one atlas (`build_atlas.py` in this folder;
`atlas_meta.json` keeps the list). The game uses each tile's variation (tile / its mean colour) over the light baked in
Blender, projected in world metres.

| Tile | Texture | Author(s) | Licence | Size of one repeat |
| --- | --- | --- | --- | --- |
| 0 | [concrete_floor_02](https://polyhaven.com/a/concrete_floor_02) | Rob Tuytel | CC0 1.0 | 2.0 m |
| 1 | [hangar_concrete_floor](https://polyhaven.com/a/hangar_concrete_floor) | Dimitrios Savva | CC0 1.0 | 2.0 m |
| 2 | [red_brick_03](https://polyhaven.com/a/red_brick_03) | Rob Tuytel | CC0 1.0 | 1.0 m |
| 3 | [red_plaster_weathered](https://polyhaven.com/a/red_plaster_weathered) | Amal Kumar | CC0 1.0 | 2.0 m |
| 4 | [corrugated_iron_02](https://polyhaven.com/a/corrugated_iron_02) | Jenelle van Heerden, Sergej Majboroda | CC0 1.0 | 2.7 m |
| 5 | [box_profile_metal_sheet](https://polyhaven.com/a/box_profile_metal_sheet) | Amal Kumar | CC0 1.0 | 2.0 m |
| 6 | [rusty_metal_02](https://polyhaven.com/a/rusty_metal_02) | Rob Tuytel | CC0 1.0 | 1.0 m |
| 7 | [metal_plate](https://polyhaven.com/a/metal_plate) | Rob Tuytel | CC0 1.0 | 0.5 m |
| 8 | [dark_wooden_planks](https://polyhaven.com/a/dark_wooden_planks) | Amal Kumar | CC0 1.0 | 2.0 m |
| 9 | [weathered_planks](https://polyhaven.com/a/weathered_planks) | Dario Barresi, Dimitrios Savva | CC0 1.0 | 2.0 m |
| 10 | [wood_planks_grey](https://polyhaven.com/a/wood_planks_grey) | Rob Tuytel | CC0 1.0 | 1.5 m |
| 11 | [concrete_wall_008](https://polyhaven.com/a/concrete_wall_008) | Dario Barresi, Charlotte Baglioni | CC0 1.0 | 2.71 m |
| 12 | [rubber_tiles](https://polyhaven.com/a/rubber_tiles) | Amal Kumar | CC0 1.0 | 2.0 m |
| 13 | [painted_metal_shutter](https://polyhaven.com/a/painted_metal_shutter) | Dario Barresi, Rico Cilliers, Charlotte Baglioni | CC0 1.0 | 2.0 m |
| 14 | [white_sandstone_blocks_02](https://polyhaven.com/a/white_sandstone_blocks_02) | Rob Tuytel | CC0 1.0 | 2.0 m |
| 15 | [garage_floor](https://polyhaven.com/a/garage_floor) | Jenelle van Heerden | CC0 1.0 | 1.89 m |

The artist's file (`src/GTACTV-Cantieri-v3.blend`) packs `concrete_floor_02` and `dark_wood`, also Poly Haven CC0
(Rob Tuytel / Poly Haven). Its packed MakeHuman character ("Ada": face, eyes, hair, teeth) is **not** used: the build
deletes the character with the 3D mock-up of the old menu.

## Models

The workshops' buildings, cranes and colours of COLOMBUOLA, OFFICINA MERCATO and DARSENA 27 are the artist's
(`src/GTACTV-Cantieri-v3.blend`). Everything added in `build.py`, `props.py`, `dress.py`, `newyards.py` and
`exterior.py` (the props, the two new yards, the exteriors) is modelled from scratch in those scripts. The outboards
and the boat on its stands are the game's own meshes (`tools/blender/boats/meshes/outboard115_hi.mesh`,
`app/src/main/assets/dealer/boats/*.mesh`).

## Names

The workshops (Colombuola, Officina Mercato, Darsena 27, Squero della Giudecca, Misericordia Corse) are fictional
businesses at real Venetian places. Engine makers' names (Yamaha, Mercury, Suzuki, Honda, Yanmar, Vetus, Volvo Penta)
and models are the real engines' as sold in Italy, with their published power and weight; no logos are reproduced.

## Exteriors (2026-12-21)
The workshop exteriors (exterior.py) use only the city's own texture layers (assets/tex, already in the game) and the
props of props.py modelled in code; the outboards on their stands are the game's own outboard mesh. Nothing new was
downloaded for them.
