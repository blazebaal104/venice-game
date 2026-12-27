# Santa Lucia station and its square

Rebuilt in December 2026 from the maintainer's own video: 4K, filmed from a vaporetto on 24 December 2026. The older model had windows, lions and a glass canopy that the real front does not have.

- **Source:** `tools/procedural/ferrovia.py`. It writes `ferrovia.mesh` and `ferrovia_lod.mesh` (the same script with `DET = False`). Change the script, never the meshes.
- **Scale:** the pairs of porphyry pillars stand 20 m apart. That gives 93 m to the corner on the map, and the four small windows on the right take the front to x = 101.
- **The wheel on the front is a plain winged wheel.** The railway company's letters are left out on purpose.
- **Colours are albedo in linear light.** A textured layer multiplies the colour by its own average, noted at the top of the script.
- **Do not use layer 25 (`TRACHYTE_DARK`) here.** The shader turns it into asphalt west of x = -1400, and the square reaches that line.
- **Lamps:** the front row stands on the map's own lamp points, so the light on the ground at night falls under them. The zone `z_ferrovia_steps` removes the map's plain lamps, bins and benches from the square.
- **Seen in the video but not modelled:** the Christmas tree in the hall, the advertising, the bronze details of the lamps. Hidden in the video, so estimated: the depth of the hall and the roof.

## After changing steps, ramp or terrace

People walk on this ground (`assets/town/plan.bin`). If a solid part moves, plan them again, or they walk through it:

1. `baker.TownDump ASSETS DIR`
2. `ground DIR` and `seen DIR` (`tools/town/*.c`)
3. `python3 tools/town/place.py DIR ASSETS`
4. `baker.TownMake DIR ASSETS`, then again with a third argument for the ways from the vaporetto stops

Then run `baker.LogicTestsKt ASSETS`. Without Gradle on the machine, `tools/blender/remote.sh` runs all of this on GitHub.
