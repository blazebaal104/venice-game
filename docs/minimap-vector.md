# Minimap: vector map + satellite evaluation (2026-12-17)

Problem: on the full-screen map/minimap the Ferrovia area was empty beige — no rail tracks,
platforms, station or roads — next to Google Maps' satellite view of the same place. Cause: the
map was two fixed-resolution pictures (`minimap.png` 3 m/px, `map_aerial.jpg` 1.5 m/px over the
historic centre only), baked before the west-Venice rebuild. Everything added in 3D since
(rail throat, roads, parking, aprons, People Mover, Libertà decks) was missing from the
pictures, and zooming in just blurred them.

## What shipped in this branch

**Bundled vector map (default, offline, free, infinite zoom).** The map is drawn live as vector
geometry at the current zoom (`ui/MapLayer` + `core/MapVector` + `core/OsmMap`):

- Game world geometry from `venice.map` after `WestOverlay.applyGround` — ground classes
  (paving/green/sand/marsh + west asphalt/concrete/ballast/parking), coastline, building
  footprints with height shadows, bridges, piers, trees. Same data as the 3D world, so the map
  matches the world 1:1 (player/route/vaporetti overlays align).
- Bundled OpenStreetMap extract of Venice (`core/OsmMapData`, baked by
  `tools/west/make_osm_map_extract.py` from Overpass): every road/calle, railway (incl. yard
  tracks), landuse/park/water areas, parking, piers and extra buildings, in world metres via the
  converter projection. West road/rail/tram/People-Mover segments are drawn from `WestData`
  with the 3D suppressions/markings instead, never twice.
- Linework: road casings + centre dashes, rail ballast + sleepers + twin steel rails, tram,
  People Mover guideway, hero building footprints (Santa Lucia station, Tronchetto garage).
  Only real OSM/world geometry is drawn - no invented parked cars, prop footprints or markings.
- Zoom: full-screen map now zooms to 8 dp/m (was 3); detail layers switch on with zoom
  (markings/sleepers/trees, then roof outlines). No image is ever scaled, so no blur at any zoom.
- OSM attribution lives in Settings > credits (full ODbL credit there), not drawn on the map;
  only the Esri satellite attribution is drawn, and only while satellite is on.
- The two map pictures are deleted (−2.7 MB APK); the OSM extract packs to well under that.

**Optional satellite underlay (off by default).** Settings → HUD, or the SATELLITE button on the
map: Esri World Imagery tiles fetched only for the visible area, in-memory cache only (no disk
cache, no prefetch/bulk download), identifying User-Agent, failure back-off. Offline or on any
error the vector map simply shows — no holes. Vector linework (tracks/roads/building outlines)
stays on top, crisp at any zoom; the imagery itself is raster and softens past its native zoom
(z19 ≈ 0.21 m/px in Venice). Attribution drawn whenever it is on:
"Powered by Esri — Source: Esri, Maxar, Earthstar Geographics, and the GIS User Community"
(minimap shows "Powered by Esri").

## Licence evaluation (evidence, Dec 2026)

### Google Maps — not used
- Maps SDK for Android map loads are free/unlimited, but a Google Cloud project with **billing
  enabled and an API key** is required; the key ships in the APK (restrict by package+SHA-1, but
  it is still a billed credential to guard). Map Tiles API (custom renderer, what a game minimap
  would need) is metered: 100k free 2D tiles/month, then $0.60/1k.
- **Caching/offline is prohibited**: "Cache or store Google Maps Content only as expressly
  permitted… don't pre-fetch, index, store, or redistribute… bulk download map tiles"
  (Maps SDK / Map Tiles API policies, §3.2.3). So no bundled/offline Google imagery, ever, and
  the rotating minimap would need the SDK view, not our canvas.
- Google logo + attribution must be displayed unaltered. Verdict: wrong tool for an offline,
  own-renderer game map; cost risk sits on Bhoom's card.

### OpenStreetMap — used (bundled extract)
- Data is ODbL: free for any use incl. commercial, with attribution ("© OpenStreetMap
  contributors") and share-alike for derivative databases (already credited; `venice.map` is
  stated ODbL in credits). Bundling an extract in the APK is exactly the intended use.
- The **OSMF tile servers** are different: tile usage policy forbids bulk download/offline use
  and heavy app use of `tile.openstreetmap.org` — so no OSM raster tiles in the game. We render
  the data ourselves instead. (OpenFreeMap would be the hosted-vector alternative; bundling is
  better here: offline, no dependency, Venice is small.)

### Esri World Imagery — optional underlay only, with a caveat
- Classic `server.arcgisonline.com` World_Imagery endpoint is keyless and widely used with
  attribution, and Esri grants OSM editors tracing rights — but that grant is for OSM editing,
  not apps. Current ArcGIS Location Platform terms require an **account/API key** for basemap
  services (2M free basemap tiles/month, then $0.15/1k) and require "Powered by Esri" + data
  attribution. The older free-use summary also required a free developer account, non-revenue
  app, <1M tiles/month and full attribution.
- So: satellite is **off by default**, attribution is always drawn when on, tiles are never
  cached to disk or bulk-fetched, and the vector map is the product. **Before any public/
  commercial release, either create the free ArcGIS Location Platform account and use a keyed
  basemap service, or remove the satellite toggle.** The game loses nothing if it goes.

### Recommendation
Ship the bundled OSM vector map as the map (done). Keep satellite as an opt-in extra only if
Bhoom registers the free ArcGIS account; otherwise drop the toggle before release. No Google.

## Map clarity pass (2026-12-17, after Bhoom's video)

Defects: south Venice (San Marco/Dorsoduro/Giudecca/Castello) dark teal with outline-only
buildings while the north was red-filled; district labels overlapping at every zoom; 69 yellow
vaporetto chips illegible zoomed out; invented parked-car rectangles on Tronchetto; on-map
"© OpenStreetMap contributors".

Root cause of the south/north split was tile starvation, not data: `MapLayer.prefetch`
requested **nothing** when the view spanned over 400 tiles (any whole-Venice zoom), and the
tile-path LRU held only 160 tiles (whole Venice is ~200 data tiles at 256 m), so southern
tiles were evicted/never loaded and only the global OSM linework drew over water. Fix:
centre-out prefetch with no starvation cap, 640-tile cache, buildings fill at every
recognisable zoom, deterministic OSM area paint order (was HashMap order).

Restyle to a light road-map scheme (own colours): pale land, blue-teal water, uniform warm
building fill + subtle outline city-wide, white roads with grey casings, green parks, distinct
rail. Labels/markers decluttered by zoom via pure `core/MapDeclutter` (district names mid-zoom
only with fades, landmarks/water/stops take over close in, greedy collision-free placement;
vaporetti cluster into count badges zoomed out, dots mid zoom, numbered chips close in).
Static layer now renders to an offscreen bitmap (view + pan margin): gestures transform the
bitmap, settle re-renders vector-crisp; OSM/west linework paths are precomputed grouped by
kind/width instead of stroking every segment per frame.

## Verification
`tools/west/MinimapPreview.kt` renders the exact core geometry/palette/order the phone draws to
PNGs at several zooms (Ferrovia overview/throat/station/max-zoom, Tronchetto, Piazzale Roma,
Libertà causeway, calli, minimap size). Renders: `your_files/west-venice/ferrovia-c/`.
On-phone check still needed: minimap rotation perf with tile cache, satellite fetch on mobile
data, toggle/attribution layout.
