# city (life on the quays) - done 29 Dec 2026, #199 on main
**I hold:** nothing. Free for others: tools/town/*, assets/town/*, render/Town*, core/Town*.
**What changed for you:** houses' walls are old plaster and brick (Shaders FACADE_FS / WALL_*); long plain fronts take several colours (`CityMesher.row`); all trees come from `core/Trees`; people.bin's levels are whole (the race public reads the near one as before); boats' passengers are played by the town's people except in rowing boats. If piazza, ducale or fuel_lido is rebuilt, run `tools/procedural/arcades_inside.py` again. If quays or bridges change, replan the area (docs/city_life.md), or the town tests fail.
**Weak still:** docs/city-progress.md.
