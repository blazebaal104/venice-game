# Reserve police fleet

These ten offline kits cover the berth models in PoliceFleet.kt. The player pilotina is excluded. No APK assets, traffic, code or registration changes.

![Exterior lineup](Fleet.jpg)

## Model index

Open a model name for its exterior, driver and passenger views. Mesh columns show triangles / compressed bytes. Near totals count every instance, including repeated props and engines. Shared files only occupy disk once.

| Model | Notes | Length × beam (m) | Near | Mid | Far | Proposed kn / kg / hull / crew |
|---|---|---:|---:|---:|---:|---:|
| [polizia_moto](polizia_moto/views.jpg) | [layout](polizia_moto/notes.json) | 3.35 × 1.2 | 17,996 / 243,851 | 3,780 / 61,568 | 148 / 2,178 | 57 / 390 / 18 / 2 |
| [polizia_tender](polizia_tender/views.jpg) | [layout](polizia_tender/notes.json) | 4.2 × 1.85 | 47,618 / 635,799 | 6,418 / 95,808 | 300 / 3,988 | 23 / 340 / 24 / 2 |
| [polizia_rib](polizia_rib/views.jpg) | [layout](polizia_rib/notes.json) | 8.4 × 2.95 | 54,814 / 728,171 | 6,470 / 96,610 | 300 / 3,972 | 49 / 2,250 / 44 / 4 |
| [polizia_locale](polizia_locale/views.jpg) | [layout](polizia_locale/notes.json) | 8.4 × 2.55 | 53,780 / 693,041 | 3,610 / 55,345 | 160 / 2,305 | 33 / 3,250 / 52 / 4 |
| [polizia](polizia/views.jpg) | [layout](polizia/notes.json) | 10.2 × 2.7 | 54,080 / 695,528 | 3,754 / 57,613 | 160 / 2,297 | 39 / 4,600 / 62 / 4 |
| [carabinieri](carabinieri/views.jpg) | [layout](carabinieri/notes.json) | 11.2 × 2.8 | 55,852 / 713,941 | 3,770 / 57,700 | 160 / 2,302 | 43 / 5,500 / 67 / 4 |
| [guardia_finanza](guardia_finanza/views.jpg) | [layout](guardia_finanza/notes.json) | 12 × 2.9 | 58,452 / 740,494 | 3,910 / 58,109 | 160 / 2,289 | 47 / 6,700 / 72 / 4 |
| [guardia_costiera](guardia_costiera/views.jpg) | [layout](guardia_costiera/notes.json) | 10.8 × 2.85 | 57,216 / 733,953 | 5,214 / 75,264 | 160 / 2,281 | 36 / 7,100 / 79 / 4 |
| [polizia_squalo](polizia_squalo/views.jpg) | [layout](polizia_squalo/notes.json) | 14.6 × 4.25 | 67,314 / 843,940 | 5,774 / 82,077 | 172 / 2,446 | 32 / 15,800 / 87 / 4 |
| [guardia_pattugliatore](guardia_pattugliatore/views.jpg) | [layout](guardia_pattugliatore/notes.json) | 22 × 5.6 | 74,588 / 913,334 | 7,714 / 101,966 | 184 / 2,563 | 28 / 58,500 / 100 / 4 |

## Assembly

- Use local metres. Positive X points to the bow, positive Y to port and positive Z up. The static waterline is zero. The game catalogue sets nominal length and beam. Fenders, shafts, platforms and outboards can extend beyond those dimensions.
- Each mesh is a zlib stream with a big-endian int32 vertex count and big-endian float32 triangle soup. Each vertex holds position XYZ, normal XYZ, UV, material code and linear RGB. These use flat material codes and need no atlas. Render glass.mesh and shared/doorlight.mesh in the transparent pass. Use the same two-sided treatment as the launch for thin panels.
- Near uses body.mesh plus interior.mesh and glass.mesh where present. Add every notes.json instance from shared/ once per listed position. Repeated names are intentional. Rotate around the mesh origin, then translate by xyz. Rest rotations are radians. Wheel tilt is Ry −2.614 before placement, with steering about local X. The tender rack lies flat with Ry −π/2. The cabin racks face inboard using the yaw in each instance. Apply yaw around Z. Rotate the door and its glass together from 0 to −π/2 about the boat-space Z axis through pivot_xyz. Duck for the 1.80 m opening.
- Wheel, lever, laser, searchlight and scanner bar derive from the existing pilotina. The rack contains the three stored low-detail weapons from 86c02eb2, using weapons.txt rack transforms. They are static display copies. Swap the assembly for the inventory-driven version when integrating.
- Replace the whole assembly with mid.mesh or far.mesh at distance. Both are self-contained and use opaque proxy windows. Suggested initial switching distances are 3 and 12 hull lengths with 15% hysteresis and a short dither transition. Keep near detail while aboard. Profile on target phones before choosing final distances.
- The first two seat anchors give the driver and passenger. Eye points are 0.786 m above cushions. Walk rectangles are proposed navigable regions, with Z in the JSON version. The layout string follows boats/layout.txt conventions and is for review only. Resolve any repeated prop values via instances. A stand point is an alternate posture.
- The handling suggestions are game balance estimates. Knots indicate top speed, kg indicates laden mass and hull is a relative durability score out of 100. Dimensions and styling follow the catalogue and photographic cues. They are not certified vessel data. Some photographs are class analogues outside Venice, especially the inflatables, Squalo and large patrol craft. Photographs supply no texture data.

## Validation and integration

The Blender renders use exported geometry, a studio sea and approximate material shaders. The cockpit instruments show static markings. Seat support and head clearance checks use a 0.234 × 0.228 × 0.380 m head envelope centred 0.755 m above each seat. Doorway checks test an open central passage 0.47 m wide and 1.658 m high. The seven cabin doors and glazing cleared the body at 31 sample angles from closed through 90°. Propeller blades cleared the body over a quarter turn at 13 sample angles. These are geometric spot checks. Validate animated character poses, steering sweeps, door travel, collisions and boarding in the engine before enabling selection.

Future work includes registration under distinct player model IDs, the selector, passenger networking, collisions, animation bindings, live radar and laser feeds, lights, sound, wakes, handling and mobile performance testing. Existing NPC assets and the current player launch stay independent.

## Aft cabin and open door

![Squalo cabin](polizia_squalo/aft.jpg)

## Render sheets

### polizia_moto

Tandem saddle, handlebar and waterjet. The rider behind the driver straddles the pillion. No cabin or weapons storage. [Photo reference](https://www.gettyimages.com/)

![Exterior, helm and passenger](polizia_moto/views.jpg)

### polizia_tender

Compact launch with a single outboard. Horizontal rack facing up beneath the forward locker lid. Keep crew seated. [Photo reference](https://www.larena.it/territorio-veronese/garda-baldo/polizia-locale-nasce-la-pattuglia-nautica-1.8823967)

![Exterior, helm and passenger](polizia_tender/views.jpg)

### polizia_rib

Twin outboards, open console, second row, bow locker and aft electronics arch. Stand between rows. [Photo reference](https://www.larena.it/territorio-veronese/garda-baldo/polizia-locale-nasce-la-pattuglia-nautica-1.8823967)

![Exterior, helm and passenger](polizia_rib/views.jpg)

### polizia_locale

Blue municipal hull, contrasting window pillar, short deck rails and timber sole. [Photo reference](https://commons.wikimedia.org/wiki/File%3APolice_in_Venice.jpg)

![Exterior, helm and passenger](polizia_locale/views.jpg)

### polizia

State police launch with a low white roof, raked windscreen and raised aft side bolsters. [Photo reference](https://commons.wikimedia.org/wiki/File%3APolice_boat_venice_moving.JPG)

![Exterior, helm and passenger](polizia/views.jpg)

### carabinieri

Dark topsides, narrow red stripe, swept shoulders and a forward radar dome. [Photo reference](https://www.forumdephotos.com/topic/78921-giro-in-italia-s%C3%A9rie-venezia-2006-les-services-locaux-en-bateau/)

![Exterior, helm and passenger](carabinieri/views.jpg)

### guardia_finanza

Dark fast launch with yellow accents, long roof and louvred aft fairings. [Photo reference](https://www.pressmare.it/en/shipyards/effebi/2020-09-24/delivers-first-hybrid-patrol-boat-guardia-finanza-28189)

![Exterior, helm and passenger](guardia_finanza/views.jpg)

### guardia_costiera

Rescue launch with red and blue bow slash, upper-deck survival gear and red flotation rings. [Photo reference](https://www.rainews.it/tgr/veneto/video/2024/08/venezia-sicurezza-in-mare-controlli-guardia-costiera-lungo-tutto-litorale-veneto-05109f38-29aa-49eb-8a62-f146529538a2.html)

![Exterior, helm and passenger](guardia_costiera/views.jpg)

### polizia_squalo

Enclosed lower helm, ladder and shaded observation deck. The upper bench positions are scenery only. [Photo reference](https://www.ivg.it/2012/06/da-savona-alla-sardegna-in-doppiavela-solidale/)

![Exterior, helm and passenger](polizia_squalo/views.jpg)

### guardia_pattugliatore

Long bridge, service aisles, mast truss, aft davits and a stowed auxiliary boat. No below-deck quarters. [Photo reference](https://teleromagna.it/it/Cronaca/2016/7/6/romagna-guardacoste-gdf-salva-due-velisti-a-largo-coste-croate)

![Exterior, helm and passenger](guardia_pattugliatore/views.jpg)
