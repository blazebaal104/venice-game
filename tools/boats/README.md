# The boats of the traffic and of the moorings

Everything is made by code, with real thickness, real windows and a baked shade. No downloaded models.

| File | What |
|---|---|
| `kit.py` | shapes (bevelled boxes, cushions, pipes, cloth, walls with openings), hulls from a few lines, cabins and roofs, export, shade |
| `fit.py` | cleats, rails, seats, consoles, wheels, outboards, propellers, canvas, sails, cargo, signs |
| `fleet.py` | the boats, one function each. `@boat('name')` |
| `parts.py` | outboards 2.5 to 200 hp, their propellers, fenders, lines, name boards |
| `signs.py` | the sheet of signs: power of the motors, plates, 23 names, words on the hulls (`cells.txt`). Then `python3 tools/textures/etc2.py decals.png decals.etc` |
| `catalog.py` | writes `boats/catalog.txt`: motors, colours, plates, names, fenders and lines at the right places. Numbers never change |
| `make.py` | builds the meshes and `boats/layout.txt` (where people sit, the wheel, the lever, the propeller: the numbers the seats were built with) |
| `check.py` | faces seen from behind, seats, floors, head room, every place |
| `sheet.py` | contact sheet without a GPU: front, side, top, three quarters, inside, low detail; back faces are magenta |

Needs numpy, pillow, mapbox_earcut and gcc.

**Meshes of a model:** `hull_X` (near), `hull_X_lod`, `hull_X_far`, `deck_X` (lid that keeps the water out), `cover_X`, `glass_X` (see-through, drawn after the water), and what moves, in the hull's frame: `wheel_X`, `lever_X`, `tiller_X`, `rudder_X`, `prop_X`, `flag_X`. Motors `ob_<hp>_<colour>` turn about their origin, the clamp; `prop_ob_<hp>` goes with them.

**Shade:** a vertex with u = -7 carries its shade in v (Shaders.GENERIC_FS and GENERIC_LOW_FS). Six colours are paints set per boat: A topsides, B stripe, C inside, D bottom, E canvas, F cushions.

**Sizes from the real ones:** sandolo 6.9 x 1.3 m, mascareta 7 x 1.2, puparin 8.4 x 1.4, caorlina 9.8 x 2.0, gondola 10.85 x 1.42, gondolino 10.5 x 1.1, batela 7.4 x 1.6, topa 7.6 x 2.35, topo 9.2 x 2.6, sanpierota 7.2 x 1.9, bragozzo 8.6 x 2.9, peata 15 x 4.5, cofano 5.5 x 1.85. The lagoon types above were compared by eye with photographs found on the web; the cofano was rebuilt after that. The other models (cabin boats, yachts, ribs, barges) are drawn from general knowledge of their class, not from one photographed boat. No photograph is used in the game.
