# 6. Water and weather

**The question:** does the water know about the wind, the boats, the walls and the rain?

This is the most important chapter. The player looks at water all the time.

**Hard rule: never change the water sounds.** Not the files, the volume or the behaviour.

## What the game has today

- Eight waves, from 1.5 to 9.5 m long, shared by the picture and the boat physics. What you see is what you ride.
- Fine ripples from a texture.
- A wake simulation around the boat: 192 × 192 m, in 75 cm cells, 20 steps a second.
- Foam that is fresh and white at first, then thins out, and pale churned water that lasts longer.
- A wider, simpler wake for farther away.
- Spray, waterbus wakes, exhaust smoke and light under the hull.
- 3000 rain streaks slanted by the real wind.

Most of this is well beyond a typical phone game. Improve it gently.

## Colours

| Place | Water colour |
|---|---|
| Narrow canal | Dark green, almost bottle green |
| Grand Canal | Green-teal, slightly milky |
| Lagoon, shallow | Pale grey-green |
| Lagoon, channels | Darker blue-green |
| Under cloud | Grey-green |

Never Caribbean blue. The style guide says so too.

---

### 6.1 Wave size by place · TUNE
**Look:** nearly flat canals, short chop on the Grand Canal, longer waves on the lagoon.
**In Venice:** wind has no room to build waves in a narrow canal. Most movement there comes from boats.
**Game now:** one wave height at the boat's position, changed by the wind.
**Change:** store a "how open is the water" value on the map and use it per place, so that a calm side canal looks calm even when seen from rough water. Starting heights: side canal 1 to 2 cm, Grand Canal 4 to 8 cm, lagoon 10 to 30 cm.
**Cost:** low. The physics must read the same value as the picture.
**Check:** stop at the mouth of a side canal and look in. The water should get calmer.
**Avoid:** changing only the picture. The boat would ride waves nobody can see.
**Ask:** "Make wave height depend on how open the water is, per place. Use the same value in the physics and the shader. Show a canal mouth."

### 6.2 Traffic chop · TUNE
**Look:** confused, crossing little waves that never quite settle.
**In Venice:** wakes bounce between stone walls. Locals call wake damage *moto ondoso*.
**Game now:** the simulation around the player includes walls, up to four waterbuses and the player's boat.
**Change:** raise the level of small ripples on the Grand Canal by day from traffic density. Lower it at night.
**Cost:** free.
**Check:** Grand Canal at 11:00 against 4:00.
**Avoid:** simulating every boat.
**Ask:** "Scale the fine ripples on the Grand Canal by the traffic at that hour. It should be restless at 11:00 and smooth at 4:00."

### 6.3 The V of the wake · KEEP
**Look:** a feathered V behind the boat, with waves curving across it.
**In Venice:** in deep water, the V has a half angle of about 19.5° at normal boat speeds.
**Game now:** both the simulation and the distant wakes produce it.
**Change:** none to the shape.
**Check:** film from above at 10, 20 and 40 km/h. Low speed gives a visible V with cross waves. High speed gives a narrow white track.
**Avoid:** two painted white lines.
**Ask:** "Check the wake from above at 10, 20 and 40 km/h. Report what differs from real wakes before changing anything."

### 6.4 Foam that ages · TUNE
**Look:** solid white at the stern, then lace, then streaks, then only a smooth slick.
**Game now:** foam fades in about 1 to 5 seconds and churned water in about 25.
**Change:** work on holes, not brightness. As foam ages, holes should grow and join until only thin threads remain.
**Cost:** low.
**Check:** freeze a frame. Foam 2 seconds old and 10 seconds old should have different shapes, not only different brightness.
**Avoid:** fading a solid white shape to transparent.
**Ask:** "Make old foam break up by growing holes in it, not by fading. Show the wake at 1, 3 and 10 seconds."

### 6.5 Spray · TUNE
**Look:** fine mist plus a few heavier drops that fall in arcs.
**In Venice:** in open water with chop, spray jumps at the bow and is blown back by the wind.
**Game now:** stretched droplets, soft mist and a glow when lit from behind.
**Change:** tie the amount to real impacts: how fast the bow drops into a wave. Add wind drift. Keep a small splash for small hits.
**Cost:** medium if mist fills the screen. Keep the existing fade near the camera.
**Check:** at a constant speed on flat water there should be little spray. Crossing a waterbus wake should produce a burst.
**Avoid:** constant spray at high speed.
**Ask:** "Trigger spray from bow impacts, scaled by how hard the hit is, and let wind carry it. Do not touch the splash sounds."

### 6.6 Colour and depth · TUNE
**Look:** green and murky, slightly lighter in shallow places.
**In Venice:** you rarely see deeper than 1 m. At a step or a slipway the stone fades into green within 50 to 80 cm.
**Game now:** one water body colour with light on the crests. The same everywhere.
**Change:** use two slow map values, depth and canal width, to move between the colours in the table above. At steps, let the stone show through the first 50 cm.
**Cost:** low, one texture read.
**Check:** cross from a canal to the lagoon. The change should take at least 100 m.
**Avoid:** clear water.
**Ask:** "Vary water colour between narrow canals, the Grand Canal and the lagoon, changing slowly over 100 m or more. Stay inside the style guide's palette."

### 6.7 Wind on open water · TUNE
**Look:** darker patches of ripples racing across the lagoon.
**In Venice:** the *bora* from the north-east and the *scirocco* from the south-east look very different on the water.
**Game now:** wind changes wave height. The eight wave directions are fixed.
**Change:** add gust patches: areas 30 to 100 m wide moving with the wind, with 40 to 80 per cent more fine ripple. Then turn the smaller waves towards the wind over several minutes.
**Cost:** low for gusts. Turning the waves needs the physics to match, so do it second.
**Check:** on the lagoon you should be able to tell where the wind comes from.
**Avoid:** turning the waves suddenly. The water would jump.
**Ask:** "Add moving gust patches on open water that follow the real wind. Keep the main waves as they are for now."

### 6.8 Boats hitting walls and poles · TUNE
**Look:** water rises and slaps against stone, with thin splashes at corners.
**In Venice:** you see it at every palace step after a waterbus passes.
**Game now:** the simulation knows walls, and waves reflect from them.
**Change:** where wave height at a wall passes about 12 cm, add a short thin splash and wet the wall above for 20 to 40 seconds.
**Cost:** low, limit it to 12 splashes near the player.
**Check:** pass a palace step at speed, stop, look back.
**Avoid:** a new sound. The existing sounds stay exactly as they are.
**Ask:** "When a strong wave hits a wall near me, add a small splash and leave the stone wet for half a minute. No changes to sound."

### 6.9 Rain on the canal · GAP
**Look:** thousands of small rings, a dull surface, and blurred reflections.
**In Venice:** in heavy rain the canal loses its mirror and looks like hammered metal.
**Game now:** streaks fall in the air, but I found no rings on the water.
**Change:** three steps.
1. **Rings:** split the water into 25 cm squares. Each gets one ring at a random time and place, growing to 6 to 10 cm in 0.6 seconds and then fading. Use two layers so squares cannot be seen.
2. **Distance:** beyond 15 m, stop drawing rings. Make the surface rougher instead, so reflections blur.
3. **Heavy rain:** add tiny white dots of splash within 6 m.

**Cost:** low. Rings are calculated only within 15 m, and only when it rains.
**Check:** light rain shows separate rings. Heavy rain covers the surface and the palaces' reflections go soft.
**Avoid:** big slow ripples like a pond, and rings under bridges.
**Ask:** "Do entry 6.9: rain rings near the boat, rougher reflections far away, tiny splashes in heavy rain, nothing under bridges. Give Semplice step 2 only."

### 6.10 Tide you can see · GAP
**Look:** more or less of the green wall showing, wet steps, and boats sitting higher or lower.
**In Venice:** the level changes all day, often by 50 cm or more. High water can cover the lowest quays.
**Game now:** `core/Tide.kt` already works out a believable tide, up to about half a metre each way. Only fishing uses it. The water stays at one height.
**Change:** go in stages.
- **Stage 1, easy:** keep the water where it is. When the tide is falling, show a wet dark band above the waterline, as tall as the drop over the last hours.
- **Stage 2, hard:** move the water itself. This touches bridges, moorings, docking, physics, reflections and collisions.
- **Stage 3, special event:** *acqua alta* on the lowest quays, a few centimetres deep, perhaps as an event.

**Cost:** stage 1 low. Stages 2 and 3 are big projects.
**Check for stage 1:** the band is taller at falling tide than at rising tide.
**Avoid:** starting with stage 2.
**Ask:** "Do stage 1 of entry 6.10 only. Use the tide the game already calculates. Then list everything stage 2 would touch, without doing it."

### 6.11 Floating things · GAP
**Look:** a few leaves, some seaweed, a bit of foam caught in a corner.
**In Venice:** they collect at dead ends and between moored boats.
**Change:** 20 to 40 small flat pieces near the player. They ride the waves, get pushed by wakes and gather in corners.
**Cost:** low in one batch.
**Check:** drive past. They should bob and spread.
**Avoid:** making the city look like a dump.
**Ask:** "Add a few leaves and bits of seaweed in quiet corners that react to my wake. No more than 40 near me."

## Two complete prompts

**Heavy rain, done properly**
> Do entries 6.9 and 4.6. Place: a side canal and the Grand Canal, heavy rain, 15:00 and 22:00. Rings near the boat, soft reflections far away, shiny wet stone, dry under bridges. Do not touch any water sound. Show before and after, and the cost of the water and ground passes.

**A better wake**
> Do entries 6.4 and 6.8. Film from behind and from above at 15 and 40 km/h, then stop and film the wake settling for 20 seconds. The wake's shape, the physics and all the sounds stay as they are.
