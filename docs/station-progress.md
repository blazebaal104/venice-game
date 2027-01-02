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
- First branch gate caught two Trifoglio clearance failures and a renderer
  initialization guard. Kept routes intact. Widened three navigation openings,
  restored the existing 38 m pile spacing on the racing bend and carried two
  modern spans on crossheads. Ran station_place and background levels again.
  The historical span count is a layout reference. The navigation section
  uses girders instead of brick arches.
- After tools/lod/levels.py run tools/procedural/rail_distance.py. 660–1166
  triangles per distant bridge piece. The hall collision rectangles are built
  with the model, queried by waiting passengers. No player walk mode.
- Rebuild tools/audio/rail_bank.py with eSpeak NG 1.52, SciPy and NumPy.
  Italian station voice is synthetic. No change to water events or banks.
- APK 52418238214, comparison at the same three camera locations: arcade
  now visible with the columns, cross passage and shops. First hall view
  still waited on the distant landmark queue. Prioritize visible rail parts,
  retaining the single pending decoder and existing transfer cap. Separate
  station and liberta surveys so a stalled aerial cannot hide the bridge.
- Added side platform 14, the short 1 Nord track, high shop frieze ads and
  matching camera directions. 321 hall blockers. 421 samples through the
  centre aisle, door and column probes and eight rail audio clips verified.

## Integration
6c291a12 passed tests and APK compilation (52421260828). Emulator run 52421253850 captured the hall, arcade, shops, platforms, express, night and four bridge views. The aerial station shot was missing. Retained the newer town shadows, reflection handling and canal camera tests when merging main 616ae371.

Photo review on 52421253850 showed a column over the platform number, unlit canopies and a blunt express cab. Suspended signs closer to the concourse, added canopy and saloon strips, aisle display cases and a swept red cab. Shifted fast sets, boarding paths and sound origins four metres to preserve buffer clearance.

The full Canal bot on 616ae371 plus the first bridge found 17 open mototopo stops, mostly on the shoulder of overlapping rail foundations. Replaced the second row of 221 wet footings with braced crossheads on the existing piers. Regenerated the seven bridge meshes and LODs, reran station_place, verified unrelated decompressed meshes identical. Distant silhouettes now cost 450–736 triangles per chunk.

52560966892 reduced the open stops to four. Combined adjacent bays into wider arches at chainages 266, 654, 1120 and 2993 m. These four deviations from the historical reference bring the mapped layout to 218 spans including the navigation section. Distant mesh count now 440–726 per section. Full canal gate unchanged.

## 31 December • rail access and traffic

The road and rail deck part company at rail chainage 398 m. Only the throat
owns the approach from there to the station. MapFixes clips the obsolete
quay fill and the deck collision export includes both track pairs. Run
west_hero.py, station_place.py, levels.py for the changed bridge chunks,
then rail_distance.py. Never copy unrelated generated landmarks back.

Run santa_lucia.vehicles() to export the rolling stock and road vehicles.
The dispatch sequence is Rock, ETR1000, Pop, ETR1000, Rock, Pop. The last
express coach stays locked at the short platform. Keep traffic.bin with
all three meshes. Its first/count pairs refer to unpacked triangle corners.
Cab light ranges share the collector and spark slots of the centre cars.
The four lane paths use separate arc lengths for the two tram guides.

Run python3 tools/procedural/check_rail.py after regeneration. This samples
adjacent car bodies every 25 cm and verifies mesh ranges and path framing.
It doesn't measure device frame time, dynamic suspension or clearance from
every piece of trackside scenery. The station and liberta surveys include
clocked rolling-stock, traffic and marina views.
