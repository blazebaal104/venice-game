# Jobs audit (22 Dec 2026, main a5b89abd, before the rebuild)

The water taxi is the reference. What it does: a call point checked for depth, corners, piers and a real water route
(`TaxiShift.firstPickup`, `RoutePlanner.routeTaxi`); its own hull, helm, wheel and camera; people with their own faces and
clothes who walk aboard step by step, sit, talk, get off and walk away; assisted mooring with lines and sound; a beacon;
star rating, tip, result card with coins; three upgrade ladders with pictures and a visible change on the boat; damage and
the wreck count; everything saved.

## Shared
| what | state |
|---|---|
| Jobs page | the taxi has a card, the other five share a row of tiles; labels are cut with "…"; dots without names; "1 pesci" |
| Boat | only the taxi changes boat. Police, ambulance and cargo use **your own boat**, in your own paint |
| Start | nothing moves: the shift starts where you are, the first target can be kilometres away |
| Speed | `boat.surge` is cut every frame to a table: cargo 38-68, ambulance 55-90, police 60-95, fisherman 42 and up |
| End | the boat stays where it is; damage taken on the job stays on your own boat |
| Banner | four different HUD classes, each a fixed 320-340 dp box; the navigator's arrow is drawn at the same place, on top of the text |
| Route | only the taxi's pins use the checked planner. The others use the coarse one and, after three failures, a **straight line** over land |
| Destinations | cargo and ambulance: up to 2.5 km as the crow flies, the hospital at any distance; never checked for a route |
| Beacon | only the taxi has one; the others only have the map pin |
| Uniform | none |
| Upgrades | the ladders exist and are saved, but the second and third mostly have no picture, no numbers before/after, and nothing changes on the boat |
| Fuel | the service boats burn your own boat's fuel |
| Money | an arrest pays 220-1,120 €, a taxi ride about 80-150 € |

## Fisherman
Zones are map pins with one radius (170 m); READY fires as soon as you are slow; driving controls stay on screen; the rod is two
boxes fixed to the rail, always "held" by nobody; the cast needs two presses on a swinging bar; the float bobs on its own
sine, not on the water's waves; the fight is one button; landing is a card. No walking, bait, net, hands, market scene
or fishmonger. `core/FishMesh` builds the fish from a spindle with flat vertex colours. The engine ladder caps **your** boat.

## Traghetto
The gondola is a catalogue traffic boat, the gondolier an NPC figure, the oar part of the hull. Throttle, engine, trim, fuel
and speedometer all stay on, and **the throttle really pushes the gondola**. Rowing is tapping a button on a beat. Passengers are counted
(`aboard++` every 0.7 s) and appear in place. The stops are ACTV pontoons.

## Police
`core/Chase` moves the suspect along a planned line with **no collision at all** (hitting land only turns it towards the next
point). Top speed 10-14 m/s (36-50 km/h). Nobody aboard. The arrest is a bar that fills in about 3 s alongside. No dispatch, siren,
order, mooring, documents or aftermath. The black bar in the middle of the HUD is the empty arrest bar's track.

## Ambulance
`core/Errand` with a health number. No patient, no paramedic, no stretcher: the boat waits 5 s and the phase changes. Two boxes
as a red cross and a box as a light. The banner names the street as if it were the patient.

## Cargo
The same `Errand`. "Goods" are 2-9 boxes that appear on your own boat's deck. No depot, workers, order board, recipient or
signature. Weight only cuts the top speed by up to 25 %; draught, braking and turning don't change.

## HUD
On a 360 dp high screen (S26, 1080 px at 3x) the trim and lift buttons leave 22 dp between them for a label, a 17 sp
number and a bar: they overlap. The throttle handle covers "N". The compass "N" can sit on the map's attribution. The FPS line and the
fuel pill are squeezed against the minimap.
