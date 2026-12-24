# Every movement in the game, where it comes from, how good it is

Counted by the animation checker (`baker/BodyScenes`, `baker/BodyCheck`): the real pose code (core/BodyPose, core/BodyRig, core/Mocap), every frame at 60 a second, on MetaHuman and Rocketbox bodies.
A *serious fault* is one body, one part, one kind of mistake in one scene (a hand 8 cm inside a thigh for longer than a blink, a knee that jumps, a foot that slides, a hand off what it holds). 24 December 2026.

| Job, place | Movements | Source | Before | Now | What is still weak |
| --- | --- | --- | --- | --- | --- |
| Walking, everybody | start, walk, stop, turn on the spot, back, sideways, bend, slope, steps | Mixamo Walk and Idle on IK feet | 163 | 5 | no recorded side step: the feet are placed by code |
| Recorded clips on every body | all clips in assets/jobs | Mixamo | 523 | 136 | arms of f_pshoot, f_blown, f_hands were never natural on wide bodies |
| Cargo | loading, unloading, crane, customer | code; the bend is Mixamo Picking Up | 1856 | 255 | two carriers brush each other at the plank; knees when a crate goes down |
| Fishing | cast, wait, fight, net, ice box, nets and traps | Mixamo Fishing Cast, Fishing Idle, Kneeling Down, Standing; hands by code | 1136 | 504 | topa: legs in the console on getting up; quick wrists while the rod changes hands |
| Ambulance | stretcher, stairs, heart massage, lift, hand-over | Mixamo Kneeling Down, Standing, Administering CPR; the rest code | 883 | 668 | the cabin is narrower than two people and a stretcher; knees in the stretcher when setting it down |
| Ferry gondola | rower, passengers in and out, fare | code | 498 | 200 | hand-over of the coin, first step down |
| Arrests (robberies) | three courses | Mixamo and code (Claude B) | 475 | 329 | heavy bodies: hands behind the back go into the hips; officer's hand in the shoulder |
| Arrest aboard, papers | cuffs, documents, breath test | code (Claude B) | 266 | 183 | shins at the rail |
| Police launch | wheel, cabin door, rail | code | 150 | 103 | forearm at the sliding door |
| Overboard | fall, swim, climb | Mixamo | 74 | 52 | the haul on to the platform goes through its edge |
| Stations, outside and inside | officers, prisoners, desks | Mixamo and code (Claude B) | 296 | 225 | people passing each other; the furniture is not checked yet |
| Guns | hold, kneel, turn, fire | Mixamo pistol and rifle clips, IK hands | 139 | 46 | a small knee jerk when turning |
| Fish market | boxes, scale, buyer | code | 137 | 44 | |
| Taxi | passengers on the quay, aboard, seated, pram, camera, bag | code on this body (was a separate, stiff poser) | not measured (206 when first moved) | 65 | |
| At the wheel or tiller | steering, looking round, starting, switches, crouched, hands up | code on this body (was a separate poser) | not measured (110 when first moved) | 64 | tiller boats: reaching back for the cord; topa: the console is where the knees go |

Not checked yet: people on the quays and pontoons far away (render/NearFolk), swimmers in rescue missions, the scenes of the city's events, Mose, station furniture.

## Clips to download from Mixamo (skin: without, 30 fps, no key reduction)

Hands Up (standing), Handcuffed Idle, Handcuffed Walk, Arrest (the pair, both roles), Escort or Grab Arm, Left Strafe Walk, Right Strafe Walk, Climbing Down (ladder or ledge), Descending Stairs (upright), Pulling A Rope, One Handed Pistol Reload, Driving (standing), Carrying Heavy Box Walk, Put Down Heavy Box, Stretcher or Two Person Carry if there is one.
Until they are here the closest clip or the code's own movement is used.

## How to look

- `java -cp ... baker.BodyScenesKt app/src/main/assets "taxi"`: the faults of every movement whose name has "taxi" in it; without a name, all of them.
- `tools/actor/BodyShots.kt`: `sheet "taxi" 8` draws the worst moments from the front, the side, three quarters and the eyes; `film` a stretch of a movement from two sides.
- `baker/BodyGate`: the numbers of the table, in the tests. A change may lower them, never raise them.
