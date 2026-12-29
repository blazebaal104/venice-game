# Santa Lucia / Libertà • 29 December
- Base 0611852c. Published claim on agents-board. Front and water audio excluded.
- Ground floor plan https://www.gsretail.it/wp-content/uploads/2020/02/Mappa_VESL.pdf
  Two retail islands between the front arcade and cross passage. Ticketing west,
  WCs at the east side. Shopfronts, coffered ceiling and suspended wayfinding
  checked against Google Street View (July 2016). Use fictional shop names.
- https://www.rfi.it/en/stations/venezia-s-lucia.html lists 23 passenger tracks
  (1, 1 Nord, 2–21, 23). Do not count every rail in the satellite image as a platform.
- Satellite at 45.442,12.319, zoom 17: eight exposed western tracks, pale
  service wing, covered group. Existing front frame 51.3°, 20 m bay spacing,
  floor +3.34 m, rear wall y=44.7. Existing platform slab +2.92 m.
  These are model measurements. Shop depths and heights are estimates.
- Initial emulator camera survey via [jobs:station]. No phone measurements yet.
- Street View: warm display recesses, glass transoms, metal framing. Wikimedia
  https://commons.wikimedia.org/wiki/File:Stazione_di_Venezia_Santa_Lucia_1.jpg
  shows the ribbed bronze columns and coffers. No reference imagery shipped.
- Rebuilt west chunks, ran station_place.py, verified decompressed Tronchetto,
  P.le Roma and cruise geometry against base. Regenerated levels.py in headless Blender.
  Compared both regenerated ferrovia meshes outside the rear y=44.75 wall:
  every float of every other triangle matches 0611852c.
- Four railway tracks on the lagoon, two on the active approach. 222 historical
  arch bays distributed over the game trace, not individual surveyed piers.
  The six active paths share the generator's geometry. Timings are illustrative.
- Baseline emulator 52417027548 produced three images. ADB disconnected on
  station-yard. Moved the aerial last. First PR APK built successfully.
- Rebuilt the fan with continuous offset normals, ran station_place again and
  regenerated the LODs. Added wind weights, platform signs, trolleys, Advent
  tree, departure clock, and doors which open only towards the platform.
