# People on their feet: how to use render/Actor

`core/Act` says what a person is doing, `core/BodyPose` turns it into joints (pure maths, tested), `render/Actor` loads the
character, poses it and draws it. One `Actor` per person, up to about six at once.

```kotlin
val man = Actor(ctx); val act = Act()
// every frame, GL thread
man.want(code)                       // a core/Look code (the player's with the job uniform, or any NPC's); loads on a worker
act.x = ..; act.y = ..; act.z = ..; act.yaw = ..      // in the frame you pass below, metres
man.update(frame, act, dt)           // frame: the boat's playerModel, or the identity for the world
if (man.ready) man.draw(vp, false, sunDir, sunCol, skyAmb, cam, k)
man.release()                        // GL thread, when nobody is needed any more
```

## The frame
x forward (the bow), y to port, z up; yaw 0 faces +x, positive to the left. Give the act in the boat's frame when the person is
on the boat: the feet then stay planted on the deck. To step from the boat to the quay change frame while both feet are down
and convert x, y, z, yaw yourself: a change of frame looks like a jump to the actor (over 4 m it cuts, under 4 m it walks).

## Moving
- Move `x, y` at walking pace (0.5 to 1.4 m/s) and the person walks: the steps follow from the distance. Don't add a walk
  cycle. Turn with `yaw` (under about 3 rad/s) and they step round.
- A jump of up to 4 m is walked by the actor at up to 1.35 m/s, so setting the destination once also works; then wait for it
  yourself (distance / 1.2 s + 0.5 s).
- `z` is the floor under the feet; a change is taken as a step up or down.
- `bend`, `twist`, `lean`, `side`, `look*` are eased (about 0.4 s): set the goal, or animate it, both are fine.

## Bodies
- `STAND`: x, y, z = the middle of the feet. `stride` puts the left foot ahead (minus: the right).
- `SIT`: x, y, z = the middle of the seat's top, `seat` = its height over the floor. Stand the person about 0.42 m in front of it,
  facing away, then switch: they sit back into it without a step.
- `KNEEL`: on the right knee, x, y under the hips. `LIE`: on the back, x, y, z = the bed's top under the hips, feet towards `yaw`.
- Changing takes about a second (1.3 s for lying). To lie down from the knees go through SIT. If the act is more than half a metre
  away from the person, they get up, walk there and then sit or kneel.

## Hands
`Grip(p, axis, back, radius, kind)`: `p` the middle of the thing where the hand holds it, `axis` along it **from the little
finger to the index**, `back` where the back of the hand looks. The hand may roll round a WRAP bar (up to 50 degrees) to spare
the wrist, so `back` is a wish; `p` is exact as long as it is in reach (about 0.6 m from the shoulder, more with the back's help).

| kind | p | use |
|---|---|---|
| WRAP | the bar's centre line | rod, oar, rail, stretcher handle (radius 5 to 35 mm) |
| PINCH | the thing between thumb and two fingers | hook, line, reel knob, key |
| HOOK | the edge or handle in the bend of the fingers | crate, bag, lid |
| FLAT | the surface under the palm (radius 0), `back` = its normal | pushing, a chest, a shoulder |

- Change the numbers of a grip every frame and the hand follows it exactly (a reel handle, an oar). A new Grip object per
  frame is fine too, but makes garbage: `p`, `axis` and `back` are arrays you can write into.
- Another kind or radius, or a jump of more than about 10 cm, is a new grip: the hand opens, goes there on a curve in `reach`
  seconds and closes. `null` lets go.
- `holdsL` / `holdsR`: the hand has arrived. Take the prop up only then. `handL` / `handR`: where the hold is, in the frame:
  hang a one-handed prop from there. For two hands on one object, move the object and derive both grips from it.
- Heights that need no bending: an empty hand hangs with its palm at 0.70 to 0.88 m by character (0.80 typical), so stretcher and
  bag handles are easiest at about 0.80 m; lower and the knees give (up to 20 cm), lower still use `bend`. A rod, a reel, an oar:
  0.9 to 1.2 m high and 0.3 to 0.45 m ahead of the feet.
- Leave 3 cm between a handle and the wall behind it, or the thumb is in the wall.
- Natural hands: palm of a hanging arm looks at the thigh, so a handle carried low has `back` = outwards, `axis` = forwards.

## Pictures of a pose without a phone
`tools/actor/PoseDump.kt` (compile it with core/Body*.kt and core/Act.kt) runs a scene and draws the skinned mesh to a PNG.
Add your scene to `scene()` and look at it before you ship it.

## A scene that can be hurried ("TIENI PER ACCELERARE")

The script and the bodies go by ONE clock, `core/SceneClock`: `tick(dt, hurry)` gives the scene's seconds of this frame (never add to a scene's time
by yourself), `play(dt) { sec, back, last -> … }` runs the bodies through the same seconds in small steps. For each step put the script back to `back` seconds
before now, then `Actor.between(frame, act, sec)`, and `Actor.update(frame, act, sec)` on the last. A script that only runs ahead asks its people to walk at 4 m/s:
BodyPose takes that for a jump and slides after it. At 1x there is one step, the frame's own. Small gestures (`sin(time …)`) take the scene's time too.
Tests: "hurry: …" (baker/HurryTests), pictures: tools/actor/HurryShots.kt, in the game: `[jobs:fretta]`.
