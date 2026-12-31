# Police fleet · interior refits

These are offline variants of the ten existing traffic boats. All dimensions use the game catalogue. Nothing here registers a boat, replaces a traffic asset or changes the player pilotina.

![Ten original hulls with the fittings installed](Fleet.jpg)

[Passenger views](Cabins.jpg) · [Squalo looking aft](polizia_squalo/aft.jpg) · [Night lighting study](Night.jpg)

## Geometry audit

Each link opens the exterior and seated views rendered from the exported meshes in Blender. Kept counts compare 144-byte triangle records from the original hull with the detailed body, including coordinates, normals, UVs and paint. Parts split out for glass or motion do not count as kept. Sizes below are triangles / compressed bytes, counting repeated instances and excluding the shared console atlas.

| Traffic model | Kept / source | Near | Mid | Far | Seats |
|---|---:|---:|---:|---:|---:|
| [polizia_locale](polizia_locale/views.jpg) | 8268 / 8797 | 100,776 / 1,608,301 | 8,797 / 140,935 | 887 / 19,028 | 2 |
| [polizia](polizia/views.jpg) | 9231 / 9817 | 106,607 / 1,688,175 | 9,817 / 156,071 | 661 / 13,042 | 2 |
| [carabinieri](carabinieri/views.jpg) | 8466 / 9021 | 107,773 / 1,712,796 | 9,021 / 142,928 | 833 / 17,838 | 4 |
| [polizia_squalo](polizia_squalo/views.jpg) | 11537 / 12291 | 121,117 / 1,877,370 | 12,291 / 182,718 | 735 / 13,886 | 4 |
| [guardia_finanza](guardia_finanza/views.jpg) | 12013 / 12733 | 104,571 / 1,656,653 | 12,733 / 187,775 | 1,095 / 23,281 | 2 |
| [guardia_pattugliatore](guardia_pattugliatore/views.jpg) | 19639 / 20179 | 128,587 / 1,982,703 | 20,179 / 296,178 | 1,065 / 22,794 | 4 |
| [guardia_costiera](guardia_costiera/views.jpg) | 9683 / 9683 | 32,958 / 457,751 | 9,683 / 116,613 | 1,169 / 16,590 | 2 |
| [polizia_rib](polizia_rib/views.jpg) | 6965 / 7121 | 26,900 / 414,163 | 7,121 / 96,981 | 505 / 6,577 | 6 |
| [polizia_tender](polizia_tender/views.jpg) | 4420 / 4420 | 13,476 / 202,330 | 4,420 / 69,549 | 375 / 5,352 | 2 |
| [polizia_moto](polizia_moto/views.jpg) | 2713 / 2781 | 3,695 / 63,446 | 2,781 / 47,510 | 273 / 4,278 | 2 |

## Assembly

- Source revision is b270af0181754423520f23f3a99bce8da0da5115. Each mid.mesh equals the corresponding hull in app/src/main/assets/boats/parts byte for byte. Each far.mesh equals its original _lod mesh. Use the catalogue accessories appropriate to each distance. The Coast Guard uses separate glass even at full exterior detail.
- At boarding distance replace the exterior proxy with body.mesh, interior.mesh and glass.mesh where present, then instance the pieces in notes.json. The hull skins come from the original meshes. The six closed cabins have cutouts under the original window contours, a cleared sole where required and aft access. Existing external helms remain. The RIB wheel and jet ski steering are separated from the originals.
- Coordinates are metres, X forward, Y port, Z up. Transform a local point by the row-major matrix times a column vector, then add xyz. Use inverse transpose for normals. A leading dot selects a file beside notes.json and @ selects the existing game parts folder. Bare names select shared/. Add .mesh to these keys. Do not instance the catalogue controls or outboards twice. Use original catalogue paint slots on hulls.
- Mesh streams are zlib-compressed big-endian int32 vertex count followed by float32 XYZ, normal XYZ, UV, material code and linear RGB per vertex. Use two-sided thin panels, a transparent pass for glass and doorlight, and shared/console.jpg for code 200 on the interior mesh only. Its top half contains the chart and radar, its lower half holds papers and sole texture. The chart uses the project's own offline map tiles. Keep the existing game materials for the borrowed hulls.
- Helm and passenger eyes sit 786 mm above the seat references. The notes include upward clearance and nearest vertex distance per eye. These are geometry probes. They cannot establish avatar fit in every pose. Stand points are alternative poses. Door width and height are nominal openings. Check the collision capsule at the sill and use a crouch transition in low spaces. Handling and crew values are proposals.
- The rack uses the previous shared assembly with the three low-detail display guns. Swap in the inventory version when equipped. The wheel, lever, laser and door units are reused. The pilotina supplied the suspension, switchgear, shelf, radio console and navigator geometry. The cluster, service panels, safety gear and smaller fittings supplement these parts.
- Group door and doorlight together. Motion markers describe rigging intent. Use the original rig for catalogue parts. The separate wipers, pointers, levers and lids are at rest. The Coast Guard's original companionway and some original exterior equipment remain integral. Cords, straps and light effects need runtime animation. The night image uses Blender lights.
- Keep the near kit resident only aboard or when the cabin can be seen. Use a visibility test before decoding the interior and a dithered transition to the opaque source model before unloading it. Test distances and hysteresis on phones. Near triangle totals are high and these views do not measure runtime performance.
- Photographs informed equipment and layout. Some show related classes outside Venice. They were not used as textures. The real interiors are not surveyed replicas. Weathering, surface reflections and fabric detail remain approximate. Blender adds surface bump, indirect light and water for the previews.

## Views

### polizia_locale

Short harbour launch. Compact two-seat bridge with speed readout, ticket pad and a shallow step. [Layout and measurements](polizia_locale/notes.json) · [Photographic reference](https://commons.wikimedia.org/wiki/File%3APolice_in_Venice.jpg)

![Exterior, helm and passenger](polizia_locale/views.jpg)

### polizia

Squadra nautica launch. Radio channel panel, clipped optics, port medical station. The original aft deck and its seating remain. [Layout and measurements](polizia/notes.json) · [Photographic reference](https://commons.wikimedia.org/wiki/File%3APolice_boat_venice_moving.JPG)

![Exterior, helm and passenger](polizia/views.jpg)

### carabinieri

Long low wheelhouse. Centre entry, duty board, locker bench, log and emergency channel panel. Duck at the aft end. [Layout and measurements](carabinieri/notes.json) · [Photographic reference](https://www.forumdephotos.com/topic/78921-giro-in-italia-s%C3%A9rie-venezia-2006-les-services-locaux-en-bateau/)

![Exterior, helm and passenger](carabinieri/views.jpg)

### polizia_squalo

Lower enclosed helm with twin levers, Squalo controls, worktops, binoculars and crew locker. The original upper steering position remains outdoors. [Layout and measurements](polizia_squalo/notes.json) · [Photographic reference](https://www.ivg.it/2012/06/da-savona-alla-sardegna-in-doppiavela-solidale/)

![Exterior, helm and passenger](polizia_squalo/views.jpg)

### guardia_finanza

Raised customs patrol cockpit. Inspection panel, logbook and stepped port entry. Lower forward saloon is scenery. [Layout and measurements](guardia_finanza/notes.json) · [Photographic reference](https://www.pressmare.it/en/shipyards/effebi/2020-09-24/delivers-first-hybrid-patrol-boat-guardia-finanza-28189)

![Exterior, helm and passenger](guardia_finanza/views.jpg)

### guardia_pattugliatore

Upper bridge with AIS panel, secondary plotter, twin controls, aft bench and port first aid station. Lower decks remain closed. [Layout and measurements](guardia_pattugliatore/notes.json) · [Photographic reference](https://teleromagna.it/it/Cronaca/2016/7/6/romagna-guardacoste-gdf-salva-due-velisti-a-largo-coste-croate)

![Exterior, helm and passenger](guardia_pattugliatore/views.jpg)

### guardia_costiera

The rescue boat retains its native seats, steering, gauges, glass and companionway. Added chart and radar pods, VHF, cut-off, rack and rescue equipment. [Layout and measurements](guardia_costiera/notes.json) · [Photographic reference](https://www.rainews.it/tgr/veneto/video/2024/08/venezia-sicurezza-in-mare-controlli-guardia-costiera-lungo-tutto-litorale-veneto-05109f38-29aa-49eb-8a62-f146529538a2.html)

![Exterior, helm and passenger](guardia_costiera/views.jpg)

### polizia_rib

Original jockey seats and console. Paired instruments, clipped scanner, VHF, overhead controls and storage aft. Catalogue outboards stay external. [Layout and measurements](polizia_rib/notes.json) · [Photographic reference](https://www.larena.it/territorio-veronese/garda-baldo/polizia-locale-nasce-la-pattuglia-nautica-1.8823967)

![Exterior, helm and passenger](polizia_rib/views.jpg)

### polizia_tender

Original wooden thwarts with strapped pads. Scanner on a secured case, drink rail and tiller extension. Passenger looks back toward the driver. [Layout and measurements](polizia_tender/notes.json) · [Photographic reference](https://www.larena.it/territorio-veronese/garda-baldo/polizia-locale-nasce-la-pattuglia-nautica-1.8823967)

![Exterior, helm and passenger](polizia_tender/views.jpg)

### polizia_moto

Original saddle and bars. Switch pods, coiled kill cord and compact display. No cabin. [Layout and measurements](polizia_moto/notes.json) · [Photographic reference](https://www.quotidiano.net/cronaca/calendario-polizia-di-stato-2023-13198914)

![Exterior, helm and passenger](polizia_moto/views.jpg)
